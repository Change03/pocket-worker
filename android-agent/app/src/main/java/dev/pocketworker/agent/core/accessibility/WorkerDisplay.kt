package dev.pocketworker.agent.core.accessibility

import android.app.KeyguardManager
import android.content.Intent
import android.os.PowerManager
import dev.pocketworker.agent.R
import dev.pocketworker.agent.core.SecureStore
import dev.pocketworker.agent.ui.WakeScreenActivity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

internal class WorkerDisplay(private val service: AgentAccessibilityService) {
    private val power = service.getSystemService(PowerManager::class.java)
    private val keyguard = service.getSystemService(KeyguardManager::class.java)
    private var job: String? = null
    private var deadline = 0L
    private var screenLock: PowerManager.WakeLock? = null
    private var waking: CompletableDeferred<Unit>? = null
    private var wakeToken: String? = null
    private var enabled = false
    private var attemptedThisSleep = false
    private val wakeMutex = Mutex()

    @Synchronized fun prepare(id: String, end: Long) {
        clear()
        job = id
        deadline = end
        enabled = SecureStore(service).get("display.ready", "on") == "on"
    }

    @Synchronized fun setEnabled(value: Boolean) {
        enabled = value
        attemptedThisSleep = false
        if (!value) {
            endWake()
            releaseLight()
        }
    }

    suspend fun ensureReady() {
        try { requireReady(); return } catch (locked: Locked) {
            if (protectedLock()) throw locked
        }
        wakeMutex.withLock {
            withContext(Dispatchers.Main.immediate) { wakeForActiveJob() }
        }
        requireReady()
    }

    private suspend fun wakeForActiveJob() {
        val token = UUID.randomUUID().toString()
        val result = CompletableDeferred<Unit>()
        synchronized(this) {
            if (isReady() || protectedLock() || job == null || !enabled || attemptedThisSleep ||
                System.currentTimeMillis() >= deadline) return
            attemptedThisSleep = true
            wakeToken = token
            waking = result
        }
        try {
            service.startActivity(Intent(service, WakeScreenActivity::class.java)
                .putExtra("wakeToken", token).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_NO_USER_ACTION))
            withTimeoutOrNull(3500L) {
                result.await()
                while (!isReady() && !protectedLock() && awaiting(token)) delay(75)
            }
            if (isReady() && awaiting(token)) {
                service.settle()
                val activeJob=synchronized(this) { job }
                if (activeJob!=null) service.restoreAfterWake(activeJob) { isReady() && awaiting(token) }
            }
        } catch (_: SecurityException) {
            return
        } finally {
            synchronized(this) { if (wakeToken == token) endWake() }
        }
    }

    private fun isReady() = power.isInteractive && !keyguard.isDeviceLocked && !keyguard.isKeyguardLocked

    fun protectedLock() = keyguard.isDeviceLocked && keyguard.isDeviceSecure ||
        keyguard.isKeyguardLocked && keyguard.isKeyguardSecure

    @Synchronized fun awaiting(token: String?) = token != null && token == wakeToken && enabled && System.currentTimeMillis() < deadline
    @Synchronized fun activityClosed(token: String?) { if (token == wakeToken) waking?.complete(Unit) }

    private fun endWake() {
        wakeToken = null
        waking?.complete(Unit)
        waking = null
    }

    @Suppress("DEPRECATION")
    @Synchronized fun requireReady() {
        if (!isReady()) {
            releaseLight()
            throw Locked(if (protectedLock()) R.string.locked else R.string.display_asleep)
        }
        attemptedThisSleep = false
        val remaining = (deadline - System.currentTimeMillis()).coerceAtMost(15 * 60_000L)
        if (!enabled || job == null || remaining <= 0 || screenLock?.isHeld == true ||
            !power.isWakeLockLevelSupported(PowerManager.SCREEN_DIM_WAKE_LOCK)) return
        screenLock = power.newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK, "PocketWorker:active-display").apply {
            setReferenceCounted(false)
            acquire(remaining)
        }
    }

    private fun releaseLight() { screenLock?.let { if (it.isHeld) it.release() }; screenLock = null }

    @Synchronized fun clear(id: String? = null) {
        if (id != null && id != job) return
        job = null
        deadline = 0L
        enabled = false
        attemptedThisSleep = false
        endWake()
        releaseLight()
    }
}
