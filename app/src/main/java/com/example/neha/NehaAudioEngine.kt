package com.example.neha

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import java.util.ArrayDeque
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Single-owner audio capture and playback pipeline for NEHA.
 * Ensures there are never two competing AudioRecord instances.
 */
class NehaAudioEngine(context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val micLock = Any()

    @Volatile
    private var audioRecord: AudioRecord? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null

    @Volatile
    private var audioTrack: AudioTrack? = null
    private val playbackLock = Any()

    @Volatile
    private var modelTurnInProgress: Boolean = false

    @Volatile
    private var playbackDrainUntilMs: Long = 0L

    private var savedMode: Int = AudioManager.MODE_NORMAL
    private var savedSpeakerphone: Boolean = false
    private var communicationModeActive = false
    private var focusRequest: AudioFocusRequest? = null

    // Small pre-roll ring buffer (~1.5s @ 16kHz PCM16 LE mono) so commands spoken
    // immediately after "Neha" / "Hey Neha" are preserved while Gemini Live connects.
    private val preRollLock = Any()
    private val preRollChunks = ArrayDeque<ByteArray>()
    private var preRollBytes = 0

    val isModelAudioPlaying: Boolean
        get() = AiCallReceptionistHelper.isPlaybackDraining(
            modelTurnInProgress = modelTurnInProgress,
            nowMs = System.currentTimeMillis(),
            drainUntilMs = playbackDrainUntilMs,
        )

    fun pushPreRoll(pcmBytes: ByteArray) {
        synchronized(preRollLock) {
            preRollChunks.addLast(pcmBytes.copyOf())
            preRollBytes += pcmBytes.size
            while (preRollBytes > MAX_PREROLL_BYTES && preRollChunks.isNotEmpty()) {
                val removed = preRollChunks.removeFirst()
                preRollBytes -= removed.size
            }
        }
    }

    fun drainPreRoll(): List<ByteArray> {
        synchronized(preRollLock) {
            if (preRollChunks.isEmpty()) return emptyList()
            val list = preRollChunks.toList()
            preRollChunks.clear()
            preRollBytes = 0
            return list
        }
    }

    fun clearPreRoll() {
        synchronized(preRollLock) {
            preRollChunks.clear()
            preRollBytes = 0
        }
    }

    @SuppressLint("MissingPermission")
    fun startMicrophone(forLiveOrCallConversation: Boolean, isCellularCallActive: Boolean = false): AudioRecord? {
        synchronized(micLock) {
            stopMicrophoneLocked()

            val candidateSources = when {
                isCellularCallActive -> {
                    // During MODE_IN_CALL, do NOT request audio focus or use VOICE_COMMUNICATION (src=7)
                    // + software AEC/NS, which caused dead IAudioRecord and -88dB BACK_MIC silence on Vivo.
                    listOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)
                }
                forLiveOrCallConversation -> {
                    configureCommunicationAudio(true)
                    requestAudioFocus()
                    listOf(MediaRecorder.AudioSource.VOICE_COMMUNICATION, MediaRecorder.AudioSource.MIC)
                }
                else -> {
                    configureCommunicationAudio(false)
                    listOf(MediaRecorder.AudioSource.MIC, MediaRecorder.AudioSource.VOICE_RECOGNITION)
                }
            }
            val source = candidateSources.first()

            val minBuf = AudioRecord.getMinBufferSize(
                INPUT_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(INPUT_SAMPLE_RATE / 5 * 2)

            var initialized: AudioRecord? = null
            var chosenSource = source
            for (src in candidateSources.distinct()) {
                val attempt = runCatching {
                    AudioRecord(
                        src,
                        INPUT_SAMPLE_RATE,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        minBuf * 2,
                    )
                }.getOrNull()
                if (attempt != null && attempt.state == AudioRecord.STATE_INITIALIZED) {
                    initialized = attempt
                    chosenSource = src
                    break
                } else {
                    runCatching { attempt?.release() }
                }
            }

            val recorder = initialized ?: run {
                NehaAssistantState.log("Audio", "AudioRecord failed to initialize (sources=$candidateSources)")
                NehaAssistantState.setServiceFlags(micActive = false)
                return null
            }

            if (forLiveOrCallConversation && !isCellularCallActive) {
                val sessionId = recorder.audioSessionId
                if (AcousticEchoCanceler.isAvailable()) {
                    echoCanceler = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
                }
                if (NoiseSuppressor.isAvailable()) {
                    noiseSuppressor = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
                }
            }

            return try {
                recorder.startRecording()
                audioRecord = recorder
                val recOk = recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING
                NehaAssistantState.log(
                    "Audio",
                    "AudioRecord started (src=$chosenSource, session=${recorder.audioSessionId}, live=$forLiveOrCallConversation, call=$isCellularCallActive, recording=$recOk)",
                )
                NehaAssistantState.setServiceFlags(micActive = recOk)
                recorder
            } catch (e: Exception) {
                runCatching { echoCanceler?.release() }
                echoCanceler = null
                runCatching { noiseSuppressor?.release() }
                noiseSuppressor = null
                recorder.release()
                NehaAssistantState.log("Audio", "startRecording failed: ${e.message}")
                NehaAssistantState.setServiceFlags(micActive = false)
                null
            }
        }
    }

    fun stopMicrophone() {
        synchronized(micLock) {
            stopMicrophoneLocked()
        }
    }

    private fun stopMicrophoneLocked() {
        runCatching { echoCanceler?.release() }
        echoCanceler = null
        runCatching { noiseSuppressor?.release() }
        noiseSuppressor = null

        val recorder = audioRecord
        audioRecord = null
        if (recorder != null) {
            val session = runCatching { recorder.audioSessionId }.getOrDefault(-1)
            runCatching {
                if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    recorder.stop()
                }
            }
            runCatching { recorder.release() }
            NehaAssistantState.log("Audio", "AudioRecord released (session=$session)")
        }
        NehaAssistantState.setServiceFlags(micActive = false)
    }

    @Volatile
    private var activeCallModePlayback = false

    @Volatile
    private var activeCallVoiceGain = 1.0f

    fun startPlayback(
        isCallMode: Boolean = false,
        callAudioUsage: String = AiCallReceptionistHelper.AUDIO_USAGE_ALARM,
        voiceGain: Float = 1.6f,
    ) {
        synchronized(playbackLock) {
            stopPlaybackLocked()
            val minBuf = AudioTrack.getMinBufferSize(
                OUTPUT_SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(OUTPUT_SAMPLE_RATE / 5 * 2)

            val usage = if (isCallMode) {
                when (callAudioUsage.lowercase()) {
                    AiCallReceptionistHelper.AUDIO_USAGE_ALARM -> AudioAttributes.USAGE_ALARM
                    AiCallReceptionistHelper.AUDIO_USAGE_ASSISTANT -> AudioAttributes.USAGE_ASSISTANT
                    AiCallReceptionistHelper.AUDIO_USAGE_VOICE -> AudioAttributes.USAGE_VOICE_COMMUNICATION
                    else -> AudioAttributes.USAGE_MEDIA
                }
            } else {
                AudioAttributes.USAGE_VOICE_COMMUNICATION
            }
            val bufMultiplier = if (isCallMode) 5 else 3

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(usage)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(OUTPUT_SAMPLE_RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(minBuf * bufMultiplier)
                .build()

            track.play()
            audioTrack = track
            activeCallModePlayback = isCallMode
            activeCallVoiceGain = if (isCallMode) AiCallReceptionistHelper.clampVoiceGain(voiceGain) else 1.0f
            NehaAssistantState.log(
                "Audio",
                "AudioTrack started (call=$isCallMode, usage=$callAudioUsage/$usage, gain=$activeCallVoiceGain, mode=${audioManager.mode}, buf=${minBuf * bufMultiplier}, spk=${audioManager.isSpeakerphoneOn})",
            )
        }
    }

    fun writePlayback(pcm24k: ByteArray) {
        synchronized(playbackLock) {
            val track = audioTrack ?: return
            if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                track.play()
            }
            val payload = if (activeCallModePlayback && activeCallVoiceGain > 1.01f) {
                AiCallReceptionistHelper.applySoftGainPcm16(pcm24k, activeCallVoiceGain)
            } else {
                pcm24k
            }
            modelTurnInProgress = true
            playbackDrainUntilMs = AiCallReceptionistHelper.computePlaybackDrainUntilMs(
                nowMs = System.currentTimeMillis(),
                previousDrainUntilMs = playbackDrainUntilMs,
                pcmByteCount = payload.size,
                sampleRate = OUTPUT_SAMPLE_RATE,
            )
            track.write(payload, 0, payload.size)
        }
    }

    fun clearPlayback() {
        synchronized(playbackLock) {
            val track = audioTrack ?: return
            modelTurnInProgress = false
            playbackDrainUntilMs = 0L
            runCatching {
                track.pause()
                track.flush()
                track.play()
            }
        }
    }

    fun markModelTurnComplete() {
        modelTurnInProgress = false
    }

    fun markPlaybackIdle() {
        modelTurnInProgress = false
        playbackDrainUntilMs = 0L
    }

    fun stopPlayback(restoreAudioMode: Boolean = true) {
        synchronized(playbackLock) {
            stopPlaybackLocked()
        }
        abandonAudioFocus()
        if (restoreAudioMode) {
            configureCommunicationAudio(false)
        }
    }

    private fun stopPlaybackLocked() {
        modelTurnInProgress = false
        playbackDrainUntilMs = 0L
        val track = audioTrack
        audioTrack = null
        if (track != null) {
            runCatching {
                track.pause()
                track.flush()
                track.stop()
            }
            runCatching { track.release() }
        }
    }

    fun releaseAll(restoreAudioMode: Boolean = true) {
        stopMicrophone()
        stopPlayback(restoreAudioMode)
        clearPreRoll()
    }

    fun playWakeChime() {
        try {
            val sampleRate = 24000
            val durationMs = 190
            val numSamples = sampleRate * durationMs / 1000
            val pcm = ShortArray(numSamples)
            for (i in 0 until numSamples) {
                val t = i.toDouble() / sampleRate
                val freq = if (i < numSamples / 2) 587.33 else 880.0
                val env = when {
                    i < 350 -> i / 350.0
                    i > numSamples - 1000 -> (numSamples - i) / 1000.0
                    else -> 1.0
                }
                val s = sin(2.0 * PI * freq * t) * env * 0.20
                pcm[i] = (s * Short.MAX_VALUE).toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size * 2)
                .build()

            track.write(pcm, 0, pcm.size)
            track.play()
            Thread {
                runCatching {
                    Thread.sleep(durationMs + 120L)
                    track.release()
                }
            }.start()
        } catch (_: Exception) {
        }
    }

    @Suppress("DEPRECATION")
    private fun requestAudioFocus() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .build()
                focusRequest = req
                audioManager.requestAudioFocus(req)
            } else {
                audioManager.requestAudioFocus(
                    null,
                    AudioManager.STREAM_VOICE_CALL,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun abandonAudioFocus() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
                focusRequest = null
            } else {
                audioManager.abandonAudioFocus(null)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun configureCommunicationAudio(enable: Boolean) {
        runCatching {
            if (enable && !communicationModeActive) {
                savedMode = audioManager.mode
                savedSpeakerphone = audioManager.isSpeakerphoneOn
                audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                communicationModeActive = true
                if (!hasExternalAudioOutput()) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val speaker = audioManager.availableCommunicationDevices
                            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                        if (speaker != null) audioManager.setCommunicationDevice(speaker)
                    } else {
                        audioManager.isSpeakerphoneOn = true
                    }
                }
            } else if (!enable && communicationModeActive) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    audioManager.clearCommunicationDevice()
                } else {
                    audioManager.isSpeakerphoneOn = savedSpeakerphone
                }
                audioManager.mode = savedMode
                communicationModeActive = false
            }
        }.onFailure {
            NehaAssistantState.log("Audio", "Audio route update failed: ${it.message}")
        }
    }

    private fun hasExternalAudioOutput(): Boolean {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return outputs.any {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    it.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
        }
    }

    companion object {
        const val INPUT_SAMPLE_RATE = 16000
        const val OUTPUT_SAMPLE_RATE = 24000
        private const val MAX_PREROLL_BYTES = INPUT_SAMPLE_RATE * 2 * 3 / 2 // 1.5s

        fun computeRmsLevel(pcm: ShortArray, count: Int): Float {
            if (count <= 0) return 0f
            var sum = 0.0
            for (i in 0 until count) {
                val n = pcm[i] / 32768.0
                sum += n * n
            }
            return (sqrt(sum / count).toFloat() * 5.2f).coerceIn(0f, 1f)
        }

        fun computeRmsLevelBytes(pcmBytes: ByteArray): Float {
            val sampleCount = pcmBytes.size / 2
            if (sampleCount <= 0) return 0f
            var sum = 0.0
            for (i in 0 until sampleCount) {
                val lo = pcmBytes[i * 2].toInt() and 0xFF
                val hi = pcmBytes[i * 2 + 1].toInt()
                val sample = (hi shl 8) or lo
                val n = sample / 32768.0
                sum += n * n
            }
            return (sqrt(sum / sampleCount).toFloat() * 4.5f).coerceIn(0f, 1f)
        }

        fun shortsToLittleEndianBytes(buffer: ShortArray, count: Int): ByteArray {
            val out = ByteArray(count * 2)
            for (i in 0 until count) {
                val s = buffer[i].toInt()
                out[i * 2] = (s and 0xFF).toByte()
                out[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
            }
            return out
        }
    }
}
