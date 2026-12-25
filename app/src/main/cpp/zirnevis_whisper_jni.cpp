#include <jni.h>
#include <android/log.h>
#include <cstring>
#include <string>
#include <vector>
#include <atomic>

#include "whisper.h"
#include "ggml.h"

#define TAG "ZirnevisWhisperJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace {

// Lock-free global cancel flag safe to read from ANY ggml C++ worker thread (NEVER call JNIEnv* from worker threads!)
std::atomic<bool> g_cancel_requested{false};
std::atomic<bool> g_logger_installed{false};

void androidWhisperLogCallback(enum ggml_log_level level, const char *text, void * /*user_data*/) {
    if (!text) return;
    switch (level) {
        case GGML_LOG_LEVEL_ERROR:
            LOGE("%s", text);
            break;
        case GGML_LOG_LEVEL_WARN:
            LOGW("%s", text);
            break;
        case GGML_LOG_LEVEL_INFO:
            LOGI("%s", text);
            break;
        default:
            break;
    }
}

struct CallerThreadBridge {
    // ONLY invoked on the thread that called whisper_full (never on ggml worker threads!)
    JNIEnv *env = nullptr;
    jobject callbackObj = nullptr;
    jmethodID onProgressMethod = nullptr;
    jmethodID onEncoderBeginMethod = nullptr;
    jmethodID onSegmentPreviewMethod = nullptr;
};

jbyteArray toByteArray(JNIEnv *env, const char *str) {
    if (!str) {
        return env->NewByteArray(0);
    }
    jsize len = static_cast<jsize>(std::strlen(str));
    jbyteArray arr = env->NewByteArray(len);
    if (arr && len > 0) {
        env->SetByteArrayRegion(arr, 0, len, reinterpret_cast<const jbyte *>(str));
    }
    return arr;
}

void progressCallback(struct whisper_context *, struct whisper_state *, int progress, void *user_data) {
    if (g_cancel_requested.load(std::memory_order_acquire)) {
        return;
    }
    auto *bridge = static_cast<CallerThreadBridge *>(user_data);
    if (!bridge || !bridge->env || !bridge->callbackObj || !bridge->onProgressMethod) {
        return;
    }
    bridge->env->CallVoidMethod(bridge->callbackObj, bridge->onProgressMethod, static_cast<jint>(progress));
    if (bridge->env->ExceptionCheck()) {
        bridge->env->ExceptionClear();
    }
}

bool encoderBeginCallback(struct whisper_context *, struct whisper_state *, void *user_data) {
    if (g_cancel_requested.load(std::memory_order_acquire)) {
        return false;
    }
    auto *bridge = static_cast<CallerThreadBridge *>(user_data);
    if (bridge && bridge->env && bridge->callbackObj && bridge->onEncoderBeginMethod) {
        bridge->env->CallVoidMethod(bridge->callbackObj, bridge->onEncoderBeginMethod);
        if (bridge->env->ExceptionCheck()) {
            bridge->env->ExceptionClear();
        }
    }
    return !g_cancel_requested.load(std::memory_order_acquire);
}

void newSegmentCallback(struct whisper_context *ctx, struct whisper_state * /*state*/, int n_new, void *user_data) {
    if (g_cancel_requested.load(std::memory_order_acquire)) {
        return;
    }
    auto *bridge = static_cast<CallerThreadBridge *>(user_data);
    if (!bridge || !bridge->env || !bridge->callbackObj || !bridge->onSegmentPreviewMethod || n_new <= 0) {
        return;
    }
    const int n_segments = whisper_full_n_segments(ctx);
    if (n_segments <= 0) return;

    const int lastIdx = n_segments - 1;
    const char *text = whisper_full_get_segment_text(ctx, lastIdx);
    const int64_t endMs = whisper_full_get_segment_t1(ctx, lastIdx) * 10LL;

    jbyteArray textBytes = toByteArray(bridge->env, text);
    bridge->env->CallVoidMethod(bridge->callbackObj, bridge->onSegmentPreviewMethod, textBytes, static_cast<jlong>(endMs));
    bridge->env->DeleteLocalRef(textBytes);
    if (bridge->env->ExceptionCheck()) {
        bridge->env->ExceptionClear();
    }
}

// Called from ggml worker threads -> MUST be 100% pure C++ atomic read (NO JNI!)
bool pureNativeAbortCallback(void * /*user_data*/) {
    return g_cancel_requested.load(std::memory_order_acquire);
}

} // namespace

extern "C" {

JNIEXPORT void JNICALL
Java_ir_zirnevis_app_engine_whisper_WhisperNative_nativeRequestCancel(
        JNIEnv * /*env*/,
        jobject /*thiz*/) {
    g_cancel_requested.store(true, std::memory_order_release);
}

JNIEXPORT void JNICALL
Java_ir_zirnevis_app_engine_whisper_WhisperNative_nativeResetCancel(
        JNIEnv * /*env*/,
        jobject /*thiz*/) {
    g_cancel_requested.store(false, std::memory_order_release);
}

JNIEXPORT jlong JNICALL
Java_ir_zirnevis_app_engine_whisper_WhisperNative_nativeInitContext(
        JNIEnv *env,
        jobject /*thiz*/,
        jstring modelPathStr,
        jint dtwPresetCode) {
    if (!g_logger_installed.exchange(true)) {
        whisper_log_set(androidWhisperLogCallback, nullptr);
    }
    if (!modelPathStr) {
        return 0;
    }
    const char *modelPath = env->GetStringUTFChars(modelPathStr, nullptr);
    if (!modelPath) {
        return 0;
    }

    struct whisper_context_params cparams = whisper_context_default_params();
    cparams.use_gpu = false;
    if (dtwPresetCode == 1) {
        // Studio-precision DTW word alignment specifically tuned for Large-v3-Turbo
        cparams.flash_attn = false;
        cparams.dtw_token_timestamps = true;
        cparams.dtw_aheads_preset = WHISPER_AHEADS_LARGE_V3_TURBO;
    } else {
        // High-speed mobile mode using flash attention + token timestamp alignment
        cparams.flash_attn = true;
        cparams.dtw_token_timestamps = false;
    }

    LOGI("Initializing whisper context from: %s (dtw=%d, flash_attn=%d, sys=%s)",
         modelPath, dtwPresetCode, cparams.flash_attn ? 1 : 0, whisper_print_system_info());
    struct whisper_context *ctx = whisper_init_from_file_with_params(modelPath, cparams);
    env->ReleaseStringUTFChars(modelPathStr, modelPath);

    if (!ctx) {
        LOGE("Failed to initialize whisper context");
        return 0;
    }
    return reinterpret_cast<jlong>(ctx);
}

JNIEXPORT void JNICALL
Java_ir_zirnevis_app_engine_whisper_WhisperNative_nativeFreeContext(
        JNIEnv * /*env*/,
        jobject /*thiz*/,
        jlong contextPtr) {
    if (contextPtr != 0) {
        auto *ctx = reinterpret_cast<struct whisper_context *>(contextPtr);
        whisper_free(ctx);
        LOGI("Freed whisper context");
    }
}

JNIEXPORT jobjectArray JNICALL
Java_ir_zirnevis_app_engine_whisper_WhisperNative_nativeTranscribe(
        JNIEnv *env,
        jobject /*thiz*/,
        jlong contextPtr,
        jfloatArray audioSamples,
        jint numThreads,
        jstring languageStr,
        jstring vadModelPathStr,
        jboolean useGreedyNoFallback,
        jboolean highAccuracyMode,
        jstring initialPromptStr,
        jobject callbackObj) {
    if (contextPtr == 0 || !audioSamples) {
        return nullptr;
    }
    auto *ctx = reinterpret_cast<struct whisper_context *>(contextPtr);

    jsize nSamples = env->GetArrayLength(audioSamples);
    if (nSamples <= 0) {
        return nullptr;
    }
    if (g_cancel_requested.load(std::memory_order_acquire)) {
        return nullptr;
    }
    jfloat *samples = env->GetFloatArrayElements(audioSamples, nullptr);
    if (!samples) {
        return nullptr;
    }

    const char *langChars = languageStr ? env->GetStringUTFChars(languageStr, nullptr) : nullptr;
    const char *vadPathChars = vadModelPathStr ? env->GetStringUTFChars(vadModelPathStr, nullptr) : nullptr;
    const char *promptChars = initialPromptStr ? env->GetStringUTFChars(initialPromptStr, nullptr) : nullptr;

    CallerThreadBridge bridge;
    bridge.env = env;
    bridge.callbackObj = callbackObj;
    if (callbackObj) {
        jclass cbClass = env->GetObjectClass(callbackObj);
        bridge.onProgressMethod = env->GetMethodID(cbClass, "onProgress", "(I)V");
        bridge.onEncoderBeginMethod = env->GetMethodID(cbClass, "onEncoderBegin", "()V");
        bridge.onSegmentPreviewMethod = env->GetMethodID(cbClass, "onSegmentPreview", "([BJ)V");
        env->DeleteLocalRef(cbClass);
    }

    // Fast default uses single greedy decoder (best_of=1);
    // High-accuracy uses beam_size=2 (fast enough on mobile while boosting tricky phrases).
    // IMPORTANT: temperature_inc is ALWAYS 0.0f for whisper-large-v3-turbo-persian to prevent
    // 6x temperature-fallback retry loops and skipped/hallucinated colloquial Persian words!
    struct whisper_full_params params = whisper_full_default_params(
            highAccuracyMode ? WHISPER_SAMPLING_BEAM_SEARCH : WHISPER_SAMPLING_GREEDY);
    params.n_threads = numThreads > 0 ? numThreads : 4;
    params.language = (langChars && std::strlen(langChars) > 0) ? langChars : "fa";
    params.translate = false;
    params.no_context = true;
    params.no_timestamps = false;
    params.single_segment = false;
    params.print_realtime = false;
    params.print_progress = false;
    params.print_timestamps = false;
    params.print_special = false;

    if (highAccuracyMode) {
        params.greedy.best_of = 1;
        params.beam_search.beam_size = 2;
        params.beam_search.patience = 1.0f;
    } else {
        params.greedy.best_of = 1;
        params.beam_search.beam_size = 1;
    }

    params.token_timestamps = true;
    params.thold_pt = 0.01f;
    params.thold_ptsum = 0.01f;

    params.suppress_blank = true;
    params.suppress_nst = true;
    params.temperature = 0.0f;
    params.temperature_inc = 0.0f;
    params.max_initial_ts = 3.0f;
    params.entropy_thold = 2.8f;
    params.logprob_thold = -2.0f;
    params.no_speech_thold = 0.85f;

    if (promptChars && std::strlen(promptChars) > 0) {
        params.initial_prompt = promptChars;
    }

    if (vadPathChars && std::strlen(vadPathChars) > 0) {
        params.vad = true;
        params.vad_model_path = vadPathChars;
        params.vad_params = whisper_vad_default_params();
        params.vad_params.threshold = 0.32f;
        params.vad_params.min_speech_duration_ms = 120;
        params.vad_params.min_silence_duration_ms = 250;
        params.vad_params.speech_pad_ms = 200;
    } else {
        params.vad = false;
    }

    params.progress_callback = progressCallback;
    params.progress_callback_user_data = &bridge;
    params.encoder_begin_callback = encoderBeginCallback;
    params.encoder_begin_callback_user_data = &bridge;
    params.new_segment_callback = newSegmentCallback;
    params.new_segment_callback_user_data = &bridge;
    params.abort_callback = pureNativeAbortCallback;
    params.abort_callback_user_data = nullptr;

    whisper_reset_timings(ctx);
    LOGI("Running whisper_full: samples=%d (%.2fs), threads=%d, lang=%s, vad=%d, best_of=%d",
         nSamples, nSamples / 16000.0f, params.n_threads, params.language, params.vad ? 1 : 0, params.greedy.best_of);

    int rc = whisper_full(ctx, params, samples, nSamples);

    env->ReleaseFloatArrayElements(audioSamples, samples, JNI_ABORT);
    if (langChars) env->ReleaseStringUTFChars(languageStr, langChars);
    if (vadPathChars) env->ReleaseStringUTFChars(vadModelPathStr, vadPathChars);
    if (promptChars) env->ReleaseStringUTFChars(initialPromptStr, promptChars);

    if (rc != 0 || g_cancel_requested.load(std::memory_order_acquire)) {
        LOGE("whisper_full returned %d (cancelled=%d)", rc, g_cancel_requested.load(std::memory_order_acquire) ? 1 : 0);
        return nullptr;
    }

    whisper_print_timings(ctx);

    jclass tokenClass = env->FindClass("ir/zirnevis/app/engine/whisper/NativeToken");
    jmethodID tokenCtor = env->GetMethodID(tokenClass, "<init>", "(I[BJJJF)V");

    jclass segmentClass = env->FindClass("ir/zirnevis/app/engine/whisper/NativeSegment");
    jmethodID segmentCtor = env->GetMethodID(
            segmentClass,
            "<init>",
            "(JJ[BF[Lir/zirnevis/app/engine/whisper/NativeToken;)V");

    int nSegments = whisper_full_n_segments(ctx);
    jobjectArray segmentsArr = env->NewObjectArray(nSegments, segmentClass, nullptr);

    whisper_token eotToken = whisper_token_eot(ctx);

    for (int i = 0; i < nSegments; ++i) {
        int64_t segT0Ms = whisper_full_get_segment_t0(ctx, i) * 10LL;
        int64_t segT1Ms = whisper_full_get_segment_t1(ctx, i) * 10LL;
        const char *segText = whisper_full_get_segment_text(ctx, i);
        float noSpeechProb = whisper_full_get_segment_no_speech_prob(ctx, i);

        int nTokens = whisper_full_n_tokens(ctx, i);
        std::vector<jobject> tokenObjs;
        tokenObjs.reserve(nTokens);

        for (int j = 0; j < nTokens; ++j) {
            whisper_token_data tdata = whisper_full_get_token_data(ctx, i, j);
            if (tdata.id >= eotToken) {
                continue;
            }
            const char *tokText = whisper_full_get_token_text(ctx, i, j);
            jbyteArray tokBytes = toByteArray(env, tokText);

            int64_t tokT0Ms = whisper_full_get_token_t0(ctx, i, j) * 10LL;
            int64_t tokT1Ms = whisper_full_get_token_t1(ctx, i, j) * 10LL;
            int64_t tokDtwMs = (tdata.t_dtw >= 0) ? (tdata.t_dtw * 10LL) : -1LL;

            jobject tokObj = env->NewObject(
                    tokenClass,
                    tokenCtor,
                    static_cast<jint>(tdata.id),
                    tokBytes,
                    static_cast<jlong>(tokT0Ms),
                    static_cast<jlong>(tokT1Ms),
                    static_cast<jlong>(tokDtwMs),
                    static_cast<jfloat>(tdata.p));
            env->DeleteLocalRef(tokBytes);
            tokenObjs.push_back(tokObj);
        }

        jobjectArray tokensArr = env->NewObjectArray(
                static_cast<jsize>(tokenObjs.size()), tokenClass, nullptr);
        for (size_t k = 0; k < tokenObjs.size(); ++k) {
            env->SetObjectArrayElement(tokensArr, static_cast<jsize>(k), tokenObjs[k]);
            env->DeleteLocalRef(tokenObjs[k]);
        }

        jbyteArray segTextBytes = toByteArray(env, segText);
        jobject segObj = env->NewObject(
                segmentClass,
                segmentCtor,
                static_cast<jlong>(segT0Ms),
                static_cast<jlong>(segT1Ms),
                segTextBytes,
                static_cast<jfloat>(noSpeechProb),
                tokensArr);

        env->SetObjectArrayElement(segmentsArr, i, segObj);
        env->DeleteLocalRef(segTextBytes);
        env->DeleteLocalRef(tokensArr);
        env->DeleteLocalRef(segObj);
    }

    env->DeleteLocalRef(tokenClass);
    env->DeleteLocalRef(segmentClass);

    LOGI("Transcription finished cleanly with %d segments", nSegments);
    return segmentsArr;
}

JNIEXPORT jstring JNICALL
Java_ir_zirnevis_app_engine_whisper_WhisperNative_nativeGetSystemInfo(
        JNIEnv *env,
        jobject /*thiz*/) {
    const char *info = whisper_print_system_info();
    return env->NewStringUTF(info ? info : "");
}

} // extern "C"
