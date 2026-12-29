#ifndef _GNU_SOURCE
#define _GNU_SOURCE
#endif
#include <jni.h>
#include <android/log.h>
#include <sched.h>
#include <cstdio>
#include <cstring>
#include <atomic>
#include <algorithm>

#include "tinyasr.h"

#define TAG "ZirnevisTinyAsrJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace {

std::atomic<bool> g_cancel_requested{false};

/**
 * Pins the calling thread to the phone's fastest (big/prime) CPU cluster, as recommended in tinyasr.h,
 * so TinyASR's worker threads inherit the exact big-core affinity and never stall on slow efficiency cores.
 */
int pinToBigCores() {
    int cap[CPU_SETSIZE];
    int n = 0;
    int maxCap = 0;
    for (; n < CPU_SETSIZE; ++n) {
        char path[96];
        std::snprintf(path, sizeof(path), "/sys/devices/system/cpu/cpu%d/cpu_capacity", n);
        FILE *f = std::fopen(path, "r");
        if (!f) break;
        if (std::fscanf(f, "%d", &cap[n]) != 1) {
            cap[n] = 0;
        }
        std::fclose(f);
        if (cap[n] > maxCap) maxCap = cap[n];
    }

    if (n > 0 && maxCap > 0) {
        cpu_set_t set;
        CPU_ZERO(&set);
        int big = 0;
        // Include big/prime cores within >= 75% of max capacity (covers both prime+big and dual-prime clusters)
        for (int i = 0; i < n; ++i) {
            if (cap[i] * 100 >= maxCap * 75) {
                CPU_SET(i, &set);
                ++big;
            }
        }
        if (big > 0) {
            sched_setaffinity(0, sizeof(set), &set);
            return std::clamp(big, 1, 4);
        }
    }
    return 2;
}

jbyteArray toByteArray(JNIEnv *env, const char *str) {
    if (!str) return env->NewByteArray(0);
    const jsize len = static_cast<jsize>(std::strlen(str));
    jbyteArray arr = env->NewByteArray(len);
    if (arr && len > 0) {
        env->SetByteArrayRegion(arr, 0, len, reinterpret_cast<const jbyte *>(str));
    }
    return arr;
}

} // namespace

extern "C" {

JNIEXPORT void JNICALL
Java_ir_zirnevis_app_engine_tinyasr_TinyAsrNative_nativeRequestCancel(
        JNIEnv * /*env*/,
        jobject /*thiz*/) {
    g_cancel_requested.store(true, std::memory_order_release);
}

JNIEXPORT void JNICALL
Java_ir_zirnevis_app_engine_tinyasr_TinyAsrNative_nativeResetCancel(
        JNIEnv * /*env*/,
        jobject /*thiz*/) {
    g_cancel_requested.store(false, std::memory_order_release);
}

JNIEXPORT jint JNICALL
Java_ir_zirnevis_app_engine_tinyasr_TinyAsrNative_nativeGetVersion(
        JNIEnv * /*env*/,
        jobject /*thiz*/) {
    return static_cast<jint>(tinyasr_version());
}

JNIEXPORT jlong JNICALL
Java_ir_zirnevis_app_engine_tinyasr_TinyAsrNative_nativeInitModel(
        JNIEnv *env,
        jobject /*thiz*/,
        jstring asrPathStr,
        jstring vadPathStr) {
    if (!asrPathStr || !vadPathStr) {
        LOGE("nativeInitModel: null path");
        return 0;
    }

    const char *asrPath = env->GetStringUTFChars(asrPathStr, nullptr);
    const char *vadPath = env->GetStringUTFChars(vadPathStr, nullptr);
    if (!asrPath || !vadPath) {
        if (asrPath) env->ReleaseStringUTFChars(asrPathStr, asrPath);
        if (vadPath) env->ReleaseStringUTFChars(vadPathStr, vadPath);
        return 0;
    }

    const int bigCores = pinToBigCores();
    char err[512] = {0};
    LOGI("Loading TinyASR v%u model: asr=%s vad=%s (bigCores=%d)",
         tinyasr_version(), asrPath, vadPath, bigCores);

    tinyasr_models *m = tinyasr_load_file(asrPath, vadPath, err, sizeof(err));
    env->ReleaseStringUTFChars(asrPathStr, asrPath);
    env->ReleaseStringUTFChars(vadPathStr, vadPath);

    if (!m) {
        LOGE("tinyasr_load_file failed: %s", err);
        return 0;
    }

    tinyasr_set_threads(m, static_cast<uint32_t>(bigCores));
    LOGI("TinyASR loaded cleanly! langs=%u, threads=%d", tinyasr_lang_count(m), bigCores);
    return reinterpret_cast<jlong>(m);
}

JNIEXPORT void JNICALL
Java_ir_zirnevis_app_engine_tinyasr_TinyAsrNative_nativeFreeModel(
        JNIEnv * /*env*/,
        jobject /*thiz*/,
        jlong modelPtr) {
    if (modelPtr != 0) {
        auto *m = reinterpret_cast<tinyasr_models *>(modelPtr);
        tinyasr_free(m);
        LOGI("Freed TinyASR model");
    }
}

JNIEXPORT jboolean JNICALL
Java_ir_zirnevis_app_engine_tinyasr_TinyAsrNative_nativeTranscribeFile(
        JNIEnv *env,
        jobject /*thiz*/,
        jlong modelPtr,
        jfloatArray audioSamples,
        jstring languageStr,
        jint beamWidth,
        jstring contextTermsStr,
        jobject callbackObj) {
    if (modelPtr == 0 || !audioSamples) {
        return JNI_FALSE;
    }
    if (g_cancel_requested.load(std::memory_order_acquire)) {
        return JNI_FALSE;
    }

    const jsize nSamples = env->GetArrayLength(audioSamples);
    if (nSamples <= 0) {
        return JNI_TRUE;
    }

    jfloat *samples = env->GetFloatArrayElements(audioSamples, nullptr);
    if (!samples) {
        return JNI_FALSE;
    }

    pinToBigCores();

    const char *langChars = languageStr ? env->GetStringUTFChars(languageStr, nullptr) : nullptr;
    const char *ctxChars = contextTermsStr ? env->GetStringUTFChars(contextTermsStr, nullptr) : nullptr;
    const char *lang = (langChars && std::strlen(langChars) > 0) ? langChars : "fa";

    auto *m = reinterpret_cast<tinyasr_models *>(modelPtr);
    char err[512] = {0};
    const uint32_t safeBeam = beamWidth > 0 ? static_cast<uint32_t>(beamWidth) : 4u;
    tinyasr_file *f = tinyasr_file_new(m, lang, safeBeam, err, sizeof(err));

    if (!f) {
        LOGE("tinyasr_file_new failed (lang=%s, beam=%u): %s", lang, safeBeam, err);
        env->ReleaseFloatArrayElements(audioSamples, samples, JNI_ABORT);
        if (langChars) env->ReleaseStringUTFChars(languageStr, langChars);
        if (ctxChars) env->ReleaseStringUTFChars(contextTermsStr, ctxChars);
        return JNI_FALSE;
    }

    if (ctxChars && std::strlen(ctxChars) > 0) {
        // 1.3f is TinyASR's documented shallow-fusion sweet spot for beam>=4 (100% refunded on non-match)
        tinyasr_file_set_context(f, ctxChars, nullptr, nullptr, 1.3f);
    }

    jmethodID onWordsJsonMethod = nullptr;
    jmethodID onProgressMethod = nullptr;
    if (callbackObj) {
        jclass cbClass = env->GetObjectClass(callbackObj);
        onWordsJsonMethod = env->GetMethodID(cbClass, "onWordsJson", "([BF)V");
        onProgressMethod = env->GetMethodID(cbClass, "onProgress", "(F)V");
        env->DeleteLocalRef(cbClass);
    }

    const float totalSec = static_cast<float>(nSamples) / 16000.0f;
    // Feed in 2.0-second slices (32,000 samples) for ultra-responsive cancellation & smooth progress!
    constexpr jsize SLICE_SAMPLES = 32000;
    bool cancelled = false;

    auto drainReady = [&]() {
        while (!g_cancel_requested.load(std::memory_order_acquire)) {
            const char *json = tinyasr_file_next(f);
            if (!json) break;
            const float posSec = tinyasr_file_position(f);
            if (callbackObj && onWordsJsonMethod) {
                jbyteArray bytes = toByteArray(env, json);
                env->CallVoidMethod(callbackObj, onWordsJsonMethod, bytes, static_cast<jfloat>(posSec));
                env->DeleteLocalRef(bytes);
                if (env->ExceptionCheck()) {
                    env->ExceptionClear();
                }
            }
        }
    };

    LOGI("Starting TinyASR transcription: samples=%d (%.2fs), lang=%s, beam=%u",
         nSamples, totalSec, lang, safeBeam);

    for (jsize off = 0; off < nSamples; off += SLICE_SAMPLES) {
        if (g_cancel_requested.load(std::memory_order_acquire)) {
            cancelled = true;
            break;
        }
        const jsize chunkLen = std::min(SLICE_SAMPLES, nSamples - off);
        tinyasr_file_push(f, samples + off, static_cast<size_t>(chunkLen));
        drainReady();

        if (g_cancel_requested.load(std::memory_order_acquire)) {
            cancelled = true;
            break;
        }

        if (callbackObj && onProgressMethod && totalSec > 0.0f) {
            const float decodedPos = std::max(0.0f, tinyasr_file_position(f));
            const float pushedPos = static_cast<float>(off + chunkLen) / 16000.0f;
            // Blend decoded & pushed progress smoothly so progress advances steadily during long utterances
            const float frac = std::clamp((decodedPos * 0.70f + pushedPos * 0.30f) / totalSec, 0.0f, 0.96f);
            env->CallVoidMethod(callbackObj, onProgressMethod, static_cast<jfloat>(frac));
            if (env->ExceptionCheck()) {
                env->ExceptionClear();
            }
        }
    }

    if (!cancelled && !g_cancel_requested.load(std::memory_order_acquire)) {
        tinyasr_file_finish(f);
        drainReady();
        if (callbackObj && onProgressMethod && !g_cancel_requested.load(std::memory_order_acquire)) {
            env->CallVoidMethod(callbackObj, onProgressMethod, 1.0f);
            if (env->ExceptionCheck()) {
                env->ExceptionClear();
            }
        }
    } else {
        cancelled = true;
    }

    tinyasr_file_free(f);
    env->ReleaseFloatArrayElements(audioSamples, samples, JNI_ABORT);
    if (langChars) env->ReleaseStringUTFChars(languageStr, langChars);
    if (ctxChars) env->ReleaseStringUTFChars(contextTermsStr, ctxChars);

    LOGI("TinyASR finished (cancelled=%d)", cancelled ? 1 : 0);
    return cancelled ? JNI_FALSE : JNI_TRUE;
}

} // extern "C"
