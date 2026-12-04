package dev.pocketworker.agent.ui

import android.Manifest
import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import dev.pocketworker.agent.R
import dev.pocketworker.agent.tr
import dev.pocketworker.agent.core.llm.ChatGptPlanProvider
import dev.pocketworker.agent.core.network.*
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.time.Instant

private enum class WorkerPanel { ACCESS, POWER, MODEL, PAIR, SESSION, USAGE }

@Composable internal fun WorkerScreen(activity: MainActivity, api: RelayApi, enabled: Boolean, visible: Boolean, onRegistration: ()->Unit) {
    val store = api.store
    val login = activity.loginState
    val scope = rememberCoroutineScope()
    var panel by rememberSaveable { mutableStateOf<WorkerPanel?>(null) }
    var info by remember { mutableStateOf("") }
    var pair by remember { mutableStateOf(runCatching {
        JSONObject(store.get("relay.pair")).takeIf { Instant.parse(it.getString("expiresAt")).toEpochMilli() > System.currentTimeMillis() }
    }.getOrNull()) }
    var claimed by remember { mutableStateOf<JSONObject?>(null) }
    var device by remember { mutableStateOf(JSONObject(store.get("relay.worker","{}")).optString("deviceId")) }
    var busy by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var checkedPlan by remember { mutableIntStateOf(0) }
    var mode by remember { mutableStateOf(store.get("provider","plan")) }
    var model by remember(mode) { mutableStateOf(store.get("model."+mode)) }
    var apiKey by remember(mode) { mutableStateOf(store.get("key."+mode)) }
    var configured by remember(mode) { mutableStateOf(apiKey.isNotBlank() && model.isNotBlank()) }
    var vision by remember { mutableStateOf(store.get("vision")=="on") }
    val running by WorkerForegroundService.running.collectAsState()
    val connected by WorkerForegroundService.connected.collectAsState()
    val timeline by WorkerForegroundService.timeline.collectAsState()
    val logs by WorkerForegroundService.logs.collectAsState()
    val step by WorkerForegroundService.activeStep.collectAsState()
    val plan = remember(login.revision,checkedPlan,visible,timeline.lastOrNull()) {
        store.get("plan.profile").isNotEmpty() && store.get("plan.reauth").isEmpty()
    }
    val modelReady = if(mode=="plan") plan else configured
    val paired = device.isNotBlank()
    var standby by remember { mutableStateOf(false) }
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (!it) info = tr(R.string.notification_tip)
    }
    fun open(next: WorkerPanel) { info=""; panel=next }
    fun requestCode() {
        if (busy || running) return
        busy=true
        scope.action({info=it}) {
            try { pair=api.startPair(); claimed=null; info="" } finally { busy=false }
        }
    }
    fun pairPanel() {
        open(WorkerPanel.PAIR)
        if (pair==null && !paired) requestCode()
    }
    val currentPair = pair
    LaunchedEffect(currentPair,visible,revision) {
        if (!visible || currentPair==null) return@LaunchedEffect
        val expires = Instant.parse(currentPair.getString("expiresAt")).toEpochMilli()
        while (System.currentTimeMillis() < expires) {
            if (claimed==null) {
                try {
                    val result = api.pairStatus()
                    if (result.optString("state")=="CLAIMED") {
                        claimed=result
                        panel=WorkerPanel.PAIR
                    }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: HttpFailure) { if (e.status==404) break }
                catch (_: java.io.IOException) { }
            }
            delay(minOf(10_000L,(expires-System.currentTimeMillis()).coerceAtLeast(1)))
        }
        pair=null; claimed=null; store.put("relay.pair",""); info=tr(R.string.expired_code)
    }
    LaunchedEffect(visible,running,step,panel,standby) {
        if(visible && running && step==null && panel==null && !standby) { delay(60_000); standby=true }
        if(step!=null) standby=false
    }
    if(standby) { Standby(activity,connected,visible){standby=false}; return }

    val next = when {
        running -> WorkerPanel.SESSION
        !paired -> WorkerPanel.PAIR
        !enabled -> WorkerPanel.ACCESS
        !modelReady -> WorkerPanel.MODEL
        else -> WorkerPanel.SESSION
    }
    val headline = when {
        step!=null -> R.string.hero_working
        running && connected -> R.string.hero_online
        running -> R.string.hero_connecting
        next==WorkerPanel.PAIR -> R.string.hero_pair
        next==WorkerPanel.ACCESS -> R.string.hero_access
        next==WorkerPanel.MODEL -> R.string.hero_model
        else -> R.string.hero_ready
    }
    Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(24.dp),color=Pine,contentColor=Color.White) {
        Column(Modifier.padding(20.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                StatusPill(tr(if(running) R.string.session_live else R.string.session_stopped))
                DeviceLinkArt(paired)
            }
            Text(tr(headline),style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
            val action = when(next) {
                WorkerPanel.PAIR -> if(currentPair!=null) R.string.show_code else R.string.pair_phone
                WorkerPanel.ACCESS -> R.string.setup_access
                WorkerPanel.MODEL -> R.string.model_heading
                else -> if(running) R.string.stop_worker else R.string.start_worker
            }
            Button(onClick={if(next==WorkerPanel.PAIR)pairPanel() else open(next)},shape=RoundedCornerShape(12.dp),
                colors=ButtonDefaults.buttonColors(containerColor=Mint,contentColor=Pine)) { Text(tr(action),fontWeight=FontWeight.Bold) }
        }
    }
    if(!paired) InviteScanner(api,!running && !busy,onRegistration)
    if(info.isNotBlank() && panel==null) Text(info,color=MaterialTheme.colorScheme.primary)
    if(login.lastRole=="plan" && login.message.isNotEmpty() && !plan && panel!=WorkerPanel.MODEL) Text(login.message)
    Text(tr(R.string.setup_progress,listOf(enabled,activity.batteryExempt,modelReady,paired).count {it}),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
    CardGroup {
        SetupRow("1",tr(R.string.setup_access),tr(if(enabled)R.string.access_on else R.string.access_off),enabled){open(WorkerPanel.ACCESS)}
        HorizontalDivider(Modifier.padding(horizontal=16.dp),color=MaterialTheme.colorScheme.outlineVariant)
        SetupRow("2",tr(R.string.battery_settings),tr(if(activity.batteryExempt)R.string.battery_done else R.string.battery_optional),activity.batteryExempt){open(WorkerPanel.POWER)}
        HorizontalDivider(Modifier.padding(horizontal=16.dp),color=MaterialTheme.colorScheme.outlineVariant)
        SetupRow("3",if(mode=="plan") tr(R.string.provider_plan) else tr(if(mode=="openai")R.string.provider_openai else R.string.provider_gemini),
            if(modelReady) tr(if(mode=="plan")R.string.plan_connected else R.string.ready) else tr(R.string.model_heading),modelReady){open(WorkerPanel.MODEL)}
        HorizontalDivider(Modifier.padding(horizontal=16.dp),color=MaterialTheme.colorScheme.outlineVariant)
        SetupRow("4",tr(R.string.role_controller),tr(if(paired)R.string.phone_paired else if(pair!=null)R.string.code_waiting else R.string.pair_phone),paired){pairPanel()}
    }
    if(paired) ShareScreenPanel(activity,device)
    if(timeline.isNotEmpty()) Panel { Section(tr(R.string.activity_history)); Timeline(timeline) }
    if(paired) TextButton(onClick={open(WorkerPanel.USAGE)}) { Text(tr(R.string.dashboard)) }
    if(running) TextButton(onClick={standby=true}) { Text(tr(R.string.standby)) }
    if(logs.isNotEmpty()) DebugLogs(logs.takeLast(30).joinToString("\n"))

    val active = panel ?: return
    val title = when(active) {
        WorkerPanel.ACCESS -> R.string.setup_access
        WorkerPanel.POWER -> R.string.battery_settings
        WorkerPanel.MODEL -> R.string.model_heading
        WorkerPanel.PAIR -> R.string.pair_phone
        WorkerPanel.SESSION -> if(running) R.string.stop_worker else R.string.start_worker
        WorkerPanel.USAGE -> R.string.dashboard
    }
    Sheet(tr(title),{panel=null}) {
        when(active) {
            WorkerPanel.ACCESS -> {
                Text(tr(R.string.access_guide))
                Button(onClick={if(!activity.deviceSettings.accessibility()) info=tr(R.string.settings_unavailable)}) { Text(tr(R.string.open_accessibility)) }
                if(Build.VERSION.SDK_INT>=33 && !enabled) {
                    HorizontalDivider()
                    var help by rememberSaveable {mutableStateOf(false)}
                    TextButton(onClick={help=!help}) {Text(tr(R.string.restricted_toggle))}
                    if(help) {
                        Text(tr(R.string.access_denied_help))
                        OutlinedButton(onClick={if(!activity.deviceSettings.appInfo())info=tr(R.string.settings_unavailable)}) { Text(tr(R.string.own_app_info)) }
                    }
                }
                if(enabled) Text(tr(R.string.access_on),color=MaterialTheme.colorScheme.primary)
            }
            WorkerPanel.POWER -> {
                Text(tr(if(activity.batteryExempt)R.string.battery_done else R.string.battery_help))
                if(!activity.batteryExempt) Button(onClick={if(!activity.deviceSettings.battery())info=tr(R.string.settings_unavailable)}) {Text(tr(R.string.battery_allow))}
                OutlinedButton(onClick={activity.startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS))}) {Text(tr(R.string.display_settings))}
                TextButton(onClick={activity.getSystemService(KeyguardManager::class.java).requestDismissKeyguard(activity,null)}) {Text(tr(R.string.unlock_request))}
                TextButton(onClick={panel=null;standby=true}) {Text(tr(R.string.standby))}
            }
            WorkerPanel.MODEL -> {
                Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    listOf("plan" to R.string.provider_plan,"openai" to R.string.provider_openai,"gemini" to R.string.provider_gemini).forEach { (id,label) ->
                        FilterChip(selected=mode==id,enabled=!running && login.pending==null,onClick={mode=id;store.put("provider",id)},label={Text(tr(label))})
                    }
                }
                if(mode=="plan") {
                    Text(tr(if(plan)R.string.plan_connected else R.string.plan_intro),style=MaterialTheme.typography.titleMedium,color=MaterialTheme.colorScheme.primary)
                    val app = activity.applicationContext
                    var diagnosing by remember { mutableStateOf(false) }
                    if (!plan && login.pending == null) OutlinedButton(enabled = !diagnosing, onClick = {
                        diagnosing = true
                        scope.action({ info = it }) {
                            try { ChatGptPlanProvider(store).checkSignInNetwork(); info = tr(R.string.auth_diagnostic_ok) }
                            finally { diagnosing = false }
                        }
                    }) { Text(tr(if (diagnosing) R.string.auth_diagnosing else R.string.auth_diagnose)) }
                    if(plan) {
                        var checking by remember {mutableStateOf(false)}
                        OutlinedButton(enabled=!checking && !running && login.pending==null,onClick={
                            checking=true
                            scope.action({info=it}) {
                                try { info=tr(R.string.model_check_passed,ChatGptPlanProvider(store).checkConnection()) }
                                catch(e:dev.pocketworker.agent.core.llm.Reauth) { store.put("plan.reauth","required");checkedPlan++;info=tr(R.string.need_reauth) }
                                finally { checking=false }
                            }
                        }) { Text(tr(R.string.check_connection)) }
                    }
                    if(login.pending=="plan") TextButton(onClick=login::cancel) { Text(tr(R.string.cancel_signin)) }
                    else Button(enabled=login.pending==null,onClick={login.start("plan"){ChatGptPlanProvider(store).login(app,login::awaitReturn)}}) {
                        Text(tr(if(plan)R.string.plan_reconnect else R.string.plan_login))
                    }
                    if(login.lastRole=="plan" && login.message.isNotBlank() && login.message!=tr(R.string.plan_connected)) Text(login.message)
                } else Field(tr(R.string.api_key),apiKey,{apiKey=it},true)
                var advanced by remember(mode){mutableStateOf(false)}
                if(mode=="plan") TextButton(onClick={advanced=!advanced}) {Text(tr(R.string.model_options))}
                if(mode=="plan" && advanced && login.pending==null) TextButton(enabled=!running,onClick={
                    login.start("plan"){ChatGptPlanProvider(store).login(activity.applicationContext,login::awaitReturn,fresh=true)}
                }) {Text(tr(R.string.auth_new_registration))}
                if(mode!="plan" || advanced) {
                    Field(tr(if(mode=="plan")R.string.plan_model_id else R.string.model_id),model,{model=it})
                    OutlinedButton(enabled=!running,onClick={
                        store.put("model."+mode,model.trim())
                        if(mode!="plan") {store.put("key."+mode,apiKey.trim());configured=apiKey.isNotBlank() && model.isNotBlank()}
                        info=tr(R.string.model_saved)
                    }) {Text(tr(R.string.save_model))}
                }
            }
            WorkerPanel.PAIR -> {
                InviteScanner(api,!running && !busy,onRegistration)
                if(paired) Text(tr(R.string.phone_paired),color=MaterialTheme.colorScheme.primary)
                val match=claimed
                if(currentPair!=null && match!=null) {
                    Text(tr(R.string.pair_compare))
                    Text(match.getString("phrase"),style=MaterialTheme.typography.headlineMedium,fontFamily=FontFamily.Monospace)
                    Button(enabled=!busy,onClick={
                        busy=true
                        scope.action({info=it}) {
                            try {
                                device=api.pairStatus(true).getString("deviceId"); pair=null;claimed=null;panel=null;info=tr(R.string.pair_done)
                            } finally {busy=false}
                        }
                    }) {Text(tr(R.string.confirm_pair))}
                } else if(currentPair!=null) {
                    Text(tr(R.string.scan_from_phone))
                    PairCode(api.base,currentPair)
                    Text(tr(R.string.pair_manual))
                    Text(api.base,style=MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        TextButton(onClick={
                            activity.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(tr(R.string.role_controller),api.base))
                            info=tr(R.string.controller_address_copied)
                        }) {Text(tr(R.string.copy_controller_address))}
                        TextButton(onClick={revision++}){Text(tr(R.string.refresh))}
                    }
                } else if(!busy) Text(tr(R.string.pair_manual))
                if(currentPair==null && !running) OutlinedButton(enabled=!busy && api.base.isNotEmpty(),onClick=::requestCode){Text(tr(R.string.new_code))}
                if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            WorkerPanel.SESSION -> {
                if(running) {
                    Text(tr(R.string.worker_notification))
                    Button(onClick={activity.startService(Intent(activity,WorkerForegroundService::class.java).setAction("STOP"));panel=null}) {Text(tr(R.string.stop_worker))}
                } else {
                    Text(tr(R.string.consent_details))
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        Text(tr(R.string.vision),Modifier.weight(1f))
                        Switch(checked=vision,enabled=Build.VERSION.SDK_INT>=30,onCheckedChange={vision=it;store.put("vision",if(it)"on" else "off")})
                    }
                    Button(enabled=enabled && modelReady && paired,onClick={
                        if(Build.VERSION.SDK_INT>=33) notify.launch(Manifest.permission.POST_NOTIFICATIONS)
                        activity.toggleService(WorkerForegroundService::class.java,true);panel=null
                    }) { Text(tr(R.string.agree_start)) }
                }
            }
            WorkerPanel.USAGE -> RelayDashboard(api,"worker",visible)
        }
        if(info.isNotBlank()) Text(info,color=MaterialTheme.colorScheme.primary)
    }
}

@Composable private fun PairCode(base: String, pair: JSONObject) {
    val code=pair.getString("code")
    val qr=remember(base,pair) {
        val size=320
        val matrix=QRCodeWriter().encode(base+"/#pair="+pair.getString("ticket"),BarcodeFormat.QR_CODE,size,size)
        Bitmap.createBitmap(IntArray(size*size){if(matrix[it%size,it/size])android.graphics.Color.BLACK else android.graphics.Color.WHITE},size,size,Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    Column(Modifier.fillMaxWidth().background(Color.White,RoundedCornerShape(16.dp)).padding(10.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        Image(qr,tr(R.string.qr_description),Modifier.size(145.dp))
        Text(code.chunked(3).joinToString(" "),fontSize=28.sp,fontFamily=FontFamily.Monospace,fontWeight=FontWeight.Bold,color=Pine)
    }
}
