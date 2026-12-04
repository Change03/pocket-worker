package dev.pocketworker.agent.ui

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import dev.pocketworker.agent.R
import dev.pocketworker.agent.core.mirror.MirrorLink
import dev.pocketworker.agent.core.mirror.MirrorRtc
import dev.pocketworker.agent.core.mirror.ScreenShareService
import dev.pocketworker.agent.core.network.RelayApi
import dev.pocketworker.agent.tr
import kotlinx.coroutines.CancellationException
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

@Composable internal fun ShareScreenPanel(activity:MainActivity,device:String) {
    val active by ScreenShareService.active.collectAsState()
    val message by ScreenShareService.message.collectAsState()
    var requesting by remember {mutableStateOf(false)}
    var denied by remember {mutableStateOf(false)}
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        requesting=false
        val grant=result.data
        if(result.resultCode==Activity.RESULT_OK && grant!=null) {
            denied=false
            activity.startForegroundService(Intent(activity,ScreenShareService::class.java).putExtra("device",device).putExtra("consent",grant))
        } else denied=true
    }
    Panel {
        Section(tr(R.string.mirror_title))
        Text(tr(if(denied) R.string.mirror_denied else if(message!=0) message else R.string.mirror_share_hint))
        OutlinedButton(enabled=!requesting,onClick={
            if(active) activity.stopService(Intent(activity,ScreenShareService::class.java))
            else {
                denied=false;requesting=true
                permission.launch(activity.getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent())
            }
        }) { Text(tr(if(active) R.string.mirror_stop_share else R.string.mirror_start_share)) }
    }
}

@Composable internal fun ViewScreenPanel(activity:MainActivity,api:RelayApi,device:String,visible:Boolean) {
    var watching by remember(device) {mutableStateOf(false)}
    var message by remember(device) {mutableIntStateOf(R.string.mirror_view_hint)}
    LaunchedEffect(visible) { if(!visible) watching=false }
    Panel {
        Section(tr(R.string.mirror_title))
        Text(tr(message))
        if(watching && visible) {
            val renderer=remember(device){
                MirrorRtc.initialize(activity)
                SurfaceViewRenderer(activity).apply {
                    init(MirrorRtc.egl.eglBaseContext,null)
                    setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                    setEnableHardwareScaler(true)
                }
            }
            DisposableEffect(renderer) {onDispose {renderer.release()}}
            AndroidView(factory={renderer},modifier=Modifier.fillMaxWidth().aspectRatio(9f/16f))
            LaunchedEffect(renderer) {
                val result=try {MirrorLink(activity.applicationContext,api,device,sink=renderer).run {message=it}}
                    catch(e:CancellationException){throw e} catch(_:Exception){R.string.mirror_network}
                message=result;watching=false
            }
        }
        OutlinedButton(onClick={
            watching=!watching
            message=if(watching) R.string.mirror_connecting else R.string.mirror_ended
        }) {Text(tr(if(watching) R.string.mirror_stop_view else R.string.mirror_start_view))}
    }
}
