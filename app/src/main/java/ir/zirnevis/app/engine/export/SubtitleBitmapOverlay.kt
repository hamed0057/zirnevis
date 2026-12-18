package ir.zirnevis.app.engine.export

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.Rect
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlaySettings
import ir.zirnevis.app.domain.model.StyleConfig
import ir.zirnevis.app.domain.model.SubtitleCue
import ir.zirnevis.app.engine.renderer.SubtitleCanvasRenderer
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Media3 Transformer BitmapOverlay driving a dedicated [SubtitleCanvasRenderer] instance.
 *
 * CRITICAL ALPHA FIX FOR MEDIA3 1.5.0:
 * Media3's OverlayShaderProgram computes:
 *   output.rgb = overlay.rgb * overlay.a + video.rgb * (1.0 - overlay.a)
 * which expects STRAIGHT (non-premultiplied) RGB in the OpenGL texture, whereas Android Canvas
 * draws PREMULTIPLIED RGB into ARGB_8888 Bitmaps. Without conversion, semi-transparent text edges,
 * shadows, glass pills, and fade-in/fade-out frames get multiplied by alpha TWICE (a^2), producing
 * dark grey halos/ghosts over light backgrounds!
 *
 * This overlay fixes that cleanly & fast:
 *  1. Draws into a premultiplied Canvas [drawBitmap] at 100% cue opacity (no stroke-through-fill bleed).
 *  2. Transfers ONLY the dirty subtitle bounding rect into straight-alpha [uploadBitmapA]/[uploadBitmapB]
 *     (isPremultiplied = false) via getPixels() -> setPixels() so GLUtils.texImage2D uploads true
 *     straight-alpha RGB with ZERO dark fringe or grey halo!
 *  3. Delegates cue fade-in/fade-out directly to GPU hardware via OverlaySettings.setAlphaScale()
 *     (when no static watermark is active).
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
    private val hasWatermark = styleConfig.watermarkText.isNotBlank()
    private val needsStraightAlpha = solidBackgroundColor == null

    // Premultiplied Canvas working bitmap(s)
    private val drawBitmap: Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    private val drawCanvas = Canvas(drawBitmap)

    // Alternating output bitmaps so Media3 BitmapOverlay detects bitmap/generation changes reliably
    private val uploadBitmapA: Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
        if (needsStraightAlpha) isPremultiplied = false
    }
    private val uploadBitmapB: Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
        if (needsStraightAlpha) isPremultiplied = false
    }
    private val uploadCanvasA: Canvas? = if (!needsStraightAlpha) Canvas(uploadBitmapA) else null
    private val uploadCanvasB: Canvas? = if (!needsStraightAlpha) Canvas(uploadBitmapB) else null

    private var dirtyRectA: Rect? = null
    private var dirtyRectB: Rect? = null
    private var pixelScratch: IntArray = IntArray(0)
    private var zeroScratch: IntArray = IntArray(0)

    private val emptyBitmap: Bitmap = if (hasWatermark) {
        val src = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(src)
        if (solidBackgroundColor != null) {
            c.drawColor(solidBackgroundColor, PorterDuff.Mode.SRC)
        } else {
            c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        }
        renderer.drawWatermarkOnly(c, width.toFloat(), height.toFloat(), styleConfig)
        if (needsStraightAlpha) {
            val straight = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                isPremultiplied = false
            }
            val buf = IntArray(width * height)
            src.getPixels(buf, 0, width, 0, 0, width, height)
            straight.setPixels(buf, 0, width, 0, 0, width, height)
            src.recycle()
            straight
        } else {
            src
        }
    } else {
        Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).apply {
            if (needsStraightAlpha) isPremultiplied = false
            eraseColor(solidBackgroundColor ?: Color.TRANSPARENT)
        }
    }

    private var toggle = false
    private val opaqueSettings: OverlaySettings = OverlaySettings.Builder()
        .setAlphaScale(1f)
        .build()

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val timeMs = (presentationTimeUs / 1000L).coerceAtLeast(0L)
        if (!hasActiveCueAt(timeMs)) {
            return emptyBitmap
        }
        val animAlpha = SubtitleCanvasRenderer.computeAnimationAlpha(timeMs, cues, styleConfig)
        if (animAlpha <= 0.01f) {
            return emptyBitmap
        }

        toggle = !toggle
        val useHardwareAlphaFade = needsStraightAlpha && !hasWatermark

        // Solid background mode (Green Screen / Black Screen): all pixels are opaque (A=255),
        // so premultiplied == straight alpha and we can render directly into uploadBitmapA/B.
        if (!needsStraightAlpha) {
            val outBmp = if (toggle) uploadBitmapA else uploadBitmapB
            val outCanvas = if (toggle) uploadCanvasA!! else uploadCanvasB!!
            outCanvas.drawColor(solidBackgroundColor!!, PorterDuff.Mode.SRC)
            renderer.drawFrame(
                canvas = outCanvas,
                canvasWidth = width.toFloat(),
                canvasHeight = height.toFloat(),
                timeMs = timeMs,
                cues = cues,
                config = styleConfig,
                previewFallbackCue = null,
                externalAlphaHandled = false
            )
            return outBmp
        }

        // Transparent overlay mode: render at full opacity into premultiplied drawBitmap,
        // then copy straight-alpha (un-premultiplied) pixels into uploadBitmapA/B!
        drawCanvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        val hit = renderer.drawFrame(
            canvas = drawCanvas,
            canvasWidth = width.toFloat(),
            canvasHeight = height.toFloat(),
            timeMs = timeMs,
            cues = cues,
            config = styleConfig,
            previewFallbackCue = null,
            externalAlphaHandled = useHardwareAlphaFade
        ) ?: return emptyBitmap

        val outBmp = if (toggle) uploadBitmapA else uploadBitmapB
        val prevDirty = if (toggle) dirtyRectA else dirtyRectB
        if (prevDirty != null) {
            clearRectToTransparent(outBmp, prevDirty)
        }

        // Expand dirty rect generously for drop shadow, neon glow, emoji above text, rotation & pop scale
        val margin = ((kotlin.math.min(width, height) / 540f) * 96f).toInt().coerceAtLeast(72)
        val newDirty = if (hasWatermark) {
            Rect(0, 0, width, height)
        } else {
            val l = (floor(hit.bounds.left).toInt() - margin).coerceIn(0, width - 1)
            val t = (floor(hit.bounds.top).toInt() - margin * 2).coerceIn(0, height - 1)
            val r = (ceil(hit.bounds.right).toInt() + margin).coerceIn(l + 1, width)
            val b = (ceil(hit.bounds.bottom).toInt() + margin).coerceIn(t + 1, height)
            Rect(l, t, r, b)
        }

        copyPremulRectToStraight(drawBitmap, outBmp, newDirty)
        if (toggle) dirtyRectA = newDirty else dirtyRectB = newDirty
        return outBmp
    }

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
        if (!needsStraightAlpha || hasWatermark) return opaqueSettings
        val timeMs = (presentationTimeUs / 1000L).coerceAtLeast(0L)
        if (!hasActiveCueAt(timeMs)) return opaqueSettings
        val alpha = SubtitleCanvasRenderer.computeAnimationAlpha(timeMs, cues, styleConfig).coerceIn(0f, 1f)
        if (alpha >= 0.995f) return opaqueSettings
        return OverlaySettings.Builder()
            .setAlphaScale(alpha)
            .build()
    }

    override fun release() {
        super.release()
        if (!drawBitmap.isRecycled) drawBitmap.recycle()
        if (!uploadBitmapA.isRecycled) uploadBitmapA.recycle()
        if (!uploadBitmapB.isRecycled) uploadBitmapB.recycle()
        if (!emptyBitmap.isRecycled) emptyBitmap.recycle()
    }

    private fun copyPremulRectToStraight(srcPremul: Bitmap, dstStraight: Bitmap, rect: Rect) {
        val rw = rect.width()
        val rh = rect.height()
        if (rw <= 0 || rh <= 0) return
        val count = rw * rh
        if (pixelScratch.size < count) {
            pixelScratch = IntArray(count)
        }
        // Bitmap.getPixels ALWAYS un-premultiplies into straight ARGB_8888!
        srcPremul.getPixels(pixelScratch, 0, rw, rect.left, rect.top, rw, rh)
        // Because dstStraight.isPremultiplied == false, setPixels writes straight ARGB untouched!
        dstStraight.setPixels(pixelScratch, 0, rw, rect.left, rect.top, rw, rh)
    }

    private fun clearRectToTransparent(dstStraight: Bitmap, rect: Rect) {
        val rw = rect.width()
        val rh = rect.height()
        if (rw <= 0 || rh <= 0) return
        val count = rw * rh
        if (zeroScratch.size < count) {
            zeroScratch = IntArray(count)
        }
        dstStraight.setPixels(zeroScratch, 0, rw, rect.left, rect.top, rw, rh)
    }

    private fun hasActiveCueAt(timeMs: Long): Boolean {
        return SubtitleCanvasRenderer.findActiveCue(cues, timeMs) != null
    }

    companion object {
        const val CHROMA_GREEN: Int = 0xFF00FF00.toInt()
        const val PURE_BLACK: Int = 0xFF000000.toInt()
    }
}
