package ir.zirnevis.app.domain.model

/**
 * Offline Persian speech-recognition model specification for «زیرنویس خودکار».
 * Powered by the ultra-fast bundled TinyASR Persian v2 (fa.tzf, INT4 Zipformer RNN-T, ~36 MB total
 * including Silero VAD) embedded directly inside the APK — zero external OBB or 574 MB download!
 */
data class WhisperModelSpec(
    val id: String,
    val persianName: String,
    val description: String,
    val fileName: String,
    val expectedSizeBytes: Long,
    val sha256: String?,
    val downloadUrl: String,
    val mirrorUrls: List<String> = emptyList(),
    val dtwPresetCode: Int = 0,
    val useGreedyNoFallback: Boolean = true,
    val isRecommended: Boolean = true,
    val isBundledInApk: Boolean = true
) {
    val sizeMb: Int get() = ((expectedSizeBytes + 500_000L) / 1_000_000L).toInt()
    val allDownloadUrls: List<String> get() = (listOf(downloadUrl) + mirrorUrls).distinct().filter { it.isNotBlank() }

    companion object {
        const val DTW_NONE = 0
        const val DTW_LARGE_V3_TURBO = 1

        /**
         * Built-in TinyASR Persian v2 (fa.tzf.gz + silero_vad.onnx.gz) — ZWNJ-preserving colloquial
         * Persian + native English code-switching + built-in acoustic word timestamps (~46 MB RAM,
         * 10x-15x faster than Whisper, bundled inside APK for instant 100% offline use!).
         */
        val PERSIAN_TINYASR_V2 = WhisperModelSpec(
            id = "tinyasr_persian_v2_int4",
            persianName = "موتور هوشمند فارسی نسل جدید (TinyASR v2)",
            description = "فوق‌سریع، کم‌حجم و نصب‌شده داخل خود برنامه — دقیق در فارسی محاوره‌ای، نیم‌فاصله و کلمات انگلیسی، بدون نیاز به اینترنت و دانلود دیتا",
            fileName = "fa.tzf",
            expectedSizeBytes = 35_815_690L,
            sha256 = null,
            downloadUrl = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models/fa.tzf.gz",
            mirrorUrls = emptyList(),
            dtwPresetCode = DTW_NONE,
            useGreedyNoFallback = true,
            isRecommended = true,
            isBundledInApk = true
        )

        // Legacy alias kept for clean source compatibility
        val PERSIAN_TURBO_Q5: WhisperModelSpec = PERSIAN_TINYASR_V2

        val ALL_MODELS = listOf(PERSIAN_TINYASR_V2)
    }
}
