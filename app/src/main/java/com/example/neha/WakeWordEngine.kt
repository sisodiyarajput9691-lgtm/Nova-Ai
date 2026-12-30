package com.example.neha

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import java.util.Locale

data class WakeDetection(
    val rawTag: String,
    val displayPhrase: String,
)

/**
 * Single unified offline Sherpa-ONNX Zipformer keyword spotter supporting BOTH:
 *   1. "Hey Neha" (@HEY_NEHA)
 *   2. "Neha" (@NEHA)
 * inside one lightweight ONNX inference stream with independent sensitivity tuning.
 */
class WakeWordEngine(private val context: Context) {

    private var spotter: KeywordSpotter? = null
    private var stream: OnlineStream? = null

    private var lastHeyNehaThreshold: Float = -1f
    private var lastNehaThreshold: Float = -1f
    private var lastBoostScore: Float = -1f
    private var lastTriggerMs: Long = 0L
    private var usingEmptyBaseFile: Boolean = false
    private var activePhraseCount: Int = 0
    private var framesSinceHeartbeat: Int = 0
    private var peakSinceHeartbeat: Float = 0f

    @Synchronized
    fun ensureInitialized(
        heyNehaThreshold: Float,
        nehaThreshold: Float,
        boostScore: Float,
    ): Boolean {
        val hTh = heyNehaThreshold.coerceIn(0.10f, 0.60f)
        val nTh = nehaThreshold.coerceIn(0.15f, 0.70f)
        val boost = boostScore.coerceIn(1.0f, 2.8f)

        if (
            spotter != null &&
            stream != null &&
            lastHeyNehaThreshold == hTh &&
            lastNehaThreshold == nTh &&
            lastBoostScore == boost
        ) {
            return true
        }

        // Fast path: when only thresholds/boost changed, keep the loaded ONNX model
        // and replace only the lightweight OnlineStream (~3ms instead of ~3.4s!).
        val existingSpotter = spotter
        if (existingSpotter != null) {
            return try {
                val (dynamicKeywords, phraseCount) = buildDynamicKeywordsFromTemplate(hTh, nTh, boost)
                val newStream = createStreamSafely(existingSpotter, dynamicKeywords)
                val oldStream = stream
                stream = newStream
                runCatching { oldStream?.release() }
                lastHeyNehaThreshold = hTh
                lastNehaThreshold = nTh
                lastBoostScore = boost
                activePhraseCount = phraseCount
                framesSinceHeartbeat = 0
                peakSinceHeartbeat = 0f
                Log.i(
                    "Neha/WakeWord",
                    String.format(
                        Locale.US,
                        "KWS stream updated in-place (Hey Neha th=%.2f, Neha th=%.2f, boost=%.2f, phrases=%d, emptyBase=%s)",
                        hTh, nTh, boost, phraseCount, usingEmptyBaseFile,
                    )
                )
                true
            } catch (e: Throwable) {
                NehaCrashLogger.recordNonFatal(context, "WakeWord", "Stream refresh failed; reloading model", e)
                release()
                loadFullSpotter(hTh, nTh, boost)
            }
        }

        return loadFullSpotter(hTh, nTh, boost)
    }

    private fun loadFullSpotter(hTh: Float, nTh: Float, boost: Float): Boolean {
        release()

        return try {
            val modelConfig = OnlineModelConfig(
                transducer = OnlineTransducerModelConfig(
                    encoder = "$MODEL_DIR/encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
                    decoder = "$MODEL_DIR/decoder-epoch-12-avg-2-chunk-16-left-64.onnx",
                    joiner = "$MODEL_DIR/joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
                ),
                tokens = "$MODEL_DIR/tokens.txt",
                numThreads = 1,
                provider = "cpu",
                modelType = "zipformer2",
                debug = false,
            )

            // Use an empty base keywords file so ContextGraph::Build never appends default
            // keywords after createStream(dynamicKeywords) and overwrites user thresholds.
            val hasEmptyBase = assetExists("$MODEL_DIR/$EMPTY_KEYWORDS_FILE")
            val baseKeywordsPath = if (hasEmptyBase) {
                "$MODEL_DIR/$EMPTY_KEYWORDS_FILE"
            } else {
                "$MODEL_DIR/keywords.txt"
            }

            val config = KeywordSpotterConfig(
                featConfig = FeatureConfig(sampleRate = 16000, featureDim = 80),
                modelConfig = modelConfig,
                maxActivePaths = 4,
                keywordsFile = baseKeywordsPath,
                keywordsScore = boost,
                keywordsThreshold = hTh,
                numTrailingBlanks = 1,
            )

            val kws = KeywordSpotter(assetManager = context.assets, config = config)
            val (dynamicKeywords, phraseCount) = buildDynamicKeywordsFromTemplate(hTh, nTh, boost)
            val activeStream = createStreamSafely(kws, dynamicKeywords)

            spotter = kws
            stream = activeStream
            usingEmptyBaseFile = hasEmptyBase
            activePhraseCount = phraseCount
            lastHeyNehaThreshold = hTh
            lastNehaThreshold = nTh
            lastBoostScore = boost
            framesSinceHeartbeat = 0
            peakSinceHeartbeat = 0f
            val msg = String.format(
                Locale.US,
                "Dual KWS ready (Hey Neha th=%.2f, Neha th=%.2f, boost=%.2f, phrases=%d, emptyBase=%s)",
                hTh, nTh, boost, phraseCount, hasEmptyBase,
            )
            Log.i("Neha/WakeWord", msg)
            NehaAssistantState.log("WakeWord", msg)
            true
        } catch (e: Throwable) {
            NehaCrashLogger.recordNonFatal(context, "WakeWord", "Failed to load KWS model", e)
            release()
            false
        }
    }

    private fun createStreamSafely(kws: KeywordSpotter, dynamicKeywords: String): OnlineStream {
        if (dynamicKeywords.isNotBlank()) {
            val dynamicStream = runCatching { kws.createStream(dynamicKeywords) }
                .onFailure {
                    Log.w("Neha/WakeWord", "Dynamic createStream failed; falling back to base file: ${it.message}")
                }
                .getOrNull()
            if (dynamicStream != null) {
                return dynamicStream
            }
            Log.w("Neha/WakeWord", "Dynamic createStream returned null; falling back to base file")
        }
        return kws.createStream("")
    }

    private fun assetExists(path: String): Boolean {
        return runCatching {
            context.assets.open(path).use { true }
        }.getOrDefault(false)
    }

    private fun buildDynamicKeywordsFromTemplate(
        heyNehaThreshold: Float,
        nehaThreshold: Float,
        boostScore: Float,
    ): Pair<String, Int> {
        return runCatching {
            val raw = context.assets.open("$MODEL_DIR/keywords_template.txt")
                .bufferedReader()
                .use { it.readText() }
            val formatted = formatKeywordsTemplate(raw, heyNehaThreshold, nehaThreshold, boostScore)
            val count = if (formatted.isBlank()) 0 else formatted.count { it == '/' } + 1
            formatted to count
        }.getOrDefault("" to 0)
    }

    @Synchronized
    fun processPcm(buffer: ShortArray, count: Int): WakeDetection? {
        val kws = spotter ?: return null
        val s = stream ?: return null
        if (count <= 0) return null

        return try {
            val samples = FloatArray(count) { buffer[it] / 32768.0f }
            val framePeak = NehaAudioEngine.computeRmsLevel(buffer, count)
            if (framePeak > peakSinceHeartbeat) {
                peakSinceHeartbeat = framePeak
            }
            framesSinceHeartbeat += 1
            if (framesSinceHeartbeat >= HEARTBEAT_FRAMES) {
                Log.i(
                    "Neha/WakeWord",
                    String.format(
                        Locale.US,
                        "KWS heartbeat: frames=%d, peak=%.2f, heyTh=%.2f, nehaTh=%.2f, boost=%.2f, phrases=%d, emptyBase=%s",
                        framesSinceHeartbeat, peakSinceHeartbeat,
                        lastHeyNehaThreshold, lastNehaThreshold, lastBoostScore,
                        activePhraseCount, usingEmptyBaseFile,
                    )
                )
                framesSinceHeartbeat = 0
                peakSinceHeartbeat = 0f
            }

            s.acceptWaveform(samples, 16000)

            while (kws.isReady(s)) {
                kws.decode(s)
                val result = kws.getResult(s)
                if (result.keyword.isNotBlank()) {
                    kws.reset(s)
                    val now = System.currentTimeMillis()
                    if (now - lastTriggerMs >= COOLDOWN_MS) {
                        lastTriggerMs = now
                        val tag = result.keyword.trim()
                        val display = if (tag.equals("HEY_ALEXA", ignoreCase = true) || tag.equals("HEY_NEHA", ignoreCase = true)) "Hey Alexa" else "Alexa"
                        Log.i(
                            "Alexa/WakeWord",
                            "DETECTED wake phrase: $display (tag=$tag, tokens=${result.tokens.joinToString(" ")})"
                        )
                        return WakeDetection(rawTag = tag, displayPhrase = display)
                    }
                }
            }
            null
        } catch (t: Throwable) {
            NehaCrashLogger.recordNonFatal(context, "WakeWord", "decode failed", t)
            runCatching { kws.reset(s) }
            null
        }
    }

    @Synchronized
    fun resetStream() {
        val kws = spotter ?: return
        val s = stream ?: return
        runCatching { kws.reset(s) }
    }

    @Synchronized
    fun release() {
        runCatching { stream?.release() }
        stream = null
        runCatching { spotter?.release() }
        spotter = null
    }

    companion object {
        private const val MODEL_DIR = "kws"
        private const val EMPTY_KEYWORDS_FILE = "keywords_empty.txt"
        private const val COOLDOWN_MS = 1600L
        private const val HEARTBEAT_FRAMES = 100 // ~10s at 100ms chunks

        /**
         * Pure helper (unit-testable) that injects independent sensitivity thresholds
         * for @HEY_NEHA and @NEHA into Sherpa-ONNX's slash-separated createStream syntax.
         */
        fun formatKeywordsTemplate(
            templateText: String,
            heyNehaThreshold: Float,
            nehaThreshold: Float,
            boostScore: Float,
        ): String {
            return templateText.lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") && it.contains("|@") }
                .joinToString("/") { line ->
                    val parts = line.split("|", limit = 2)
                    val tokens = parts[0].trim()
                    val tag = parts[1].trim()
                    val isHey = tag.equals("@HEY_ALEXA", ignoreCase = true) || tag.equals("@HEY_NEHA", ignoreCase = true)
                    val threshold = if (isHey) heyNehaThreshold else nehaThreshold
                    val boost = if (isHey) boostScore else (boostScore - 0.25f).coerceAtLeast(1.0f)
                    String.format(Locale.US, "%s :%.2f #%.2f %s", tokens, boost, threshold, tag)
                }
        }
    }
}
