package com.example.neha

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.util.Log

/**
 * Isolated `:kws` process hosting Sherpa-ONNX native wake-word inference.
 * Running native ONNX decoding out-of-process guarantees that any native crash/SIGABRT
 * inside `libsherpa-onnx-jni.so` or `libonnxruntime.so` cannot kill `NovaAccessibilityService`,
 * `NehaVoiceService`, or `MainActivity`.
 */
class WakeWordProcessService : Service() {

    private lateinit var workerThread: HandlerThread
    private lateinit var workerHandler: Handler
    private lateinit var incomingHandler: Handler
    private lateinit var incomingMessenger: Messenger
    private var engine: WakeWordEngine? = null

    override fun onCreate() {
        super.onCreate()
        Log.i("Neha/KwsService", "onCreate pid=${android.os.Process.myPid()}")
        workerThread = HandlerThread("NehaKwsWorker").apply { start() }
        workerHandler = object : Handler(workerThread.looper) {
            override fun handleMessage(msg: Message) {
                when (msg.what) {
                    MSG_INIT -> handleInit(msg)
                    MSG_FEED_PCM -> handleFeedPcm(msg)
                    MSG_RESET -> handleReset()
                    MSG_RELEASE -> handleRelease(msg)
                    else -> super.handleMessage(msg)
                }
            }
        }
        // Coalesce rapid MSG_INIT requests so slider drags never build up a reload backlog.
        incomingHandler = object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(msg: Message) {
                val copy = Message.obtain().apply { copyFrom(msg) }
                when (copy.what) {
                    MSG_INIT -> {
                        workerHandler.removeMessages(MSG_INIT)
                        workerHandler.sendMessage(copy)
                    }
                    MSG_FEED_PCM -> {
                        workerHandler.sendMessage(copy)
                    }
                    else -> workerHandler.sendMessage(copy)
                }
            }
        }
        incomingMessenger = Messenger(incomingHandler)
    }

    override fun onBind(intent: Intent?): IBinder = incomingMessenger.binder

    private fun handleInit(msg: Message) {
        val replyTo = msg.replyTo ?: return
        val data = msg.data
        val heyNehaTh = data.getFloat(KEY_HEY_NEHA_TH, 0.25f)
        val nehaTh = data.getFloat(KEY_NEHA_TH, 0.34f)
        val boost = data.getFloat(KEY_BOOST, 1.80f)
        val requestId = data.getInt(KEY_REQUEST_ID, 0)

        try {
            val kws = engine ?: WakeWordEngine(applicationContext).also { engine = it }
            val ok = kws.ensureInitialized(
                heyNehaThreshold = heyNehaTh,
                nehaThreshold = nehaTh,
                boostScore = boost,
            )
            val bundle = Bundle().apply {
                putInt(KEY_REQUEST_ID, requestId)
                putBoolean(KEY_OK, ok)
                if (!ok) {
                    putString(KEY_ERROR, "Failed to initialize offline wake-word engine.")
                }
            }
            sendReply(replyTo, MSG_INIT_RESULT, bundle)
        } catch (t: Throwable) {
            NehaCrashLogger.recordNonFatal(applicationContext, "KwsProcess", "Init failed", t)
            sendReply(
                replyTo,
                MSG_INIT_RESULT,
                Bundle().apply {
                    putInt(KEY_REQUEST_ID, requestId)
                    putBoolean(KEY_OK, false)
                    putString(KEY_ERROR, t.message ?: t.javaClass.simpleName)
                },
            )
        }
    }

    private fun handleFeedPcm(msg: Message) {
        val replyTo = msg.replyTo ?: return
        val data = msg.data
        val requestId = data.getInt(KEY_REQUEST_ID, 0)
        val pcm = data.getShortArray(KEY_PCM)
        val count = data.getInt(KEY_COUNT, pcm?.size ?: 0)

        try {
            val hit = if (pcm != null && count > 0) {
                engine?.processPcm(pcm, minOf(count, pcm.size))
            } else {
                null
            }
        val bundle = Bundle().apply {
            putInt(KEY_REQUEST_ID, requestId)
            if (hit != null) {
                putString(KEY_RAW_TAG, hit.rawTag)
                putString(KEY_DISPLAY_PHRASE, hit.displayPhrase)
                Log.i("Neha/KwsService", "Sending wake hit req=$requestId tag=${hit.rawTag}")
            }
        }
        sendReply(replyTo, MSG_FRAME_RESULT, bundle)
        } catch (t: Throwable) {
            NehaCrashLogger.recordNonFatal(applicationContext, "KwsProcess", "processPcm failed", t)
            sendReply(
                replyTo,
                MSG_ERROR,
                Bundle().apply {
                    putInt(KEY_REQUEST_ID, requestId)
                    putString(KEY_ERROR, t.message ?: t.javaClass.simpleName)
                },
            )
        }
    }

    private fun handleReset() {
        runCatching { engine?.resetStream() }
    }

    private fun handleRelease(msg: Message) {
        runCatching { engine?.release() }
        engine = null
        msg.replyTo?.let { replyTo ->
            sendReply(replyTo, MSG_RELEASED, Bundle())
        }
    }

    private fun sendReply(replyTo: Messenger, what: Int, data: Bundle) {
        runCatching {
            val reply = Message.obtain(null, what).apply { this.data = data }
            replyTo.send(reply)
        }.onFailure {
            Log.w("Neha/KwsService", "sendReply failed (what=$what): ${it.message}")
        }
    }

    override fun onDestroy() {
        Log.i("Neha/KwsService", "onDestroy pid=${android.os.Process.myPid()}")
        if (::incomingHandler.isInitialized) {
            incomingHandler.removeCallbacksAndMessages(null)
        }
        if (::workerHandler.isInitialized) {
            workerHandler.removeCallbacksAndMessages(null)
        }
        runCatching { engine?.release() }
        engine = null
        if (::workerThread.isInitialized) {
            runCatching { workerThread.quitSafely() }
        }
        super.onDestroy()
    }

    companion object {
        const val MSG_INIT = 1
        const val MSG_FEED_PCM = 2
        const val MSG_RESET = 3
        const val MSG_RELEASE = 4

        const val MSG_INIT_RESULT = 101
        const val MSG_FRAME_RESULT = 102
        const val MSG_ERROR = 103
        const val MSG_RELEASED = 104

        const val KEY_REQUEST_ID = "req_id"
        const val KEY_HEY_NEHA_TH = "hey_neha_th"
        const val KEY_NEHA_TH = "neha_th"
        const val KEY_BOOST = "boost"
        const val KEY_PCM = "pcm"
        const val KEY_COUNT = "count"
        const val KEY_OK = "ok"
        const val KEY_ERROR = "error"
        const val KEY_RAW_TAG = "raw_tag"
        const val KEY_DISPLAY_PHRASE = "display_phrase"
    }
}
