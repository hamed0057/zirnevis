package ir.zirnevis.app.domain.model

/**
 * Offline GGML Whisper model specification for «زیرنویس خودکار».
 * Exclusively configured for the flagship 574 MB Persian Large-v3-Turbo (q5_0) model
 * for maximum accuracy in colloquial Persian & mixed English speech.
 */
data class WhisperModelSpec(
    val id: String,
    val persianName: String,
    val description: String,
    val fileName: String,
    val expectedSizeBytes: Long,
    val sha256: String?,
    val downloadUrl: String,
    val dtwPresetCode: Int,
    val useGreedyNoFallback: Boolean,
    val isRecommended: Boolean = true
) {
    // Decimal MB matching Hugging Face & user-facing display (574 MB)
    val sizeMb: Int get() = ((expectedSizeBytes + 500_000L) / 1_000_000L).toInt()

    companion object {
        const val DTW_NONE = 0
        const val DTW_LARGE_V3_TURBO = 1

        /**
         * Flagship 574 MB Persian Large-v3-Turbo (q5_0) model — fine-tuned specifically on Persian
         * colloquial speech with punctuation, mixed English words, and standard Android OBB support.
         */
        val PERSIAN_TURBO_Q5 = WhisperModelSpec(
            id = "persian_large_v3_turbo_q5_0",
            persianName = "مدل فارسی حرفه‌ای (Large-v3-Turbo)",
            description = "بالاترین دقت در فارسی محاوره‌ای، رسمی و کلمات انگلیسی — کاملاً رایگان و ۱۰۰٪ آفلاین",
            fileName = "ggml-large-v3-turbo-persian-q5_0.bin",
            expectedSizeBytes = 574_041_195L,
            sha256 = "d832fe5cd81c756bc1962765cff4a33cacde00a7701809837875245870b6d5a8",
            downloadUrl = "https://huggingface.co/pejmans21/whisper-large-v3-turbo-persian-ggml/resolve/main/ggml-large-v3-turbo-persian-q5_0.bin",
            dtwPresetCode = DTW_LARGE_V3_TURBO,
            useGreedyNoFallback = true,
            isRecommended = true
        )

        val ALL_MODELS = listOf(PERSIAN_TURBO_Q5)
    }
}
