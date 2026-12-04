package dev.pocketworker.agent.core.network

import dev.pocketworker.agent.R
import dev.pocketworker.agent.tr
import android.app.*
import android.content.Intent
import android.os.IBinder
import dev.pocketworker.agent.core.SecureStore
import dev.pocketworker.agent.ui.MainActivity
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

class ControllerWatchService : Service() {
    companion object {
        val latest = MutableStateFlow("")
        val active = MutableStateFlow(false)
        val connected = MutableStateFlow(false)
        val notice = MutableStateFlow("")
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val manager by lazy { getSystemService(NotificationManager::class.java) }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") { stopSelf(); return START_NOT_STICKY }
        manager.createNotificationChannel(NotificationChannel("watch",tr(R.string.watch_channel),NotificationManager.IMPORTANCE_LOW))
        manager.createNotificationChannel(NotificationChannel("actions",tr(R.string.review_channel),NotificationManager.IMPORTANCE_DEFAULT))
        val options = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(this,5,Intent(this,MainActivity::class.java).putExtra("controller",true),options)
        val stop = PendingIntent.getService(this,6,Intent(this,ControllerWatchService::class.java).setAction("STOP"),options)
        startForeground(81,Notification.Builder(this,"watch").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(tr(R.string.watch_title)).setContentIntent(open).setOngoing(true)
            .addAction(Notification.Action.Builder(null,tr(R.string.stop),stop).build()).build())
        if (job?.isActive == true) return START_NOT_STICKY
        active.value = true
        val store = SecureStore(this)
        job = scope.launch {
            try {
                RelayClient(RelayApi(store),"controller").run({ notice.value = it; connected.value = it == tr(R.string.relay_connected) }) { _, frames ->
                    for (text in frames) {
                        val value = JSONObject(text).optJSONObject("job") ?: continue
                        val id = value.getString("commandId")
                        val state = value.getString("state")
                        store.put("relay.job",id)
                        latest.value = value.toString()
                        if (state in setOf("PENDING_APPROVAL","PENDING_INPUT","REAUTH_REQUIRED","DEVICE_LOCKED","DONE","OUTCOME_UNKNOWN","FAILED","EXPIRED")) {
                            val selected = PendingIntent.getActivity(this@ControllerWatchService,id.hashCode(),
                                Intent(this@ControllerWatchService,MainActivity::class.java).putExtra("controller",true).putExtra("job",id),options)
                            val n = Notification.Builder(this@ControllerWatchService,"actions").setSmallIcon(android.R.drawable.ic_dialog_info)
                                .setContentTitle(tr(R.string.app_name)).setContentText(tr(R.string.check_status))
                                .setContentIntent(selected).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE).build()
                            manager.notify(id.hashCode(),n)
                        }
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { notice.value = e.message ?: tr(R.string.connection_end) }
            finally { stopSelf() }
        }
        return START_NOT_STICKY
    }
    override fun onDestroy() { scope.cancel(); active.value = false; connected.value = false; stopForeground(STOP_FOREGROUND_REMOVE); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null
}
