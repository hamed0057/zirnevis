package ir.zirnevis.app.engine.export

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlaySettings
import ir.zirnevis.app.domain.model.StyleConfig
import ir.zirnevis.app.domain.model.SubtitleCue
import ir.zirnevis.app.engine.renderer.SubtitleCanvasRenderer

/**
 * Media3 Transformer BitmapOverlay driving a dedicated [SubtitleCanvasRenderer] instance.
 * Supports:
 *  - Transparent overlay (`solidBackgroundColor = null`) for normal burned video export
 *  - Chroma-Key Green Screen (`0xFF00FF00`) for CapCut, InShot, VN, and Premiere Pro
 *  - Pure Black Screen (`0xFF000000`) for Screen/Lighten Blend Mode overlays (ideal for Neon/Glow styles)
 */
@OptIn(UnstableApi::class)
class SubtitleBitmapOverlay(
    private val renderer: SubtitleCanvasRenderer,
    private val cues: List<SubtitleCue>,
    private val styleConfig: StyleConfig,
    private val targetWidth: Int,
    private val targetHeight: Int,
    private val solidBackgroundColor: Int? = null
) : BitmapOverlay() {

    private val width = targetWidth.coerceAtLeast(2)
    private val height = targetHeight.coerceAtLeast(2)

    private val bitmapA: Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    private val bitmapB: Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    private val canvasA = Canvas(bitmapA)
    private val canvasB = Canvas(bitmapB)
    private val hasWatermark = styleConfig.watermarkText.isNotBlank()
    private val emptyBitmap: Bitmap = if (hasWatermark) {
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            val c = Canvas(this)
            if (solidBackgroundColor != null) {
                c.drawColor(solidBackgroundColor, PorterDuff.Mode.SRC)
            } else {
                c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
            }
            renderer.drawWatermarkOnly(c, width.toFloat(), height.toFloat(), styleConfig)
        }
    } else {
        Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).apply {
            eraseColor(solidBackgroundColor ?: Color.TRANSPARENT)
        }
    }

    private var toggle = false
    private val overlaySettings: OverlaySettings = OverlaySettings.Builder()
        .setAlphaScale(1f)
        .build()

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val timeMs = (presentationTimeUs / 1000L).coerceAtLeast(0L)
        if (!hasActiveCueAt(timeMs)) {
            return emptyBitmap
        }

        toggle = !toggle
        val bmp = if (toggle) bitmapA else bitmapB
        val canvas = if (toggle) canvasA else canvasB
        if (solidBackgroundColor != null) {
            canvas.drawColor(solidBackgroundColor, PorterDuff.Mode.SRC)
        } else {
            canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        }
        renderer.drawFrame(
            canvas = canvas,
            canvasWidth = width.toFloat(),
            canvasHeight = height.toFloat(),
            timeMs = timeMs,
            cues = cues,
            config = styleConfig,
            previewFallbackCue = null
        )
        return bmp
    }

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = overlaySettings

    override fun release() {
        super.release()
        if (!bitmapA.isRecycled) bitmapA.recycle()
        if (!bitmapB.isRecycled) bitmapB.recycle()
        if (!emptyBitmap.isRecycled) emptyBitmap.recycle()
    }

    private fun hasActiveCueAt(timeMs: Long): Boolean {
        return SubtitleCanvasRenderer.findActiveCue(cues, timeMs) != null
    }

    companion object {
        const val CHROMA_GREEN: Int = 0xFF00FF00.toInt()
        const val PURE_BLACK: Int = 0xFF000000.toInt()
    }
}
