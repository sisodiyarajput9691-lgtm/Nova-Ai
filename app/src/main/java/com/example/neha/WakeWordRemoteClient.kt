package com.example.neha

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Rolling-window circuit breaker to prevent infinite restart loops if the isolated
 * `:kws` native process repeatedly crashes.
 */
class KwsCrashCircuitBreaker(
    private val maxDisconnects: Int = 2,
    private val windowMs: Long = 60_000L,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val timestamps = ArrayDeque<Long>()

    @Synchronized
    fun recordUnexpectedDisconnect(): Boolean {
        val now = clockMs()
        while (timestamps.isNotEmpty() && now - timestamps.first() > windowMs) {
            timestamps.removeFirst()
        }
        timestamps.addLast(now)
        return timestamps.size >= maxDisconnects
    }

    @Synchronized
    fun reset() {
        timestamps.clear()
    }

    @Synchronized
    fun recentCount(): Int {
        val now = clockMs()
        while (timestamps.isNotEmpty() && now - timestamps.first() > windowMs) {
            timestamps.removeFirst()
        }
        return timestamps.size
    }
}

/**
 * Safe main-process client for [WakeWordProcessService].
 * If the isolated `:kws` process dies, `NovaAccessibilityService` and `NehaVoiceService`
 * stay alive and this client reports a recoverable failure.
 */
class WakeWordRemoteClient(
    context: Context,
    private val onProcessFailure: (reason: String, circuitTripped: Boolean) -> Unit,
) {
    private val appContext = context.applicationContext
    private val lock = Any()
    private val requestIds = AtomicInteger(1)
    private val inFlight = AtomicBoolean(false)
    private val inFlightRequestId = AtomicInteger(-1)
    private val circuitBreaker = KwsCrashCircuitBreaker()

    @Volatile
    private var serviceMessenger: Messenger? = null

    @Volatile
    private var bound = false

    @Volatile
    private var intentionalUnbind = false

    @Volatile
    private var pendingConnect: CompletableDeferred<Boolean>? = null

    @Volatile
    private var pendingInit: CompletableDeferred<Boolean>? = null

    private val pendingDetection = AtomicReference<WakeDetection?>(null)

    private val replyHandler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            when (msg.what) {
                WakeWordProcessService.MSG_INIT_RESULT -> {
                    val ok = msg.data.getBoolean(WakeWordProcessService.KEY_OK, false)
                    val err = msg.data.getString(WakeWordProcessService.KEY_ERROR)
                    if (!ok && !err.isNullOrBlank()) {
                        NehaAssistantState.log("WakeWord", "Isolated KWS init error: $err")
                    }
                    pendingInit?.complete(ok)
                }

                WakeWordProcessService.MSG_FRAME_RESULT -> {
                    val reqId = msg.data.getInt(WakeWordProcessService.KEY_REQUEST_ID, -1)
                    if (reqId == inFlightRequestId.get() || reqId < 0) {
                        inFlight.set(false)
                    }
                    val tag = msg.data.getString(WakeWordProcessService.KEY_RAW_TAG).orEmpty()
                    val phrase = msg.data.getString(WakeWordProcessService.KEY_DISPLAY_PHRASE).orEmpty()
                    if (tag.isNotBlank()) {
                        val hit = WakeDetection(
                            rawTag = tag,
                            displayPhrase = phrase.ifBlank {
                                if (tag.equals("HEY_NEHA", ignoreCase = true)) "Hey Neha" else "Neha"
                            },
                        )
                        pendingDetection.set(hit)
                        NehaAssistantState.log("WakeWord", "IPC received wake hit: ${hit.displayPhrase} (req=$reqId)")
                    }
                }

                WakeWordProcessService.MSG_ERROR -> {
                    val reqId = msg.data.getInt(WakeWordProcessService.KEY_REQUEST_ID, -1)
                    if (reqId == inFlightRequestId.get() || reqId < 0) {
                        inFlight.set(false)
                    }
                    val err = msg.data.getString(WakeWordProcessService.KEY_ERROR).orEmpty()
                    NehaAssistantState.log("WakeWord", "Isolated KWS decode error: $err")
                }

                WakeWordProcessService.MSG_RELEASED -> {
                    inFlight.set(false)
                }

                else -> super.handleMessage(msg)
            }
        }
    }

    private val replyMessenger = Messenger(replyHandler)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            serviceMessenger = if (service != null) Messenger(service) else null
            pendingConnect?.complete(serviceMessenger != null)
            NehaAssistantState.log("WakeWord", "Connected to isolated :kws process")
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            handleUnexpectedDisconnect("Isolated :kws wake-word process disconnected/crashed")
        }

        override fun onBindingDied(name: ComponentName?) {
            handleUnexpectedDisconnect("Isolated :kws binding died")
        }

        override fun onNullBinding(name: ComponentName?) {
            serviceMessenger = null
            pendingConnect?.complete(false)
            handleUnexpectedDisconnect("Isolated :kws returned null binding")
        }
    }

    private fun handleUnexpectedDisconnect(reason: String) {
        serviceMessenger = null
        inFlight.set(false)
        pendingConnect?.complete(false)
        pendingInit?.complete(false)
        if (intentionalUnbind) return

        val tripped = circuitBreaker.recordUnexpectedDisconnect()
        NehaCrashLogger.recordHistoricalExitReasons(appContext)
        NehaCrashLogger.recordNonFatal(
            appContext,
            "WakeWord",
            "$reason (recent=${circuitBreaker.recentCount()}, circuitTripped=$tripped)",
        )
        if (tripped) {
            unbindSilently()
        }
        onProcessFailure(reason, tripped)
    }

    suspend fun ensureInitialized(
        heyNehaThreshold: Float,
        nehaThreshold: Float,
        boostScore: Float,
        allowResetCircuit: Boolean = false,
    ): Boolean {
        if (allowResetCircuit) {
            circuitBreaker.reset()
        }
        if (!ensureBound()) return false

        val messenger = serviceMessenger ?: return false
        val initDeferred = CompletableDeferred<Boolean>()
        pendingInit = initDeferred
        // Do not drop an already-arrived wake detection during an in-place threshold reload.
        if (!allowResetCircuit) {
            pendingDetection.set(null)
        }
        inFlight.set(false)

        val msg = Message.obtain(null, WakeWordProcessService.MSG_INIT).apply {
            replyTo = replyMessenger
            data = Bundle().apply {
                putInt(WakeWordProcessService.KEY_REQUEST_ID, requestIds.getAndIncrement())
                putFloat(WakeWordProcessService.KEY_HEY_NEHA_TH, heyNehaThreshold)
                putFloat(WakeWordProcessService.KEY_NEHA_TH, nehaThreshold)
                putFloat(WakeWordProcessService.KEY_BOOST, boostScore)
            }
        }

        val sent = runCatching { messenger.send(msg) }.isSuccess
        if (!sent) {
            pendingInit = null
            return false
        }

        val ok = withTimeoutOrNull(12_000L) { initDeferred.await() } ?: false
        pendingInit = null
        return ok
    }

    fun feedPcmAndPollDetection(buffer: ShortArray, count: Int): WakeDetection? {
        val hit = pendingDetection.getAndSet(null)
        if (hit != null) {
            NehaAssistantState.log("WakeWord", "Consumed wake hit for Live start: ${hit.displayPhrase}")
            return hit
        }
        if (count <= 0) return null
        val messenger = serviceMessenger ?: return null
        if (!inFlight.compareAndSet(false, true)) {
            return null
        }

        val reqId = requestIds.getAndIncrement()
        inFlightRequestId.set(reqId)
        val copy = buffer.copyOf(minOf(count, buffer.size))
        val msg = Message.obtain(null, WakeWordProcessService.MSG_FEED_PCM).apply {
            replyTo = replyMessenger
            data = Bundle().apply {
                putInt(WakeWordProcessService.KEY_REQUEST_ID, reqId)
                putShortArray(WakeWordProcessService.KEY_PCM, copy)
                putInt(WakeWordProcessService.KEY_COUNT, copy.size)
            }
        }
        val sent = runCatching { messenger.send(msg) }.isSuccess
        if (!sent) {
            inFlight.set(false)
        }
        return null
    }

    fun resetStream() {
        pendingDetection.set(null)
        inFlight.set(false)
        val messenger = serviceMessenger ?: return
        runCatching {
            messenger.send(Message.obtain(null, WakeWordProcessService.MSG_RESET))
        }
    }

    fun release() {
        intentionalUnbind = true
        pendingDetection.set(null)
        inFlight.set(false)
        serviceMessenger?.let { messenger ->
            runCatching {
                messenger.send(
                    Message.obtain(null, WakeWordProcessService.MSG_RELEASE).apply {
                        replyTo = replyMessenger
                    }
                )
            }
        }
        unbindSilently()
        pendingConnect?.complete(false)
        pendingInit?.complete(false)
    }

    private suspend fun ensureBound(): Boolean {
        if (serviceMessenger != null && bound) return true

        val deferred = CompletableDeferred<Boolean>()
        synchronized(lock) {
            intentionalUnbind = false
            pendingConnect = deferred
            if (!bound) {
                val intent = Intent(appContext, WakeWordProcessService::class.java)
                bound = runCatching {
                    appContext.bindService(intent, connection, Context.BIND_AUTO_CREATE)
                }.getOrDefault(false)
                if (!bound) {
                    pendingConnect = null
                    return false
                }
            }
        }
        val connected = withTimeoutOrNull(6_000L) { deferred.await() } ?: false
        pendingConnect = null
        return connected
    }

    private fun unbindSilently() {
        synchronized(lock) {
            if (bound) {
                runCatching { appContext.unbindService(connection) }
                bound = false
            }
            serviceMessenger = null
        }
    }
}
