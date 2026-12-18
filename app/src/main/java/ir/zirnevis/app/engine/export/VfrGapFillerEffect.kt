package ir.zirnevis.app.engine.export

import android.content.Context
import android.opengl.GLES20
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.GlObjectsProvider
import androidx.media3.common.GlTextureInfo
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.google.common.util.concurrent.MoreExecutors
import java.util.concurrent.Executor
import kotlin.math.roundToLong

/**
 * Media3 1.5.0 [GlEffect] that eliminates frozen/stuttering subtitles on Variable Frame Rate (VFR)
 * Android screen recordings (which often drop to 2-3 fps — holding single frames for 350-500ms!).
 *
 * Placed immediately BEFORE [androidx.media3.effect.OverlayEffect]:
 *  - Normal 24/30/60fps videos (frame gaps <= 52ms): passes through 1:1 with ZERO extra frames!
 *  - VFR screen recordings (frame gaps > 52ms): duplicates the held background frame smoothly at
 *    [targetFps] (30fps = every 33.3ms) so OverlayEffect renders silky-smooth animated Persian
 *    subtitles across static screens with zero stuck/frozen frames!
 *
 * Uses a strictly bounded 2-texture lookahead state machine so upstream & downstream backpressure
 * can never deadlock or leak OpenGL textures.
 */
@OptIn(UnstableApi::class)
class VfrGapFillerEffect(
    private val targetFps: Float = 30f,
    private val expectedDurationUs: Long = C.TIME_UNSET
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return VfrGapFillerShaderProgram(
            useHdr = useHdr,
            targetFps = targetFps,
            expectedDurationUs = expectedDurationUs
        )
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = false

    companion object {
        private const val MAX_FILLER_FRAMES_PER_GAP = 90 // Cap at ~3s per gap so corrupt timestamps never loop

        /**
         * Pure deterministic timestamp generator (covered by JVM unit tests):
         * Returns `[prevPtsUs]` plus 30fps filler timestamps whenever `(nextPtsUs - prevPtsUs) > gapThresholdUs`.
         */
        fun buildFilledTimestamps(
            prevPtsUs: Long,
            nextPtsUs: Long,
            frameIntervalUs: Long,
            gapThresholdUs: Long,
            maxFillers: Int = MAX_FILLER_FRAMES_PER_GAP
        ): List<Long> {
            val result = ArrayList<Long>(8)
            result.add(prevPtsUs)
            val gap = nextPtsUs - prevPtsUs
            if (gap <= gapThresholdUs || frameIntervalUs <= 0L) {
                return result
            }
            val stopBefore = nextPtsUs - (frameIntervalUs / 2L)
            var ts = prevPtsUs + frameIntervalUs
            var count = 0
            while (ts < stopBefore && count < maxFillers) {
                result.add(ts)
                ts += frameIntervalUs
                count++
            }
            return result
        }

        fun buildTrailingTimestamps(
            lastPtsUs: Long,
            expectedDurationUs: Long,
            frameIntervalUs: Long,
            gapThresholdUs: Long,
            maxFillers: Int = MAX_FILLER_FRAMES_PER_GAP
        ): List<Long> {
            val result = ArrayList<Long>(8)
            result.add(lastPtsUs)
            if (expectedDurationUs == C.TIME_UNSET || frameIntervalUs <= 0L) return result
            val trailingGap = expectedDurationUs - lastPtsUs
            if (trailingGap <= gapThresholdUs) return result
            var ts = lastPtsUs + frameIntervalUs
            var count = 0
            while (ts <= expectedDurationUs && count < maxFillers) {
                result.add(ts)
                ts += frameIntervalUs
                count++
            }
            return result
        }
    }
}

@OptIn(UnstableApi::class)
private class VfrGapFillerShaderProgram(
    private val useHdr: Boolean,
    targetFps: Float,
    private val expectedDurationUs: Long
) : GlShaderProgram {

    private val frameIntervalUs: Long = (1_000_000.0 / targetFps.coerceIn(15f, 60f)).roundToLong()
    private val gapThresholdUs: Long = (frameIntervalUs * 1.55).roundToLong() // ~51.7ms for 30fps

    private val glProgram: GlProgram = try {
        GlProgram(VERTEX_SHADER, FRAGMENT_SHADER).apply {
            setBufferAttribute(
                "aFramePosition",
                GlUtil.getNormalizedCoordinateBounds(),
                GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
            )
        }
    } catch (e: Exception) {
        throw VideoFrameProcessingException.from(e)
    }

    private var inputListener: GlShaderProgram.InputListener = object : GlShaderProgram.InputListener {}
    private var outputListener: GlShaderProgram.OutputListener = object : GlShaderProgram.OutputListener {}
    private var errorListener: GlShaderProgram.ErrorListener = GlShaderProgram.ErrorListener {}
    private var errorListenerExecutor: Executor = MoreExecutors.directExecutor()

    private var slotA: GlTextureInfo? = null
    private var slotB: GlTextureInfo? = null

    private var heldTexture: GlTextureInfo? = null
    private var heldPtsUs: Long = C.TIME_UNSET
    private var nextTexture: GlTextureInfo? = null
    private var nextPtsUs: Long = C.TIME_UNSET
    private var hasNext: Boolean = false

    private val pendingTimestamps = ArrayDeque<Long>()
    private var outputInFlight: Boolean = false
    private var inputStreamEnded: Boolean = false
    private var outputStreamEnded: Boolean = false

    override fun setInputListener(inputListener: GlShaderProgram.InputListener) {
        this.inputListener = inputListener
        if (!hasNext && !outputInFlight && !inputStreamEnded) {
            inputListener.onReadyToAcceptInputFrame()
        }
    }

    override fun setOutputListener(outputListener: GlShaderProgram.OutputListener) {
        this.outputListener = outputListener
    }

    override fun setErrorListener(executor: Executor, errorListener: GlShaderProgram.ErrorListener) {
        this.errorListenerExecutor = executor
        this.errorListener = errorListener
    }

    override fun queueInputFrame(
        glObjectsProvider: GlObjectsProvider,
        inputTexture: GlTextureInfo,
        presentationTimeUs: Long
    ) {
        try {
            if (heldTexture == null) {
                val dst = ensureSlotA(glObjectsProvider, inputTexture.width, inputTexture.height)
                copyTexture(inputTexture, dst)
                heldTexture = dst
                heldPtsUs = presentationTimeUs
                inputListener.onInputFrameProcessed(inputTexture)
                inputListener.onReadyToAcceptInputFrame()
                return
            }

            // Copy incoming frame into the free slot and release upstream texture immediately
            val useSlotB = heldTexture === slotA
            val dst = if (useSlotB) {
                ensureSlotB(glObjectsProvider, inputTexture.width, inputTexture.height)
            } else {
                ensureSlotA(glObjectsProvider, inputTexture.width, inputTexture.height)
            }
            copyTexture(inputTexture, dst)
            inputListener.onInputFrameProcessed(inputTexture)

            nextTexture = dst
            nextPtsUs = presentationTimeUs
            hasNext = true

            pendingTimestamps.clear()
            val timestamps = VfrGapFillerEffect.buildFilledTimestamps(
                prevPtsUs = heldPtsUs,
                nextPtsUs = presentationTimeUs,
                frameIntervalUs = frameIntervalUs,
                gapThresholdUs = gapThresholdUs
            )
            for (ts in timestamps) {
                pendingTimestamps.addLast(ts)
            }

            emitNextPendingOrAdvance()
        } catch (e: Exception) {
            dispatchError(e)
        }
    }

    override fun releaseOutputFrame(outputTexture: GlTextureInfo) {
        outputInFlight = false
        emitNextPendingOrAdvance()
    }

    override fun signalEndOfCurrentInputStream() {
        inputStreamEnded = true
        if (!outputInFlight && pendingTimestamps.isEmpty() && !hasNext) {
            enqueueFinalHeldFrameOrFinish()
        }
    }

    override fun flush() {
        pendingTimestamps.clear()
        heldTexture = null
        heldPtsUs = C.TIME_UNSET
        nextTexture = null
        nextPtsUs = C.TIME_UNSET
        hasNext = false
        outputInFlight = false
        inputStreamEnded = false
        outputStreamEnded = false
        inputListener.onFlush()
        inputListener.onReadyToAcceptInputFrame()
    }

    override fun release() {
        try {
            slotA?.release()
            slotB?.release()
            slotA = null
            slotB = null
            heldTexture = null
            nextTexture = null
            glProgram.delete()
        } catch (e: Exception) {
            throw VideoFrameProcessingException.from(e)
        }
    }

    private fun emitNextPendingOrAdvance() {
        if (outputInFlight) return

        val currentHeld = heldTexture
        if (currentHeld != null && pendingTimestamps.isNotEmpty()) {
            val ts = pendingTimestamps.removeFirst()
            outputInFlight = true
            outputListener.onOutputFrameAvailable(currentHeld, ts)
            return
        }

        if (hasNext) {
            heldTexture = nextTexture
            heldPtsUs = nextPtsUs
            nextTexture = null
            nextPtsUs = C.TIME_UNSET
            hasNext = false

            if (inputStreamEnded) {
                enqueueFinalHeldFrameOrFinish()
            } else {
                inputListener.onReadyToAcceptInputFrame()
            }
            return
        }

        if (inputStreamEnded && !outputStreamEnded) {
            outputStreamEnded = true
            outputListener.onCurrentOutputStreamEnded()
        }
    }

    private fun enqueueFinalHeldFrameOrFinish() {
        val finalTex = heldTexture
        val finalPts = heldPtsUs
        if (finalTex != null && finalPts != C.TIME_UNSET) {
            heldPtsUs = C.TIME_UNSET
            val trailing = VfrGapFillerEffect.buildTrailingTimestamps(
                lastPtsUs = finalPts,
                expectedDurationUs = expectedDurationUs,
                frameIntervalUs = frameIntervalUs,
                gapThresholdUs = gapThresholdUs
            )
            for (ts in trailing) {
                pendingTimestamps.addLast(ts)
            }
            if (pendingTimestamps.isNotEmpty()) {
                val ts = pendingTimestamps.removeFirst()
                outputInFlight = true
                outputListener.onOutputFrameAvailable(finalTex, ts)
                return
            }
        }
        if (!outputStreamEnded) {
            outputStreamEnded = true
            outputListener.onCurrentOutputStreamEnded()
        }
    }

    private fun ensureSlotA(glObjectsProvider: GlObjectsProvider, w: Int, h: Int): GlTextureInfo {
        val existing = slotA
        if (existing != null && existing.width == w && existing.height == h) return existing
        existing?.release()
        val texId = GlUtil.createTexture(w, h, useHdr)
        return glObjectsProvider.createBuffersForTexture(texId, w, h).also { slotA = it }
    }

    private fun ensureSlotB(glObjectsProvider: GlObjectsProvider, w: Int, h: Int): GlTextureInfo {
        val existing = slotB
        if (existing != null && existing.width == w && existing.height == h) return existing
        existing?.release()
        val texId = GlUtil.createTexture(w, h, useHdr)
        return glObjectsProvider.createBuffersForTexture(texId, w, h).also { slotB = it }
    }

    private fun copyTexture(src: GlTextureInfo, dst: GlTextureInfo) {
        GlUtil.focusFramebufferUsingCurrentContext(dst.fboId, dst.width, dst.height)
        GLES20.glDisable(GLES20.GL_BLEND)
        GlUtil.clearFocusedBuffers()
        glProgram.use()
        glProgram.setSamplerTexIdUniform("uTexSampler", src.texId, 0)
        glProgram.bindAttributesAndUniforms()
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GlUtil.checkGlError()
    }

    private fun dispatchError(e: Exception) {
        errorListenerExecutor.execute {
            errorListener.onError(VideoFrameProcessingException.from(e))
        }
    }

    companion object {
        private const val VERTEX_SHADER =
            "attribute vec4 aFramePosition;\n" +
                "varying vec2 vTexSamplingCoord;\n" +
                "void main() {\n" +
                "  gl_Position = aFramePosition;\n" +
                "  vTexSamplingCoord = vec2(aFramePosition.x * 0.5 + 0.5, aFramePosition.y * 0.5 + 0.5);\n" +
                "}\n"

        private const val FRAGMENT_SHADER =
            "precision mediump float;\n" +
                "uniform sampler2D uTexSampler;\n" +
                "varying vec2 vTexSamplingCoord;\n" +
                "void main() {\n" +
                "  gl_FragColor = texture2D(uTexSampler, vTexSamplingCoord);\n" +
                "}\n"
    }
}
