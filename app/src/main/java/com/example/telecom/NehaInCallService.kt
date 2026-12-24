package com.example.telecom

import android.content.Intent
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService

/**
 * Native Android Telecom InCallService enabled when the user sets NEHA AI
 * as their Default Phone / Dialer app via RoleManager.ROLE_DIALER.
 */
class NehaInCallService : InCallService() {

    override fun onCreate() {
        super.onCreate()
        CallController.attachService(this)
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        CallController.onCallAdded(this, call)
        val uiIntent = Intent(this, NehaDialerActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        runCatching { startActivity(uiIntent) }
    }

    override fun onCallRemoved(call: Call) {
        CallController.onCallRemoved(this, call)
        super.onCallRemoved(call)
    }

    @Deprecated("Deprecated in Java")
    override fun onCallAudioStateChanged(audioState: CallAudioState) {
        super.onCallAudioStateChanged(audioState)
        CallController.onAudioStateChanged(audioState)
    }

    override fun onDestroy() {
        CallController.detachService(this)
        super.onDestroy()
    }
}
