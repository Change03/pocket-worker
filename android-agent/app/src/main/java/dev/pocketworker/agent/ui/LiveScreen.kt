package dev.pocketworker.agent.ui

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import dev.pocketworker.agent.R
import dev.pocketworker.agent.core.mirror.ScreenShareService
import dev.pocketworker.agent.tr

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
