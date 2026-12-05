package dev.pocketworker.agent.ui

import android.app.Activity
import android.app.KeyguardManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import dev.pocketworker.agent.R
import dev.pocketworker.agent.core.accessibility.AgentAccessibilityService
import dev.pocketworker.agent.tr

class WakeScreenActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val token get() = intent.getStringExtra("wakeToken")
    private val display get() = AgentAccessibilityService.current?.workerDisplay
    private var checked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (display?.awaiting(token) != true || display?.protectedLock() != false) {
            finish()
            return
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        setContentView(TextView(this).apply { text = tr(R.string.display_waking); gravity = Gravity.CENTER })
        handler.postDelayed({ finish() }, 2200L)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || checked || isFinishing) return
        checked = true
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (display?.awaiting(token) == true && keyguard.isKeyguardLocked &&
            !keyguard.isDeviceSecure && !keyguard.isKeyguardSecure) {
            keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() = finish()
                override fun onDismissCancelled() = finish()
                override fun onDismissError() = finish()
            })
        } else finish()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        display?.activityClosed(token)
        super.onDestroy()
    }
}
