package ir.zirnevis.app.engine.renderer

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.text.TextPaint
import ir.zirnevis.app.domain.model.EntryExitAnimation
import ir.zirnevis.app.domain.model.PersianFontFamily
import ir.zirnevis.app.domain.model.StyleConfig
import ir.zirnevis.app.domain.model.SubtitleCue
import ir.zirnevis.app.domain.model.SubtitleStylePreset
import ir.zirnevis.app.domain.model.TimedWord
import ir.zirnevis.app.domain.model.WatermarkPosition
import ir.zirnevis.app.domain.text.PersianEmojiEngine
import ir.zirnevis.app.ui.theme.toPersianDigits
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

data class RenderedSubtitleHit(
    val cue: SubtitleCue,
    val bounds: RectF
)

/**
 * Unified pixel-identical Persian Reels & Video Editor subtitle renderer (18 styles).
 * Shared directly by:
 *   1. Live 60fps Jetpack Compose Preview (over TextureView ExoPlayer)
 *   2. Hardware-accelerated Media3 Transformer MP4 Export (via dedicated SubtitleBitmapOverlay instance)
 */
class SubtitleCanvasRenderer(
    private val fontRegistry: PersianFontRegistry
) {

    private data class LaidOutWord(
        val word: TimedWord,
        val indexInCue: Int,
        val left: Float,
        val right: Float,
        val baselineY: Float,
        val top: Float,
        val bottom: Float,
        val width: Float,
        val lineIndex: Int
    ) {
        val centerX: Float get() = (left + right) * 0.5f
        val centerY: Float get() = (top + bottom) * 0.5f
    }

    private data class CueLayout(
        val words: List<LaidOutWord>,
        val bounds: RectF
    )

    private val fillPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val strokePaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val glowPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bgBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val emojiPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val secondaryFillPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val secondaryStrokePaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val watermarkTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val watermarkBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    @Synchronized
    fun drawWatermarkOnly(
        canvas: Canvas,
        canvasWidth: Float,
        canvasHeight: Float,
        config: StyleConfig
    ) {
        val wm = config.watermarkText.trim()
        if (wm.isEmpty() || canvasWidth <= 1f || canvasHeight <= 1f) return
        val unitScale = min(canvasWidth, canvasHeight) / 540f
        drawCreatorWatermark(canvas, canvasWidth, canvasHeight, wm, config.watermarkPosition, unitScale)
    }

    @Synchronized
    fun drawFrame(
        canvas: Canvas,
        canvasWidth: Float,
        canvasHeight: Float,
        timeMs: Long,
        cues: List<SubtitleCue>,
        config: StyleConfig,
        previewFallbackCue: SubtitleCue? = null,
        externalAlphaHandled: Boolean = false
    ): RenderedSubtitleHit? {
        if (canvasWidth <= 1f || canvasHeight <= 1f) return null

        val unitScale = min(canvasWidth, canvasHeight) / 540f
        // Always draw optional creator Page ID / Watermark even during pauses between cues
        val wm = config.watermarkText.trim()
        if (wm.isNotEmpty()) {
            drawCreatorWatermark(canvas, canvasWidth, canvasHeight, wm, config.watermarkPosition, unitScale)
        }

        val found = findActiveCue(cues, timeMs)
        val activeCue = found ?: previewFallbackCue ?: return null
        if (activeCue.words.isEmpty()) return null

        val effectiveTimeMs = if (found != null) {
            timeMs
        } else {
            activeCue.startMs + ((activeCue.endMs - activeCue.startMs) / 2L)
        }

        val typeface = fontRegistry.getTypeface(config.font, config.customFontPath)
        val textSizePx = (config.fontSizeSp * unitScale).coerceAtLeast(12f)

        val displayWords = if (config.persianDigitsInSubtitles) {
            activeCue.words.map { w -> w.copy(text = w.text.toPersianDigits()) }
        } else {
            activeCue.words
        }

        fillPaint.reset()
        fillPaint.isAntiAlias = true
        fillPaint.isSubpixelText = true
        fillPaint.typeface = typeface
        fillPaint.textSize = textSizePx
        fillPaint.textAlign = Paint.Align.LEFT
        if (config.preset == SubtitleStylePreset.CINEMATIC) {
            fillPaint.letterSpacing = 0.04f
        }

        strokePaint.typeface = typeface
        strokePaint.textSize = textSizePx
        strokePaint.textAlign = Paint.Align.LEFT
        strokePaint.strokeWidth = (config.strokeWidthPx * unitScale).coerceAtLeast(0f)
        strokePaint.letterSpacing = fillPaint.letterSpacing

        val maxLineWidth = canvasWidth * 0.86f
        val effectivePosX = (activeCue.customPositionX ?: config.positionX).coerceIn(0.12f, 0.88f)
        val effectivePosY = (activeCue.customPositionY ?: config.positionY).coerceIn(0.10f, 0.92f)
        val anchorX = canvasWidth * effectivePosX
        val anchorY = canvasHeight * effectivePosY

        val layout = layoutWordsRtl(
            words = displayWords,
            paint = fillPaint,
            anchorX = anchorX,
            anchorY = anchorY,
            maxLineWidth = maxLineWidth,
            lineSpacingMult = config.lineSpacingMultiplier,
            canvasWidth = canvasWidth,
            canvasHeight = canvasHeight
        )

        val anim = computeEntryExitTransform(
            timeMs = effectiveTimeMs,
            cueStartMs = activeCue.startMs,
            cueEndMs = activeCue.endMs,
            animation = config.animation,
            unitScale = unitScale
        )
        if (anim.alpha <= 0.01f) return null

        val activeWordIdx = findActiveWordIndex(activeCue.words, effectiveTimeMs)

        // Composite stroke + fill + shadow at full 100% opacity inside a saveLayerAlpha group
        // so the dark outline NEVER bleeds through translucent white text during fade-in/fade-out!
        // When Media3 OverlaySettings.setAlphaScale handles fade in hardware (externalAlphaHandled),
        // we draw at full 1.0 opacity directly to eliminate double-premultiplied dark grey halos!
        val fadeAlpha = 1f
        val saveCount = if (!externalAlphaHandled && anim.alpha < 0.995f) {
            val layerAlpha = (anim.alpha * 255f).toInt().coerceIn(0, 255)
            canvas.saveLayerAlpha(0f, 0f, canvasWidth, canvasHeight, layerAlpha)
        } else {
            canvas.save()
        }
        canvas.translate(0f, anim.translateY)
        if (abs(config.rotationDegrees) > 0.25f) {
            canvas.rotate(config.rotationDegrees.coerceIn(-30f, 30f), layout.bounds.centerX(), layout.bounds.centerY())
        }
        if (anim.scale != 1f) {
            canvas.scale(anim.scale, anim.scale, layout.bounds.centerX(), layout.bounds.centerY())
        }

        // 1. Cue-level background card (Cinematic, Glass Pill, Full Box, News Bar, Typewriter, or custom)
        val effectiveBgAlpha = config.backgroundAlpha.coerceIn(0f, 1f)
        if (effectiveBgAlpha > 0.01f) {
            val padH = (if (config.preset == SubtitleStylePreset.NEWS_BAR) 22f else 18f) * unitScale
            val padV = 11f * unitScale
            val bgRect = RectF(
                layout.bounds.left - padH,
                layout.bounds.top - padV,
                layout.bounds.right + padH,
                layout.bounds.bottom + padV
            )
            val baseColor = config.backgroundColorArgb.toInt()
            val finalAlpha = (Color.alpha(baseColor) * effectiveBgAlpha * fadeAlpha).toInt().coerceIn(0, 255)
            bgPaint.color = Color.argb(finalAlpha, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
            val radius = config.backgroundCornerRadiusPx * unitScale
            canvas.drawRoundRect(bgRect, radius, radius, bgPaint)

            // Frosted Glass subtle luminous hairline border
            if (config.preset == SubtitleStylePreset.GLASS_PILL) {
                bgBorderPaint.color = applyAlpha(0x55FFFFFF, fadeAlpha)
                bgBorderPaint.strokeWidth = 1.6f * unitScale
                canvas.drawRoundRect(bgRect, radius, radius, bgBorderPaint)
            }

            // News / Podcast Bar right-side RTL vertical accent ribbon
            if (config.preset == SubtitleStylePreset.NEWS_BAR) {
                pillPaint.color = applyAlpha(config.activeWordColorArgb.toInt(), fadeAlpha)
                val barW = 6f * unitScale
                val ribbon = RectF(
                    bgRect.right - barW - 4f * unitScale,
                    bgRect.top + 5f * unitScale,
                    bgRect.right - 4f * unitScale,
                    bgRect.bottom - 5f * unitScale
                )
                canvas.drawRoundRect(ribbon, barW, barW, pillPaint)
            }
        }

        // 2. Render style-specific typography & animation
        when (config.preset) {
            SubtitleStylePreset.HIGHLIGHT -> {
                drawHighlightPill(canvas, layout, activeWordIdx, effectiveTimeMs, config, unitScale, fadeAlpha)
                drawStandardWords(canvas, layout, activeWordIdx, config, unitScale, fadeAlpha, highlightActive = true)
            }
            SubtitleStylePreset.UNDERLINE -> {
                drawUnderlineSweep(canvas, layout, activeWordIdx, effectiveTimeMs, config, unitScale, fadeAlpha)
                drawStandardWords(canvas, layout, activeWordIdx, config, unitScale, fadeAlpha, highlightActive = false)
            }
            SubtitleStylePreset.TYPEWRITER -> {
                drawTypewriterWords(canvas, layout, effectiveTimeMs, config, unitScale, fadeAlpha)
            }
            SubtitleStylePreset.NEON -> {
                drawNeonWords(canvas, layout, activeWordIdx, config, unitScale, fadeAlpha)
            }
            SubtitleStylePreset.POPUP -> {
                drawPopUpWords(canvas, layout, activeWordIdx, effectiveTimeMs, config, unitScale, fadeAlpha)
            }
            SubtitleStylePreset.KARAOKE -> {
                drawKaraokeWords(canvas, layout, activeWordIdx, effectiveTimeMs, config, unitScale, fadeAlpha)
            }
            SubtitleStylePreset.INSTAGRAM -> {
                drawInstagramWords(canvas, layout, activeWordIdx, effectiveTimeMs, config, unitScale, fadeAlpha)
            }
            SubtitleStylePreset.HORMOZI -> {
                drawHormoziViralWords(canvas, layout, activeWordIdx, effectiveTimeMs, config, unitScale, fadeAlpha)
            }
            SubtitleStylePreset.COMIC_3D -> {
                drawComic3dWords(canvas, layout, activeWordIdx, effectiveTimeMs, config, unitScale, fadeAlpha)
            }
            SubtitleStylePreset.GRADIENT_FIRE -> {
                drawGradientFireWords(canvas, layout, activeWordIdx, effectiveTimeMs, config, unitScale, fadeAlpha)
            }
            SubtitleStylePreset.GLITCH_RGB -> {
                drawGlitchRgbWords(canvas, layout, activeWordIdx, effectiveTimeMs, config, unitScale, fadeAlpha)
            }
            SubtitleStylePreset.SINGLE_WORD -> {
                drawSingleWordStyle(canvas, layout, effectiveTimeMs, config, unitScale, fadeAlpha)
            }
            SubtitleStylePreset.GLASS_PILL,
            SubtitleStylePreset.FULL_BOX -> {
                drawStandardWords(canvas, layout, activeWordIdx, config, unitScale, fadeAlpha, highlightActive = true)
            }
            SubtitleStylePreset.CLASSIC,
            SubtitleStylePreset.CINEMATIC,
            SubtitleStylePreset.NEWS_BAR,
            SubtitleStylePreset.MINIMAL -> {
                drawStandardWords(canvas, layout, activeWordIdx, config, unitScale, fadeAlpha, highlightActive = false)
            }
        }

        // 3. Smart Auto-Emoji floating badge above subtitle when enabled
        if (config.autoEmojiEnabled) {
            val activeText = displayWords.getOrNull(activeWordIdx)?.text
            val emoji = activeText?.let { PersianEmojiEngine.emojiForWord(it) }
                ?: PersianEmojiEngine.emojiForCueWords(displayWords.map { it.text })
            if (emoji != null) {
                val elapsed = (effectiveTimeMs - activeCue.startMs).coerceAtLeast(0L)
                val pop = 1f + 0.22f * springPulse(elapsed, 240f)
                emojiPaint.textSize = (textSizePx * 1.15f).coerceAtLeast(22f)
                emojiPaint.textAlign = Paint.Align.CENTER
                emojiPaint.alpha = (255 * fadeAlpha).toInt().coerceIn(0, 255)
                val emojiX = layout.bounds.centerX()
                val emojiY = (layout.bounds.top - 16f * unitScale).coerceAtLeast(emojiPaint.textSize)
                canvas.save()
                canvas.scale(pop, pop, emojiX, emojiY - emojiPaint.textSize * 0.35f)
                canvas.drawText(emoji, emojiX, emojiY, emojiPaint)
                canvas.restore()
            }
        }

        // 4. Optional Bilingual 2nd line rendered neatly beneath main Persian subtitle
        val hitBounds = RectF(layout.bounds)
        if (effectiveBgAlpha > 0.01f) {
            val padH = (if (config.preset == SubtitleStylePreset.NEWS_BAR) 22f else 18f) * unitScale
            val padV = 11f * unitScale
            hitBounds.inset(-padH, -padV)
        }

        val secondary = activeCue.secondaryText?.trim()
        if (!secondary.isNullOrEmpty()) {
            val secSize = (textSizePx * 0.62f).coerceAtLeast(11f)
            secondaryFillPaint.typeface = typeface
            secondaryFillPaint.textSize = secSize
            secondaryFillPaint.textAlign = Paint.Align.CENTER
            secondaryFillPaint.color = applyAlpha(0xF2F8FAFC.toInt(), fadeAlpha)

            secondaryStrokePaint.typeface = typeface
            secondaryStrokePaint.textSize = secSize
            secondaryStrokePaint.textAlign = Paint.Align.CENTER
            secondaryStrokePaint.strokeWidth = 3.5f * unitScale
            secondaryStrokePaint.color = applyAlpha(0xE6000000.toInt(), fadeAlpha)

            val secY = layout.bounds.bottom + secSize * 1.25f + 8f * unitScale
            canvas.drawText(secondary, layout.bounds.centerX(), secY, secondaryStrokePaint)
            canvas.drawText(secondary, layout.bounds.centerX(), secY, secondaryFillPaint)
            hitBounds.bottom = max(hitBounds.bottom, secY + secSize * 0.25f)
        }

        canvas.restoreToCount(saveCount)
        hitBounds.offset(0f, anim.translateY)
        return RenderedSubtitleHit(cue = activeCue, bounds = hitBounds)
    }

    private fun drawStandardWords(
        canvas: Canvas,
        layout: CueLayout,
        activeWordIdx: Int,
        config: StyleConfig,
        unitScale: Float,
        globalAlpha: Float,
        highlightActive: Boolean
    ) {
        val textColor = applyAlpha(config.textColorArgb.toInt(), globalAlpha)
        val strokeColor = applyAlpha(config.strokeColorArgb.toInt(), globalAlpha)
        val shadowRadius = config.shadowRadiusPx * unitScale
        val shadowColor = applyAlpha(config.shadowColorArgb.toInt(), globalAlpha)

        for (item in layout.words) {
            val isActive = highlightActive && item.indexInCue == activeWordIdx
            val wordColor = when {
                item.word.emphasisColorArgb != null -> applyAlpha(item.word.emphasisColorArgb.toInt(), globalAlpha)
                isActive -> applyAlpha(config.activeWordColorArgb.toInt(), globalAlpha)
                else -> textColor
            }
            val empScale = item.word.emphasisScale.coerceIn(0.85f, 1.5f)
            canvas.save()
            if (empScale != 1f) {
                canvas.scale(empScale, empScale, item.centerX, item.centerY)
            }
            drawSingleWordText(
                canvas = canvas,
                text = item.word.text,
                x = item.left,
                baselineY = item.baselineY,
                fillColor = wordColor,
                strokeColor = strokeColor,
                hasStroke = config.strokeWidthPx > 0.1f,
                shadowRadius = shadowRadius,
                shadowColor = shadowColor,
                unitScale = unitScale
            )
            canvas.restore()
        }
    }

    private fun drawHormoziViralWords(
        canvas: Canvas,
        layout: CueLayout,
        activeWordIdx: Int,
        timeMs: Long,
        config: StyleConfig,
        unitScale: Float,
        globalAlpha: Float
    ) {
        val palette = intArrayOf(
            config.activeWordColorArgb.toInt(),
            config.highlightPillColorArgb.toInt(),
            config.textColorArgb.toInt()
        )
        val strokeColor = applyAlpha(config.strokeColorArgb.toInt(), globalAlpha)
        val shadowRadius = config.shadowRadiusPx * unitScale
        val shadowColor = applyAlpha(config.shadowColorArgb.toInt(), globalAlpha)

        for (item in layout.words) {
            val isActive = item.indexInCue == activeWordIdx
            val color = when {
                item.word.emphasisColorArgb != null -> applyAlpha(item.word.emphasisColorArgb.toInt(), globalAlpha)
                isActive -> applyAlpha(palette[item.indexInCue % 2], globalAlpha)
                else -> applyAlpha(config.textColorArgb.toInt(), globalAlpha)
            }
            val scale = if (isActive) {
                val elapsed = (timeMs - item.word.startMs).coerceAtLeast(0L)
                1.04f + 0.12f * springPulse(elapsed, 160f)
            } else 0.98f
            val empScale = item.word.emphasisScale.coerceIn(0.85f, 1.5f)
            canvas.save()
            if (isActive) {
                canvas.rotate(if (item.indexInCue % 2 == 0) -1.5f else 1.5f, item.centerX, item.centerY)
            }
            canvas.scale(scale * empScale, scale * empScale, item.centerX, item.centerY)
            drawSingleWordText(
                canvas = canvas,
                text = item.word.text,
                x = item.left,
                baselineY = item.baselineY,
                fillColor = color,
                strokeColor = strokeColor,
                hasStroke = true,
                shadowRadius = shadowRadius,
                shadowColor = shadowColor,
                unitScale = unitScale
            )
            canvas.restore()
        }
    }

    private fun drawComic3dWords(
        canvas: Canvas,
        layout: CueLayout,
        activeWordIdx: Int,
        timeMs: Long,
        config: StyleConfig,
        unitScale: Float,
        globalAlpha: Float
    ) {
        val shadowColor = applyAlpha(config.strokeColorArgb.toInt(), globalAlpha)
        val idleColor = applyAlpha(config.textColorArgb.toInt(), globalAlpha)
        val activeColor = applyAlpha(config.activeWordColorArgb.toInt(), globalAlpha)

        for (item in layout.words) {
            val isActive = item.indexInCue == activeWordIdx
            val scale = if (isActive) {
                val elapsed = (timeMs - item.word.startMs).coerceAtLeast(0L)
                1.05f + 0.12f * springPulse(elapsed, 170f)
            } else 1f

            canvas.save()
            canvas.scale(scale, scale, item.centerX, item.centerY)

            // 3D stacked hard drop shadow extrusion layers
            fillPaint.clearShadowLayer()
            fillPaint.color = shadowColor
            strokePaint.clearShadowLayer()
            strokePaint.color = shadowColor
            for (layer in 4 downTo 1) {
                val dx = layer * 1.6f * unitScale
                val dy = layer * 2.1f * unitScale
                canvas.drawText(item.word.text, item.left + dx, item.baselineY + dy, strokePaint)
                canvas.drawText(item.word.text, item.left + dx, item.baselineY + dy, fillPaint)
            }

            // Front face with thick crisp outline
            canvas.drawText(item.word.text, item.left, item.baselineY, strokePaint)
            fillPaint.color = if (isActive) activeColor else idleColor
            canvas.drawText(item.word.text, item.left, item.baselineY, fillPaint)

            canvas.restore()
        }
    }

    private fun drawGradientFireWords(
        canvas: Canvas,
        layout: CueLayout,
        activeWordIdx: Int,
        timeMs: Long,
        config: StyleConfig,
        unitScale: Float,
        globalAlpha: Float
    ) {
        val startCol = applyAlpha(config.textColorArgb.toInt(), globalAlpha)
        val endCol = applyAlpha(config.activeWordColorArgb.toInt(), globalAlpha)
        val strokeColor = applyAlpha(config.strokeColorArgb.toInt(), globalAlpha)
        val shadowRadius = config.shadowRadiusPx * unitScale
        val shadowColor = applyAlpha(config.shadowColorArgb.toInt(), globalAlpha)

        val shader = LinearGradient(
            layout.bounds.left,
            layout.bounds.top,
            layout.bounds.right,
            layout.bounds.bottom,
            intArrayOf(startCol, 0xFFFF6B35.toInt(), endCol),
            null,
            Shader.TileMode.CLAMP
        )

        for (item in layout.words) {
            val isActive = item.indexInCue == activeWordIdx
            val scale = if (isActive) {
                val elapsed = (timeMs - item.word.startMs).coerceAtLeast(0L)
                1.03f + 0.11f * springPulse(elapsed, 165f)
            } else 1f

            canvas.save()
            if (scale != 1f) {
                canvas.scale(scale, scale, item.centerX, item.centerY)
            }
            if (config.strokeWidthPx > 0.1f) {
                strokePaint.color = strokeColor
                strokePaint.setShadowLayer(shadowRadius, 0f, 3f * unitScale, shadowColor)
                canvas.drawText(item.word.text, item.left, item.baselineY, strokePaint)
            }
            fillPaint.clearShadowLayer()
            fillPaint.shader = shader
            fillPaint.alpha = (255 * globalAlpha).toInt().coerceIn(0, 255)
            canvas.drawText(item.word.text, item.left, item.baselineY, fillPaint)
            fillPaint.shader = null
            canvas.restore()
        }
    }

    private fun drawGlitchRgbWords(
        canvas: Canvas,
        layout: CueLayout,
        activeWordIdx: Int,
        timeMs: Long,
        config: StyleConfig,
        unitScale: Float,
        globalAlpha: Float
    ) {
        val cyan = applyAlpha(config.activeWordColorArgb.toInt(), globalAlpha * 0.9f)
        val magenta = applyAlpha(config.highlightPillColorArgb.toInt(), globalAlpha * 0.9f)
        val white = applyAlpha(config.textColorArgb.toInt(), globalAlpha)
        val strokeColor = applyAlpha(config.strokeColorArgb.toInt(), globalAlpha)

        for (item in layout.words) {
            val isActive = item.indexInCue == activeWordIdx
            val jitter = if (isActive) {
                val phase = ((timeMs / 45L) % 3L).toInt()
                (2.8f + phase * 1.1f) * unitScale
            } else {
                1.6f * unitScale
            }

            fillPaint.clearShadowLayer()
            // Cyan offset channel
            fillPaint.color = cyan
            canvas.drawText(item.word.text, item.left - jitter, item.baselineY - 0.8f * unitScale, fillPaint)
            // Magenta/Red offset channel
            fillPaint.color = magenta
            canvas.drawText(item.word.text, item.left + jitter, item.baselineY + 0.8f * unitScale, fillPaint)

            // Crisp white main text with subtle outline
            drawSingleWordText(
                canvas = canvas,
                text = item.word.text,
                x = item.left,
                baselineY = item.baselineY,
                fillColor = white,
                strokeColor = strokeColor,
                hasStroke = config.strokeWidthPx > 0.1f,
                shadowRadius = 4f * unitScale,
                shadowColor = applyAlpha(0xAA000000.toInt(), globalAlpha),
                unitScale = unitScale
            )
        }
    }

    private fun drawUnderlineSweep(
        canvas: Canvas,
        layout: CueLayout,
        activeWordIdx: Int,
        timeMs: Long,
        config: StyleConfig,
        unitScale: Float,
        globalAlpha: Float
    ) {
        if (activeWordIdx !in layout.words.indices) return
        val current = layout.words[activeWordIdx]
        val barH = 5.5f * unitScale
        val barTop = current.bottom + 2f * unitScale

        val targetLeft = current.left - 3f * unitScale
        val targetRight = current.right + 3f * unitScale

        val (barLeft, barRight) = if (activeWordIdx > 0) {
            val prev = layout.words[activeWordIdx - 1]
            val elapsed = (timeMs - current.word.startMs).coerceAtLeast(0L)
            if (prev.lineIndex == current.lineIndex && elapsed < 100L) {
                val t = easeOutCubic(elapsed / 100f)
                lerp(prev.left - 3f * unitScale, targetLeft, t) to lerp(prev.right + 3f * unitScale, targetRight, t)
            } else targetLeft to targetRight
        } else targetLeft to targetRight

        pillPaint.color = applyAlpha(config.activeWordColorArgb.toInt(), globalAlpha)
        canvas.drawRoundRect(
            RectF(barLeft, barTop, barRight, barTop + barH),
            barH,
            barH,
            pillPaint
        )
    }

    private fun drawKaraokeWords(
        canvas: Canvas,
        layout: CueLayout,
        activeWordIdx: Int,
        timeMs: Long,
        config: StyleConfig,
        unitScale: Float,
        globalAlpha: Float
    ) {
        val spokenColor = applyAlpha(config.activeWordColorArgb.toInt(), globalAlpha)
        val upcomingColor = applyAlpha(config.textColorArgb.toInt(), globalAlpha * 0.85f)
        val strokeColor = applyAlpha(config.strokeColorArgb.toInt(), globalAlpha)
        val shadowRadius = config.shadowRadiusPx * unitScale
        val shadowColor = applyAlpha(config.shadowColorArgb.toInt(), globalAlpha)

        for (item in layout.words) {
            val isSpokenOrActive = item.indexInCue <= activeWordIdx
            val isActive = item.indexInCue == activeWordIdx
            val wordLift = if (isActive) {
                val wordProgress = progressInRange(timeMs, item.word.startMs, item.word.endMs)
                -sin(wordProgress * PI).toFloat() * 4.5f * unitScale
            } else 0f

            val wordColor = when {
                item.word.emphasisColorArgb != null -> applyAlpha(item.word.emphasisColorArgb.toInt(), globalAlpha)
                isSpokenOrActive -> spokenColor
                else -> upcomingColor
            }
            val empScale = item.word.emphasisScale.coerceIn(0.85f, 1.5f)
            canvas.save()
            if (empScale != 1f) canvas.scale(empScale, empScale, item.centerX, item.centerY)
            drawSingleWordText(
                canvas = canvas,
                text = item.word.text,
                x = item.left,
                baselineY = item.baselineY + wordLift,
                fillColor = wordColor,
                strokeColor = strokeColor,
                hasStroke = config.strokeWidthPx > 0.1f,
                shadowRadius = if (isActive) shadowRadius * 1.4f else shadowRadius,
                shadowColor = shadowColor,
                unitScale = unitScale
            )
            canvas.restore()
        }
    }

    private fun drawInstagramWords(
        canvas: Canvas,
        layout: CueLayout,
        activeWordIdx: Int,
        timeMs: Long,
        config: StyleConfig,
        unitScale: Float,
        globalAlpha: Float
    ) {
        val activeColor = applyAlpha(config.activeWordColorArgb.toInt(), globalAlpha)
        val idleColor = applyAlpha(config.textColorArgb.toInt(), globalAlpha)
        val strokeColor = applyAlpha(config.strokeColorArgb.toInt(), globalAlpha)
        val shadowRadius = config.shadowRadiusPx * unitScale
        val shadowColor = applyAlpha(config.shadowColorArgb.toInt(), globalAlpha)

        for (item in layout.words) {
            val isActive = item.indexInCue == activeWordIdx
            val scale = if (isActive) {
                val elapsed = (timeMs - item.word.startMs).coerceAtLeast(0L)
                1f + 0.10f * springPulse(elapsed, 170f)
            } else 1f

            val baseColor = when {
                item.word.emphasisColorArgb != null -> applyAlpha(item.word.emphasisColorArgb.toInt(), globalAlpha)
                isActive -> activeColor
                else -> idleColor
            }
            val empScale = item.word.emphasisScale.coerceIn(0.85f, 1.5f)
            canvas.save()
            if (scale * empScale != 1f) {
                canvas.scale(scale * empScale, scale * empScale, item.centerX, item.centerY)
            }
            drawSingleWordText(
                canvas = canvas,
                text = item.word.text,
                x = item.left,
                baselineY = item.baselineY,
                fillColor = baseColor,
                strokeColor = strokeColor,
                hasStroke = config.strokeWidthPx > 0.1f,
                shadowRadius = shadowRadius,
                shadowColor = shadowColor,
                unitScale = unitScale
            )
            canvas.restore()
        }
    }

    private fun drawPopUpWords(
        canvas: Canvas,
        layout: CueLayout,
        activeWordIdx: Int,
        timeMs: Long,
        config: StyleConfig,
        unitScale: Float,
        globalAlpha: Float
    ) {
        val activeColor = applyAlpha(config.activeWordColorArgb.toInt(), globalAlpha)
        val idleColor = applyAlpha(config.textColorArgb.toInt(), globalAlpha * 0.92f)
        val strokeColor = applyAlpha(config.strokeColorArgb.toInt(), globalAlpha)
        val shadowRadius = config.shadowRadiusPx * unitScale
        val shadowColor = applyAlpha(config.shadowColorArgb.toInt(), globalAlpha)

        val ordered = layout.words.sortedBy { if (it.indexInCue == activeWordIdx) 1 else 0 }
        for (item in ordered) {
            val isActive = item.indexInCue == activeWordIdx
            val scale = if (isActive) {
                val elapsed = (timeMs - item.word.startMs).coerceAtLeast(0L)
                1.08f + 0.22f * springPulse(elapsed, 200f)
            } else 0.96f

            val wordColor = when {
                item.word.emphasisColorArgb != null -> applyAlpha(item.word.emphasisColorArgb.toInt(), globalAlpha)
                isActive -> activeColor
                else -> idleColor
            }
            val empScale = item.word.emphasisScale.coerceIn(0.85f, 1.5f)
            canvas.save()
            canvas.scale(scale * empScale, scale * empScale, item.centerX, item.centerY)
            drawSingleWordText(
                canvas = canvas,
                text = item.word.text,
                x = item.left,
                baselineY = item.baselineY,
                fillColor = wordColor,
                strokeColor = strokeColor,
                hasStroke = config.strokeWidthPx > 0.1f,
                shadowRadius = if (isActive) shadowRadius * 1.4f else shadowRadius,
                shadowColor = shadowColor,
                unitScale = unitScale
            )
            canvas.restore()
        }
    }

    private fun drawNeonWords(
        canvas: Canvas,
        layout: CueLayout,
        activeWordIdx: Int,
        config: StyleConfig,
        unitScale: Float,
        globalAlpha: Float
    ) {
        val outerGlowColor = applyAlpha(config.neonGlowColorArgb.toInt(), globalAlpha * 0.95f)
        val innerGlowColor = applyAlpha(config.activeWordColorArgb.toInt(), globalAlpha)
        val coreWhite = applyAlpha(config.textColorArgb.toInt(), globalAlpha)

        glowPaint.set(fillPaint)
        glowPaint.style = Paint.Style.FILL_AND_STROKE

        val outerBlur = (max(8f, config.shadowRadiusPx) * unitScale).coerceAtLeast(2f)
        val innerBlur = (outerBlur * 0.42f).coerceAtLeast(1.5f)

        for (item in layout.words) {
            val isActive = item.indexInCue == activeWordIdx
            val bloomColor = if (isActive) innerGlowColor else outerGlowColor

            glowPaint.color = bloomColor
            glowPaint.strokeWidth = (if (isActive) 5f else 3.5f) * unitScale
            glowPaint.maskFilter = BlurMaskFilter(outerBlur, BlurMaskFilter.Blur.NORMAL)
            canvas.drawText(item.word.text, item.left, item.baselineY, glowPaint)

            glowPaint.color = if (isActive) coreWhite else bloomColor
            glowPaint.strokeWidth = 2f * unitScale
            glowPaint.maskFilter = BlurMaskFilter(innerBlur, BlurMaskFilter.Blur.NORMAL)
            canvas.drawText(item.word.text, item.left, item.baselineY, glowPaint)

            glowPaint.maskFilter = null
            fillPaint.clearShadowLayer()
            fillPaint.color = coreWhite
            canvas.drawText(item.word.text, item.left, item.baselineY, fillPaint)
        }
        glowPaint.maskFilter = null
    }

    private fun drawTypewriterWords(
        canvas: Canvas,
        layout: CueLayout,
        timeMs: Long,
        config: StyleConfig,
        unitScale: Float,
        globalAlpha: Float
    ) {
        val textColor = applyAlpha(config.textColorArgb.toInt(), globalAlpha)
        val strokeColor = applyAlpha(config.strokeColorArgb.toInt(), globalAlpha)
        val cursorColor = applyAlpha(config.activeWordColorArgb.toInt(), globalAlpha)
        val shadowRadius = config.shadowRadiusPx * unitScale
        val shadowColor = applyAlpha(config.shadowColorArgb.toInt(), globalAlpha)

        var cursorX: Float? = null
        var cursorTop = 0f
        var cursorBottom = 0f

        for (item in layout.words) {
            if (timeMs < item.word.startMs) continue

            val progress = progressInRange(timeMs, item.word.startMs, item.word.endMs)
            if (progress >= 0.99f) {
                drawSingleWordText(
                    canvas = canvas,
                    text = item.word.text,
                    x = item.left,
                    baselineY = item.baselineY,
                    fillColor = textColor,
                    strokeColor = strokeColor,
                    hasStroke = config.strokeWidthPx > 0.1f,
                    shadowRadius = shadowRadius,
                    shadowColor = shadowColor,
                    unitScale = unitScale
                )
                cursorX = item.left - 3f * unitScale
                cursorTop = item.top
                cursorBottom = item.bottom
            } else {
                val revealedWidth = item.width * progress.coerceIn(0.08f, 1f)
                val clipLeft = item.right - revealedWidth
                canvas.save()
                canvas.clipRect(
                    clipLeft - 2f * unitScale,
                    item.top - 12f * unitScale,
                    item.right + 8f * unitScale,
                    item.bottom + 12f * unitScale
                )
                drawSingleWordText(
                    canvas = canvas,
                    text = item.word.text,
                    x = item.left,
                    baselineY = item.baselineY,
                    fillColor = textColor,
                    strokeColor = strokeColor,
                    hasStroke = config.strokeWidthPx > 0.1f,
                    shadowRadius = shadowRadius,
                    shadowColor = shadowColor,
                    unitScale = unitScale
                )
                canvas.restore()
                cursorX = clipLeft - 2f * unitScale
                cursorTop = item.top
                cursorBottom = item.bottom
            }
        }

        if (cursorX != null) {
            val blinkOn = ((timeMs / 280L) % 2L) == 0L
            if (blinkOn) {
                cursorPaint.color = cursorColor
                val caretWidth = 3f * unitScale
                canvas.drawRoundRect(
                    cursorX - caretWidth,
                    cursorTop + 2f * unitScale,
                    cursorX,
                    cursorBottom - 2f * unitScale,
                    caretWidth,
                    caretWidth,
                    cursorPaint
                )
            }
        }
    }

    private fun drawHighlightPill(
        canvas: Canvas,
        layout: CueLayout,
        activeWordIdx: Int,
        timeMs: Long,
        config: StyleConfig,
        unitScale: Float,
        globalAlpha: Float
    ) {
        if (activeWordIdx !in layout.words.indices) return
        val current = layout.words[activeWordIdx]

        val padH = 10f * unitScale
        val padV = 5f * unitScale
        val targetRect = RectF(
            current.left - padH,
            current.top - padV,
            current.right + padH,
            current.bottom + padV
        )

        val finalRect = if (activeWordIdx > 0) {
            val prev = layout.words[activeWordIdx - 1]
            val elapsed = (timeMs - current.word.startMs).coerceAtLeast(0L)
            if (prev.lineIndex == current.lineIndex && elapsed < 95L) {
                val t = easeOutCubic(elapsed / 95f)
                val prevRect = RectF(
                    prev.left - padH,
                    prev.top - padV,
                    prev.right + padH,
                    prev.bottom + padV
                )
                RectF(
                    lerp(prevRect.left, targetRect.left, t),
                    lerp(prevRect.top, targetRect.top, t),
                    lerp(prevRect.right, targetRect.right, t),
                    lerp(prevRect.bottom, targetRect.bottom, t)
                )
            } else targetRect
        } else targetRect

        pillPaint.color = applyAlpha(config.highlightPillColorArgb.toInt(), globalAlpha)
        val radius = 12f * unitScale
        canvas.drawRoundRect(finalRect, radius, radius, pillPaint)
    }

    private fun drawSingleWordStyle(
        canvas: Canvas,
        layout: CueLayout,
        timeMs: Long,
        config: StyleConfig,
        unitScale: Float,
        globalAlpha: Float
    ) {
        val word = layout.words.firstOrNull() ?: return
        val elapsed = (timeMs - word.word.startMs).coerceAtLeast(0L)
        val punchScale = 1f + 0.16f * springPulse(elapsed, 160f)

        canvas.save()
        canvas.scale(punchScale, punchScale, word.centerX, word.centerY)
        drawSingleWordText(
            canvas = canvas,
            text = word.word.text,
            x = word.left,
            baselineY = word.baselineY,
            fillColor = applyAlpha(config.activeWordColorArgb.toInt(), globalAlpha),
            strokeColor = applyAlpha(config.strokeColorArgb.toInt(), globalAlpha),
            hasStroke = config.strokeWidthPx > 0.1f,
            shadowRadius = config.shadowRadiusPx * unitScale,
            shadowColor = applyAlpha(config.shadowColorArgb.toInt(), globalAlpha),
            unitScale = unitScale
        )
        canvas.restore()
    }

    private fun drawSingleWordText(
        canvas: Canvas,
        text: String,
        x: Float,
        baselineY: Float,
        fillColor: Int,
        strokeColor: Int,
        hasStroke: Boolean,
        shadowRadius: Float,
        shadowColor: Int,
        unitScale: Float
    ) {
        if (hasStroke) {
            strokePaint.color = strokeColor
            if (shadowRadius > 0.5f) {
                strokePaint.setShadowLayer(shadowRadius, 0f, 3f * unitScale, shadowColor)
            } else {
                strokePaint.clearShadowLayer()
            }
            canvas.drawText(text, x, baselineY, strokePaint)
            fillPaint.clearShadowLayer()
        } else if (shadowRadius > 0.5f) {
            fillPaint.setShadowLayer(shadowRadius, 0f, 3f * unitScale, shadowColor)
        } else {
            fillPaint.clearShadowLayer()
        }

        fillPaint.color = fillColor
        canvas.drawText(text, x, baselineY, fillPaint)
    }

    private fun layoutWordsRtl(
        words: List<TimedWord>,
        paint: TextPaint,
        anchorX: Float,
        anchorY: Float,
        maxLineWidth: Float,
        lineSpacingMult: Float,
        canvasWidth: Float,
        canvasHeight: Float
    ): CueLayout {
        val fm = paint.fontMetrics
        val lineHeight = (fm.descent - fm.ascent) * lineSpacingMult.coerceIn(1.0f, 1.8f)
        val spaceWidth = max(paint.measureText(" ") * 1.35f, paint.textSize * 0.30f)

        data class Measured(val word: TimedWord, val index: Int, val width: Float)
        val measured = words.mapIndexed { idx, w -> Measured(w, idx, paint.measureText(w.text)) }

        val lines = mutableListOf<MutableList<Measured>>()
        var currentLine = mutableListOf<Measured>()
        var currentWidth = 0f

        for (m in measured) {
            val addWidth = if (currentLine.isEmpty()) m.width else spaceWidth + m.width
            if (currentLine.isNotEmpty() && currentWidth + addWidth > maxLineWidth) {
                lines.add(currentLine)
                currentLine = mutableListOf(m)
                currentWidth = m.width
            } else {
                currentLine.add(m)
                currentWidth += addWidth
            }
        }
        if (currentLine.isNotEmpty()) lines.add(currentLine)

        val totalHeight = lineHeight * lines.size
        val topOfBlock = (anchorY - totalHeight * 0.5f).coerceIn(24f, max(24f, canvasHeight - totalHeight - 24f))

        val laidOut = mutableListOf<LaidOutWord>()
        var minLeft = Float.MAX_VALUE
        var maxRight = Float.MIN_VALUE
        var minTop = Float.MAX_VALUE
        var maxBottom = Float.MIN_VALUE

        lines.forEachIndexed { lineIdx, line ->
            val lineTotalWidth = line.sumOf { it.width.toDouble() }.toFloat() + spaceWidth * max(0, line.size - 1)
            val halfW = lineTotalWidth * 0.5f
            val clampedCenterX = anchorX.coerceIn(halfW + 16f, max(halfW + 16f, canvasWidth - halfW - 16f))

            var rightCursor = clampedCenterX + halfW
            val baselineY = topOfBlock + lineIdx * lineHeight - fm.ascent
            val wordTop = baselineY + fm.ascent
            val wordBottom = baselineY + fm.descent

            for (m in line) {
                val wordRight = rightCursor
                val wordLeft = rightCursor - m.width
                laidOut.add(
                    LaidOutWord(
                        word = m.word,
                        indexInCue = m.index,
                        left = wordLeft,
                        right = wordRight,
                        baselineY = baselineY,
                        top = wordTop,
                        bottom = wordBottom,
                        width = m.width,
                        lineIndex = lineIdx
                    )
                )
                minLeft = min(minLeft, wordLeft)
                maxRight = max(maxRight, wordRight)
                minTop = min(minTop, wordTop)
                maxBottom = max(maxBottom, wordBottom)

                rightCursor = wordLeft - spaceWidth
            }
        }

        val bounds = if (laidOut.isNotEmpty()) {
            RectF(minLeft, minTop, maxRight, maxBottom)
        } else {
            RectF(anchorX - 50f, anchorY - 20f, anchorX + 50f, anchorY + 20f)
        }
        return CueLayout(laidOut, bounds)
    }

    private data class AnimTransform(val alpha: Float, val scale: Float, val translateY: Float)

    private fun computeEntryExitTransform(
        timeMs: Long,
        cueStartMs: Long,
        cueEndMs: Long,
        animation: EntryExitAnimation,
        unitScale: Float
    ): AnimTransform {
        if (animation == EntryExitAnimation.NONE) return AnimTransform(1f, 1f, 0f)
        val enterDur = 115f
        val exitDur = 75f
        val sinceStart = (timeMs - cueStartMs).coerceAtLeast(0L).toFloat()
        val untilEnd = (cueEndMs - timeMs).coerceAtLeast(0L).toFloat()

        val enterT = (sinceStart / enterDur).coerceIn(0f, 1f)
        val exitT = if (cueEndMs - cueStartMs > 240L) (untilEnd / exitDur).coerceIn(0f, 1f) else 1f
        val alpha = min(enterT, exitT)

        return when (animation) {
            EntryExitAnimation.NONE -> AnimTransform(1f, 1f, 0f)
            EntryExitAnimation.FADE -> AnimTransform(alpha = alpha, scale = 1f, translateY = 0f)
            EntryExitAnimation.POP_SPRING -> {
                val scale = if (enterT < 1f) 0.72f + 0.28f * easeOutBack(enterT) else 0.94f + 0.06f * exitT
                AnimTransform(alpha = alpha, scale = scale, translateY = 0f)
            }
            EntryExitAnimation.SLIDE_UP -> {
                val dy = (1f - easeOutCubic(enterT)) * 20f * unitScale
                AnimTransform(alpha = alpha, scale = 1f, translateY = dy)
            }
            EntryExitAnimation.ZOOM -> {
                val scale = if (enterT < 1f) 0.68f + 0.32f * easeOutBack(enterT) else 0.92f + 0.08f * exitT
                AnimTransform(alpha = alpha, scale = scale, translateY = 0f)
            }
        }
    }

    private fun findActiveWordIndex(words: List<TimedWord>, timeMs: Long): Int {
        if (words.isEmpty()) return -1
        for (i in words.indices) {
            if (timeMs in words[i].startMs..words[i].endMs) return i
        }
        var lastStarted = 0
        for (i in words.indices) {
            if (timeMs >= words[i].startMs) lastStarted = i
        }
        return lastStarted
    }

    private fun progressInRange(value: Long, start: Long, end: Long): Float {
        val span = (end - start).coerceAtLeast(1L)
        return ((value - start).toFloat() / span.toFloat()).coerceIn(0f, 1f)
    }

    private fun springPulse(elapsedMs: Long, durationMs: Float): Float {
        if (elapsedMs < 0L || elapsedMs > durationMs) return 0f
        val t = elapsedMs / durationMs
        return (sin(t * PI) * exp(-2.0 * t)).toFloat().coerceAtLeast(0f)
    }

    private fun easeOutCubic(t: Float): Float {
        val inv = 1f - t.coerceIn(0f, 1f)
        return 1f - inv * inv * inv
    }

    private fun easeOutBack(t: Float): Float {
        val c1 = 1.70158f
        val c3 = c1 + 1f
        val x = t.coerceIn(0f, 1f) - 1f
        return 1f + c3 * x * x * x + c1 * x * x
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun drawCreatorWatermark(
        canvas: Canvas,
        canvasWidth: Float,
        canvasHeight: Float,
        text: String,
        position: WatermarkPosition,
        unitScale: Float
    ) {
        watermarkTextPaint.typeface = fontRegistry.getTypeface(PersianFontFamily.VAZIRMATN_BOLD)
        watermarkTextPaint.textSize = (16f * unitScale).coerceAtLeast(10f)
        watermarkTextPaint.textAlign = Paint.Align.CENTER
        watermarkTextPaint.color = 0xE6FFFFFF.toInt()
        watermarkTextPaint.setShadowLayer(4f * unitScale, 0f, 1.5f * unitScale, 0x99000000.toInt())

        val textW = watermarkTextPaint.measureText(text)
        val fm = watermarkTextPaint.fontMetrics
        val textH = fm.descent - fm.ascent
        val padH = 12f * unitScale
        val padV = 6f * unitScale
        val pillW = textW + padH * 2f
        val pillH = textH + padV * 2f
        val marginX = canvasWidth * 0.055f
        val marginTop = canvasHeight * 0.055f
        val marginBottom = canvasHeight * 0.065f

        val left = when (position) {
            WatermarkPosition.TOP_LEFT, WatermarkPosition.BOTTOM_LEFT -> marginX
            WatermarkPosition.TOP_RIGHT, WatermarkPosition.BOTTOM_RIGHT -> (canvasWidth - marginX - pillW).coerceAtLeast(marginX)
            WatermarkPosition.TOP_CENTER -> (canvasWidth - pillW) * 0.5f
        }
        val top = when (position) {
            WatermarkPosition.TOP_LEFT, WatermarkPosition.TOP_RIGHT, WatermarkPosition.TOP_CENTER -> marginTop
            WatermarkPosition.BOTTOM_LEFT, WatermarkPosition.BOTTOM_RIGHT -> (canvasHeight - marginBottom - pillH).coerceAtLeast(marginTop)
        }

        val rect = RectF(left, top, left + pillW, top + pillH)
        watermarkBgPaint.color = 0x7A0B0D14.toInt()
        canvas.drawRoundRect(rect, pillH * 0.5f, pillH * 0.5f, watermarkBgPaint)
        val textY = rect.centerY() - (fm.ascent + fm.descent) * 0.5f
        canvas.drawText(text, rect.centerX(), textY, watermarkTextPaint)
    }

    private fun applyAlpha(color: Int, alphaMult: Float): Int {
        val a = (Color.alpha(color) * alphaMult.coerceIn(0f, 1f)).toInt().coerceIn(0, 255)
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
    }

    companion object {
        /**
         * Returns the exact entry/exit animation alpha [0..1] for [timeMs] so Media3's
         * OverlaySettings.setAlphaScale can fade subtitles cleanly in GPU hardware without
         * double-premultiplied dark grey halos!
         */
        fun computeAnimationAlpha(
            timeMs: Long,
            cues: List<SubtitleCue>,
            config: StyleConfig
        ): Float {
            val cue = findActiveCue(cues, timeMs) ?: return 0f
            if (config.animation == EntryExitAnimation.NONE) return 1f
            val enterDur = 115f
            val exitDur = 75f
            val sinceStart = (timeMs - cue.startMs).coerceAtLeast(0L).toFloat()
            val untilEnd = (cue.endMs - timeMs).coerceAtLeast(0L).toFloat()
            val enterT = (sinceStart / enterDur).coerceIn(0f, 1f)
            val exitT = if (cue.endMs - cue.startMs > 240L) (untilEnd / exitDur).coerceIn(0f, 1f) else 1f
            return min(enterT, exitT)
        }

        /**
         * Overlap-safe active cue lookup: returns the latest cue containing [timeMs] so manual
         * timing adjustments or overlapping cues never silently disappear during playback or export.
         */
        fun findActiveCue(cues: List<SubtitleCue>, timeMs: Long): SubtitleCue? {
            if (cues.isEmpty()) return null
            var match: SubtitleCue? = null
            for (cue in cues) {
                if (timeMs in cue.startMs..cue.endMs) {
                    match = cue
                }
            }
            return match
        }

        /**
         * Returns the active cue at [timeMs], or the closest cue to [timeMs] when paused inside
         * a brief silence gap (prevents jumping back to cue #0 from second 00:00!).
         */
        fun findNearestCue(cues: List<SubtitleCue>, timeMs: Long): SubtitleCue? {
            if (cues.isEmpty()) return null
            findActiveCue(cues, timeMs)?.let { return it }
            var best: SubtitleCue = cues.first()
            var bestDist = Long.MAX_VALUE
            for (cue in cues) {
                val dist = when {
                    timeMs < cue.startMs -> cue.startMs - timeMs
                    timeMs > cue.endMs -> timeMs - cue.endMs
                    else -> 0L
                }
                if (dist < bestDist) {
                    bestDist = dist
                    best = cue
                }
            }
            return best
        }
    }
}
