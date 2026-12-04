package dev.pocketworker.agent.ui

import dev.pocketworker.agent.R
import dev.pocketworker.agent.tr
import android.Manifest
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import dev.pocketworker.agent.core.accessibility.APPS
import dev.pocketworker.agent.core.accessibility.AgentAccessibilityService
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import kotlinx.coroutines.launch
import dev.pocketworker.agent.core.llm.ChatGptPlanProvider
import dev.pocketworker.agent.core.network.*
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.time.Instant

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable internal fun WorkerScreen(activity: MainActivity, api: RelayApi, enabled:Boolean, visible:Boolean) {
    val store=api.store
    val scope=rememberCoroutineScope()
    var info by remember { mutableStateOf("") }
    var pair by remember { mutableStateOf(runCatching { JSONObject(store.get("relay.pair")).takeIf { Instant.parse(it.getString("expiresAt")).toEpochMilli() > System.currentTimeMillis() } }.getOrNull()) }
    var claimed by remember { mutableStateOf<JSONObject?>(null) }
    var device by remember { mutableStateOf(JSONObject(store.get("relay.worker","{}")).optString("deviceId")) }
    var mode by remember { mutableStateOf(store.get("provider","plan")) }
    var model by remember(mode) { mutableStateOf(store.get("model."+mode)) }
    var apiKey by remember(mode) { mutableStateOf(store.get("key."+mode)) }
    var choices by remember { mutableStateOf(store.get("apps").split(",").filter { it in APPS }.toSet()) }
    var vision by remember { mutableStateOf(store.get("vision")=="on") }
    var consent by remember { mutableStateOf(false) }
    var planConnected by remember { mutableStateOf(store.get("plan.profile").isNotEmpty()) }
    var keyConfigured by remember(mode) {mutableStateOf(store.get("key."+mode).isNotBlank() && store.get("model."+mode).isNotBlank())}
    val running by WorkerForegroundService.running.collectAsState()
    val logs by WorkerForegroundService.logs.collectAsState()
    val timeline by WorkerForegroundService.timeline.collectAsState()
    val activeStep by WorkerForegroundService.activeStep.collectAsState()
    val connected by WorkerForegroundService.connected.collectAsState()
    var standby by remember {mutableStateOf(false)}
    val modelSection=remember{BringIntoViewRequester()}
    val pairSection=remember{BringIntoViewRequester()}
    LaunchedEffect(visible,running,activeStep,standby) {
        if(visible && running && activeStep==null && !standby){delay(60000);standby=true}
        if(activeStep!=null)standby=false
    }
    if(standby){Standby(activity,connected,visible){standby=false};return}
    fun issue(s:String) { info=s }
    val notifyPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) issue(tr(R.string.notification_tip))
    }
    Panel {
        Section(tr(R.string.onboarding))
        Text(tr(R.string.wizard_help),style=MaterialTheme.typography.bodySmall)
        val steps=listOf(R.string.setup_access to enabled,R.string.setup_battery to activity.batteryExempt,
            R.string.setup_model to (if(mode=="plan")planConnected else keyConfigured),R.string.setup_pair to device.isNotBlank())
        steps.forEachIndexed { i,(label,ok) ->
            OutlinedButton(modifier=Modifier.fillMaxWidth(),onClick={when(i){
                0->activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                1->activity.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                2->scope.launch {modelSection.bringIntoView()}
                else->scope.action(::issue){ if(device.isBlank() && pair==null){pair=api.startPair();claimed=null};pairSection.bringIntoView()}
            }}){Text(tr(R.string.setup_step,i+1,tr(label),tr(if(ok)R.string.ready else R.string.setup_needed)),color=if(ok)Good else MaterialTheme.colorScheme.primary)}
        }
    }
    if(device.isNotEmpty())RelayDashboard(api,"worker",visible)
    if(timeline.isNotEmpty())Panel {Section(tr(R.string.activity_history));Timeline(timeline)}
    Box(Modifier.bringIntoViewRequester(pairSection)){Section(tr(R.string.pair_heading))}
    if (device.isNotEmpty()) Text(tr(R.string.paired,device.take(8)))
    OutlinedButton(onClick={scope.action(::issue) { pair=api.startPair();claimed=null;info="" }},enabled=api.base.isNotEmpty() && !running) {Text(tr(R.string.new_code))}
    val currentPair=pair
    if (currentPair!=null) {
        Text(currentPair.getString("code"),style=MaterialTheme.typography.headlineMedium)
        val qr=remember(currentPair) {
            val matrix=QRCodeWriter().encode(api.base+"/#pair="+currentPair.getString("ticket"),BarcodeFormat.QR_CODE,320,320)
            Bitmap.createBitmap(IntArray(320*320) { if (matrix[it%320,it/320]) android.graphics.Color.BLACK else android.graphics.Color.WHITE },320,320,Bitmap.Config.ARGB_8888).asImageBitmap()
        }
        Image(qr,tr(R.string.qr_description),Modifier.size(160.dp))
        LaunchedEffect(currentPair,visible) {
            if (!visible) return@LaunchedEffect
            val end=Instant.parse(currentPair.getString("expiresAt")).toEpochMilli()
            while (System.currentTimeMillis()<end && claimed==null) {
                val p=runCatching { api.pairStatus() }.getOrNull()
                if (p?.optString("state")=="CLAIMED") claimed=p else delay(15_000)
            }
            if (System.currentTimeMillis()>=end) {pair=null;issue(tr(R.string.expired_code))}
        }
        if (claimed!=null) {
            Text(tr(R.string.match_phrase,claimed!!.optString("owner"),claimed!!.optString("phrase")))
            Button(onClick={scope.action(::issue) {device=api.pairStatus(true).getString("deviceId");pair=null;claimed=null;issue(tr(R.string.pair_done))}}){Text(tr(R.string.confirm_pair))}
        }
    }
    Box(Modifier.bringIntoViewRequester(modelSection)){Section(tr(R.string.model_heading))}
    Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
        listOf("plan" to tr(R.string.provider_plan),"openai" to tr(R.string.provider_openai),"gemini" to tr(R.string.provider_gemini)).forEach { (v,label) ->
            FilterChip(selected=mode==v,onClick={mode=v;store.put("provider",v)},enabled=!running,label={Text(label)})
        }
    }
    if(mode=="plan") {
        Text(if(planConnected) tr(R.string.plan_connected) else tr(R.string.plan_intro))
        OutlinedButton(onClick={scope.action(::issue){ChatGptPlanProvider(store).login(activity);planConnected=true;issue(tr(R.string.plan_confirmed))}}) {Text(tr(R.string.plan_login))}
    } else Field(tr(R.string.api_key),apiKey,{apiKey=it},true)
    Field(if(mode=="plan") tr(R.string.plan_model_id) else tr(R.string.model_id),model,{model=it})
    OutlinedButton(onClick={store.put("model."+mode,model.trim());if(mode!="plan"){store.put("key."+mode,apiKey.trim());keyConfigured=apiKey.isNotBlank() && model.isNotBlank()};issue(tr(R.string.model_saved))}) {Text(tr(R.string.save_model))}
    Section(tr(R.string.choose_apps))
    var allApps by remember {mutableStateOf(false)}
    TextButton(onClick={allApps=!allApps}){Text(tr(R.string.apps_more))}
    APPS.filterKeys { allApps || it in choices || it in setOf("com.nhn.android.search","com.coupang.mobile","com.kakao.talk") }.forEach { (pkg,name) ->
        Row(verticalAlignment=Alignment.CenterVertically) {
            Checkbox(checked=pkg in choices,onCheckedChange={ v -> choices=if(v) choices+pkg else choices-pkg;store.put("apps",choices.joinToString(","));AgentAccessibilityService.current?.updateAllowedPackages() },enabled=!running)
            Text(name)
        }
    }
    Row(verticalAlignment=Alignment.CenterVertically) {
        Checkbox(checked=vision,onCheckedChange={vision=it;store.put("vision",if(it)"on" else "off")},enabled=Build.VERSION.SDK_INT>=30 && !running)
        Text(tr(R.string.vision))
    }
    Text(if(enabled) tr(R.string.access_on) else tr(R.string.access_off))
    Text(tr(R.string.consent_details))
    OutlinedButton(onClick={activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))}){Text(tr(R.string.open_accessibility))}
    Row(verticalAlignment=Alignment.CenterVertically) {Checkbox(checked=consent,onCheckedChange={consent=it},enabled=!running);Text(tr(R.string.consent_allow))}
    Button(onClick={
        if(!running && Build.VERSION.SDK_INT>=33) notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        if(running) activity.startService(Intent(activity,WorkerForegroundService::class.java).setAction("STOP"))
        else activity.toggleService(WorkerForegroundService::class.java,true)
    },enabled=running || (consent && enabled && device.isNotBlank() && choices.isNotEmpty() && (if(mode=="plan") planConnected else store.get("key."+mode).isNotEmpty() && store.get("model."+mode).isNotEmpty()))) {
        Text(if(running) tr(R.string.stop_worker) else tr(R.string.start_worker))
    }
    var settings by remember { mutableStateOf(false) }
    TextButton(onClick={settings=!settings}) {Text(tr(R.string.long_settings))}
    if(settings) {
        Text(tr(R.string.charging_tip))
        OutlinedButton(onClick={activity.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))}){Text(tr(R.string.battery_settings))}
        OutlinedButton(onClick={activity.startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS))}){Text(tr(R.string.display_settings))}
        OutlinedButton(onClick={activity.getSystemService(KeyguardManager::class.java).requestDismissKeyguard(activity,null)}){Text(tr(R.string.unlock_request))}
    }
    if(info.isNotEmpty()) Text(info)
    TextButton(onClick={standby=true}){Text(tr(R.string.standby))}
    if(logs.isNotEmpty()) DebugLogs(logs.takeLast(30).joinToString("\n"))
}
