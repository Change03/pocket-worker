package dev.pocketworker.agent.ui

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalView
import dev.pocketworker.agent.R
import dev.pocketworker.agent.tr
import dev.pocketworker.agent.core.network.RelayApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val Good = Color(0xff287657)
internal val Warning = Color(0xffad760b)
internal val Bad = Color(0xffc34142)
private val states = mapOf("QUEUED" to R.string.state_queued,"RUNNING" to R.string.state_running,"DONE" to R.string.state_done,
    "FAILED" to R.string.state_failed,"CANCELLED" to R.string.state_cancelled,"EXPIRED" to R.string.state_expired,
    "PENDING_APPROVAL" to R.string.state_pending_approval,"PENDING_INPUT" to R.string.state_pending_input,"REAUTH_REQUIRED" to R.string.state_reauth_required,
    "DEVICE_LOCKED" to R.string.state_device_locked,"CANCEL_REQUESTED" to R.string.state_cancel_requested,"OUTCOME_UNKNOWN" to R.string.state_outcome_unknown)
internal fun stateLabel(state: String) = states[state]?.let { tr(it) } ?: state
internal fun connectionLabel(value: String) = tr(when(value) {"online" -> R.string.online; "hibernating" -> R.string.hibernating; else -> R.string.offline})
internal fun stateColor(state: String) = when(state) {
    "PENDING_APPROVAL","PENDING_INPUT","REAUTH_REQUIRED","DEVICE_LOCKED","hibernating" -> Warning
    "OFFLINE","offline","OUTCOME_UNKNOWN","FAILED","EXPIRED" -> Bad
    else -> Good
}
@Composable internal fun Panel(content: @Composable ColumnScope.()->Unit) {
    Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp),
        colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp),content=content)
    }
}
@Composable internal fun Timeline(items: List<JSONObject>) {
    items.asReversed().forEach { event ->
        val state=event.optString("state")
        Row(Modifier.fillMaxWidth().padding(vertical=4.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Text(when(state){"DONE"->"✓";"PENDING_APPROVAL","PENDING_INPUT"->"◆";"FAILED","OUTCOME_UNKNOWN"->"!";else->"●"},color=stateColor(state))
            Column {
                Text(tr(R.string.timeline_step,event.optInt("step"),stateLabel(state),tr(R.string.seconds_elapsed,event.optLong("elapsed_ms")/1000)),style=MaterialTheme.typography.labelMedium)
                Text(event.optString("display_status",stateLabel(state)))
            }
        }
    }
}
@Composable internal fun DebugLogs(text: String) {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick={open=!open}) {Text(tr(R.string.developer_logs))}
    if(open) androidx.compose.foundation.text.selection.SelectionContainer {
        Text(text,style=MaterialTheme.typography.bodySmall)
    }
}
@Composable internal fun RelayDashboard(api: RelayApi,role: String,visible: Boolean) {
    var value by remember(api.base,role) { mutableStateOf<JSONObject?>(null) }
    var error by remember { mutableStateOf("") };var revision by remember { mutableIntStateOf(0) }
    LaunchedEffect(api.base,role,visible,revision) {
        if(!visible)return@LaunchedEffect
        while(true) {
            try { value=api.status(role);error="" } catch(e:CancellationException){throw e}
            catch(e:Exception){error=e.message ?: tr(R.string.fetch_failed)}
            delay(300_000)
        }
    }
    Panel {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
            Text(tr(R.string.dashboard),style=MaterialTheme.typography.titleMedium)
            TextButton(onClick={revision++}){Text(tr(R.string.refresh))}
        }
        if(error.isNotEmpty())Text(error,color=MaterialTheme.colorScheme.error)
        value?.let { data ->
            val devices=data.getJSONArray("devices")
            for(i in 0 until devices.length()){
                val device=devices.getJSONObject(i);val status=device.getString("connection")
                Text(device.getString("displayName")+" · "+connectionLabel(status),color=stateColor(status))
            }
            Text(tr(R.string.scope),style=MaterialTheme.typography.bodySmall)
            for((name,label) in listOf("daily_requests" to R.string.requests,"daily_sqlite_writes" to R.string.writes)) {
                val percent=data.getJSONObject("estimated_percent").getDouble(name)
                Text(tr(R.string.usage_line,tr(label),data.getLong(name),data.getJSONObject("limits").getLong(name),percent))
                LinearProgressIndicator(progress={ (percent/100).toFloat().coerceIn(0f,1f) },modifier=Modifier.fillMaxWidth(),color=if(percent>=100) Bad else if(percent>=80) Warning else Good)
            }
            Text(tr(R.string.calls,data.getLong("daily_gpt_calls")))
            val deadline=Instant.parse(data.getString("reset_at_utc"))
            val stamp=remember(data){android.os.SystemClock.elapsedRealtime()}
            var seconds by remember(data){mutableLongStateOf(data.getLong("seconds_until_reset"))}
            LaunchedEffect(data,visible){
                if(visible)while(true){seconds=(data.getLong("seconds_until_reset")-(android.os.SystemClock.elapsedRealtime()-stamp)/1000).coerceAtLeast(0)
                    if(seconds==0L){revision++;break};delay(1000)}
            }
            val local=DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault()).format(deadline)
            Text(tr(R.string.reset,local,String.format(Locale.ROOT,"%02d:%02d:%02d",seconds/3600,(seconds/60)%60,seconds%60)),style=MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable internal fun Standby(activity: MainActivity,online: Boolean,visible: Boolean,exit:()->Unit){
    var point by remember{mutableIntStateOf(0)}
    var battery by remember{mutableStateOf("")}
    DisposableEffect(activity){
        val before=activity.window.attributes.screenBrightness
        activity.window.attributes=activity.window.attributes.apply {screenBrightness=.07f}
        onDispose {activity.window.attributes=activity.window.attributes.apply {screenBrightness=before}}
    }
    LaunchedEffect(visible){if(visible)while(true){
        val status=activity.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val scale=status?.getIntExtra(BatteryManager.EXTRA_SCALE,0)?:0
        battery=if(scale>0)tr(R.string.battery,status!!.getIntExtra(BatteryManager.EXTRA_LEVEL,0)*100/scale,status.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,0)/10.0) else tr(R.string.battery_unknown)
        point=(point+1)%5;delay(60_000)
    }}
    Dialog(onDismissRequest=exit,properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)) {
    val dialog=(LocalView.current.parent as? DialogWindowProvider)?.window
    SideEffect { dialog?.let { w -> w.attributes=w.attributes.apply {screenBrightness=.07f} } }
    Column(Modifier.fillMaxSize().background(Color.Black).windowInsetsPadding(WindowInsets.safeDrawing).padding(22.dp)
        .offset(x=(point*2).dp,y=(point*5).dp),verticalArrangement=Arrangement.Center) {
        Text(tr(R.string.standby_title),color=Color.LightGray,style=MaterialTheme.typography.titleLarge)
        Text(tr(R.string.connection_state,connectionLabel(if(online)"online" else "offline")),color=Color.LightGray)
        Text(battery,color=Color.LightGray)
        Text(tr(R.string.charge_tip),color=Color.Gray)
        TextButton(onClick=exit){Text(tr(R.string.exit_standby),color=Color.White)}
    }
    }
}
