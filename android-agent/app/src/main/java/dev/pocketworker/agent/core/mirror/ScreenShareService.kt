package dev.pocketworker.agent.core.mirror

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import dev.pocketworker.agent.R
import dev.pocketworker.agent.core.SecureStore
import dev.pocketworker.agent.core.network.RelayApi
import dev.pocketworker.agent.tr
import dev.pocketworker.agent.ui.MainActivity
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

class ScreenShareService : Service() {
    companion object {
        val active=MutableStateFlow(false)
        val message=MutableStateFlow(0)
        const val STOP="dev.pocketworker.agent.STOP_SCREEN_SHARE"
    }
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var link: MirrorLink?=null
    private val lockReceiver=object:BroadcastReceiver() {
        override fun onReceive(context:Context,intent:Intent) { if(intent.action==Intent.ACTION_SCREEN_OFF) stopSelf() }
    }
    override fun onCreate() {
        super.onCreate()
        val filter=IntentFilter(Intent.ACTION_SCREEN_OFF)
        if(Build.VERSION.SDK_INT>=33) registerReceiver(lockReceiver,filter,Context.RECEIVER_NOT_EXPORTED) else registerReceiver(lockReceiver,filter)
    }
    override fun onStartCommand(intent:Intent?, flags:Int, startId:Int):Int {
        if(intent==null || intent.action==STOP) {stopSelf();return START_NOT_STICKY}
        if(active.value) return START_NOT_STICKY
        val grant=if(Build.VERSION.SDK_INT>=33) intent.getParcelableExtra("consent",Intent::class.java) else intent.getParcelableExtra<Intent>("consent")
        val device=intent.getStringExtra("device")
        if(grant==null || device.isNullOrEmpty() || getSystemService(KeyguardManager::class.java).isDeviceLocked ||
            !getSystemService(PowerManager::class.java).isInteractive) {stopSelf();return START_NOT_STICKY}
        val manager=getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("screen-share",tr(R.string.mirror_title),NotificationManager.IMPORTANCE_LOW))
        val flagsPi=PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val stop=PendingIntent.getService(this,171,Intent(this,ScreenShareService::class.java).setAction(STOP),flagsPi)
        val open=PendingIntent.getActivity(this,172,Intent(this,MainActivity::class.java),flagsPi)
        val note=Notification.Builder(this,"screen-share").setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle(tr(R.string.mirror_sharing)).setContentText(tr(R.string.mirror_notification))
            .setOngoing(true).setContentIntent(open).addAction(Notification.Action.Builder(null,tr(R.string.mirror_stop_share),stop).build()).build()
        startForeground(82,note,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        active.value=true
        message.value=R.string.mirror_wait_viewer
        val session=MirrorLink(applicationContext,RelayApi(SecureStore(this)),device,consent=grant)
        link=session
        scope.launch {
            try { message.value=session.run {message.value=it} }
            catch(e:CancellationException){throw e}
            catch(_:Exception){message.value=R.string.mirror_network}
            finally {stopSelf()}
        }
        return START_NOT_STICKY
    }
    override fun onConfigurationChanged(newConfig:Configuration) {
        super.onConfigurationChanged(newConfig)
        if(Build.VERSION.SDK_INT<34) resources.displayMetrics.let {link?.resize(it.widthPixels,it.heightPixels)}
    }
    override fun onDestroy() {
        unregisterReceiver(lockReceiver)
        scope.cancel()
        link=null
        if(message.value in setOf(R.string.mirror_wait_viewer,R.string.mirror_live,R.string.mirror_connecting)) message.value=R.string.mirror_ended
        active.value=false
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
    override fun onBind(intent:Intent?):IBinder?=null
}
