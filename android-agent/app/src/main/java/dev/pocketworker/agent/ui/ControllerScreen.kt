package dev.pocketworker.agent.ui

import dev.pocketworker.agent.R
import dev.pocketworker.agent.tr
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import dev.pocketworker.agent.core.network.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.util.UUID

private val finishedJobs = setOf("DONE","FAILED","CANCELLED","EXPIRED","OUTCOME_UNKNOWN")

@Composable internal fun ControllerScreen(activity: MainActivity,api: RelayApi, visible:Boolean, relayChanged: ()->Unit) {
    val store=api.store; val scope=rememberCoroutineScope()
    var info by remember { mutableStateOf("") }
    fun issue(s:String){info=s}
    val login = activity.loginState
    var nativeRevision by remember { mutableIntStateOf(0) }
    val auth = remember(login.revision, nativeRevision, visible) { store.get("relay.controller").isNotEmpty() }
    var code by remember {mutableStateOf("")}
    var phrase by rememberSaveable {mutableStateOf("")}
    var claimedDevice by rememberSaveable {mutableStateOf("")}
    var claimUntil by rememberSaveable {mutableLongStateOf(0L)}
    var loaded by remember {mutableStateOf(false)}
    var devices by remember {mutableStateOf(listOf<JSONObject>())}
    var selected by remember {mutableStateOf("")}
    var goal by remember {mutableStateOf("")}
    var jobId by remember {mutableStateOf(store.get("relay.job"))}
    var data by remember {mutableStateOf<JSONObject?>(null)}
    var submittedId by rememberSaveable {mutableStateOf("")}
    var sendError by remember {mutableStateOf("")}
    var submitting by remember {mutableStateOf(false)}
    var earlyStatus by remember {mutableStateOf<JSONObject?>(null)}
    val focus = LocalFocusManager.current
    fun showStatus(item: JSONObject) {
        val old = data
        if (old != null && old.optString("commandId") == item.getString("commandId")) {
            if (old.optString("state") in finishedJobs) return
            val order = old.getString("updatedAt").compareTo(item.getString("updatedAt"))
            if (order > 0 || (order == 0 && old.optInt("step") > item.optInt("step"))) return
        }
        data = item
    }
    var rev by remember {mutableIntStateOf(0)}
    var answer by remember {mutableStateOf("")}
    val watch by ControllerWatchService.active.collectAsState()
    val connected by ControllerWatchService.connected.collectAsState()
    var focused by remember {mutableStateOf(activity.intent.getStringExtra("job"))}
    val push by ControllerWatchService.latest.collectAsState()
    val connection by ControllerWatchService.notice.collectAsState()
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if(!it) issue(tr(R.string.notification_permission)) }
    val scanner=rememberLauncherForActivityResult(ScanContract()) { if(it.contents!=null) code=it.contents }
    suspend fun refreshDevices() {
        val arr=try { api.controller("/v1/devices").getJSONArray("devices") } catch(e:HttpFailure) {
            if(e.status==401) { store.put("relay.controller","");nativeRevision++;issue(tr(R.string.controller_expired));return }
            throw e
        }
        loaded=true
        devices=(0 until arr.length()).map(arr::getJSONObject)
        if(devices.none {it.getString("deviceId")==selected}) selected=devices.firstOrNull()?.getString("deviceId") ?: ""
    }
    val app = activity.applicationContext
    fun signIn() = login.start("controller") { api.controllerLogin(app,login::awaitReturn) }
    if (!auth) {
        NativePairPanel(api,visible) { nativeRevision++; relayChanged() }
        if(login.pending=="controller") TextButton(onClick=login::cancel){Text(tr(R.string.cancel_signin))}
        else TextButton(enabled=api.base.isNotEmpty() && login.pending==null,onClick=::signIn){Text(tr(R.string.relay_account_login))}
        if(login.lastRole=="controller" && login.message.isNotBlank()) Text(login.message)
        if(info.isNotBlank())Text(info)
        return
    }
    var manage by rememberSaveable {mutableStateOf(false)}
    val singleDevice = remember(nativeRevision,auth) { JSONObject(store.get("relay.controller","{}")).has("deviceId") }
    Text(tr(R.string.my_devices),style=MaterialTheme.typography.titleLarge)
    TextButton(onClick={manage=!manage}){Text(tr(R.string.manage_connections))}
    LaunchedEffect(loaded,devices.isEmpty()) { if(loaded && devices.isEmpty()) manage=true }
    if(manage) {
    var switchDevice by rememberSaveable { mutableStateOf(singleDevice && devices.isEmpty()) }
    TextButton(onClick={switchDevice=!switchDevice}){Text(tr(R.string.switch_paired_device))}
    if(switchDevice) NativePairPanel(api,visible) { nativeRevision++;relayChanged(); switchDevice=false; jobId="";data=null;focused=null; devices=emptyList();selected="" }
    OutlinedButton(enabled=login.pending==null,onClick=::signIn){Text(tr(R.string.relay_account_login))}
    if(login.lastRole=="controller" && login.message.isNotBlank()) Text(login.message)
    if(!singleDevice) {
    Field(tr(R.string.pair_code),code,{code=it})
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
        OutlinedButton(onClick={scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt(tr(R.string.scan_prompt)).setBeepEnabled(false))}){Text(tr(R.string.scan_qr))}
        Button(enabled=code.isNotBlank(),onClick={scope.action(::issue){val p=api.claim(code);phrase=p.getString("phrase");claimedDevice=p.getString("deviceId");claimUntil=android.os.SystemClock.elapsedRealtime()+p.optLong("expiresInMs",300_000);issue(tr(R.string.verify_phrase))}}){Text(tr(R.string.pair_device))}
    }
    if(phrase.isNotEmpty())Text(tr(R.string.phrase,phrase))
    }
    }
    LaunchedEffect(claimedDevice,claimUntil,visible) {
        if(!visible || claimedDevice.isEmpty()) return@LaunchedEffect
        while(android.os.SystemClock.elapsedRealtime()<claimUntil) {
            try { refreshDevices() } catch(e:CancellationException){throw e} catch(_:java.io.IOException){}
            if(devices.any { it.getString("deviceId")==claimedDevice }) {
                selected=claimedDevice;claimedDevice="";phrase="";manage=false;issue(tr(R.string.pair_done));return@LaunchedEffect
            }
            delay(10_000)
        }
        claimedDevice="";phrase="";issue(tr(R.string.expired_code))
    }
    LaunchedEffect(auth,api.base,login.revision,nativeRevision) {try{refreshDevices()}catch(e:Exception){issue(e.message?:tr(R.string.fetch_failed))}}
    OutlinedButton(onClick={scope.action(::issue){refreshDevices()}}){Text(tr(R.string.refresh_devices))}
    devices.forEach { d -> val id=d.getString("deviceId")
        FilterChip(selected=id==selected,onClick={selected=id},label={Text(d.getString("displayName")+" · "+if(d.getBoolean("online")) tr(R.string.online) else tr(R.string.offline))})
    }
    if(devices.isEmpty()) Text(tr(R.string.refresh_tip))
    Panel {
    Section(tr(R.string.conversation))
    OutlinedTextField(value=goal,onValueChange={goal=it;sendError=""},modifier=Modifier.fillMaxWidth(),minLines=2,maxLines=5,label={Text(tr(R.string.command_goal))},placeholder={Text(tr(R.string.chat_example))})
    Button(enabled=selected.isNotBlank() && goal.isNotBlank() && !submitting,onClick={
        if (submitting) return@Button
        val text = goal.trim()
        val device = selected
        submitting=true; sendError=""; earlyStatus=null; focus.clearFocus()
        scope.action({sendError=it}) {
            try {
                val saved=JSONObject(store.get("relay.draft","{}"))
                val request=if(saved.optString("goal")==text && saved.optString("deviceId")==device) saved.getString("requestId") else UUID.randomUUID().toString()
                store.put("relay.draft",JSONObject().put("goal",text).put("deviceId",device).put("requestId",request).toString())
                val accepted=api.command(device,text,request)
                if (data?.optString("commandId") != accepted) data=null
                submittedId=accepted; jobId=accepted; focused=accepted
                earlyStatus?.takeIf { it.optString("commandId") == accepted }?.let(::showStatus)
                earlyStatus=null; store.put("relay.draft","")
                if (goal.trim() == text) goal=""
                rev++
            } finally {submitting=false}
        }
    }){Text(tr(if (submitting) R.string.command_sending else R.string.send_command))}
    val feedback = when {
        sendError.isNotEmpty() -> sendError
        submitting || submittedId.isEmpty() || submittedId != jobId -> ""
        data == null -> tr(R.string.command_received)
        data?.optString("deviceId") == selected -> data?.let { it.optString("result",it.optString("display_status")) }.orEmpty()
        else -> ""
    }
    if (feedback.isNotEmpty()) Text(feedback,Modifier.semantics { liveRegion=LiveRegionMode.Polite })
    }
    OutlinedButton(onClick={
        if (!watch && Build.VERSION.SDK_INT>=33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        activity.toggleService(ControllerWatchService::class.java,!watch)
    }){Text(if(watch)tr(R.string.stop_watch) else tr(R.string.start_watch))}
    if(watch && connection.isNotEmpty())Text(connection)
    LaunchedEffect(push,watch){if(watch && push.isNotEmpty()){val item=JSONObject(push);if(focused==null || focused==item.getString("commandId")){jobId=item.getString("commandId");showStatus(item)}}}
    if(selected.isNotEmpty()) key(selected) { ViewScreenPanel(activity,api,selected,visible) }
    val finished = data?.optString("commandId") == jobId && data?.optString("state") in finishedJobs
    LaunchedEffect(visible,watch,api.base,login.revision,nativeRevision) {
        if (!visible || watch) return@LaunchedEffect
        try {
            RelayClient(api,"controller").run({}) { _,frames ->
                for (raw in frames) {
                    val item=JSONObject(raw).optJSONObject("job") ?: continue
                    if (item.optString("commandId") == jobId) showStatus(item)
                    else if (submitting && item.optString("deviceId") == selected) earlyStatus=item
                }
            }
        } catch (e:CancellationException) {throw e}
        catch (_:Exception) { }
    }
    LaunchedEffect(jobId,visible,connected,rev,finished) {
        if(!visible || jobId.isEmpty() || finished)return@LaunchedEffect
        var same=0;var snapshot="";var failures=0
        while(true) {
            try {
                val id=jobId
                val item=api.controller("/v1/commands/"+id)
                if (jobId != id) return@LaunchedEffect
                showStatus(item);failures=0
                val state=item.getString("state")
                if(connected || state !in setOf("QUEUED","RUNNING","CANCEL_REQUESTED")) break
                val current=item.getString("updatedAt")
                same=if(current==snapshot) same+1 else 0;snapshot=current
                delay(NetworkPolicy.poll(same,item.optInt("retryAfterSeconds",15)))
            } catch(e:CancellationException){throw e}
            catch(e:Exception) {
                if(e is HttpFailure && e.status in listOf(400,401,403,404)){issue(e.message?:tr(R.string.poll_end));break}
                delay(maxOf(15_000L,NetworkPolicy.reconnect(failures++),(e as? HttpFailure)?.retryAfter ?: 0))
            }
        }
    }
    data?.let { j ->
        val state=j.getString("state");val route="/v1/commands/"+j.getString("commandId")
        j.optString("goal").takeIf { it.isNotBlank() }?.let { Text(it,style=MaterialTheme.typography.titleMedium) }
        Section(tr(R.string.job_status))
        Text(tr(R.string.job_reference,j.getString("deviceId").take(8),j.getString("commandId").take(8)),style=MaterialTheme.typography.labelMedium)
        Text(stateLabel(state)+" · "+tr(R.string.step_count,j.getInt("step")),color=stateColor(state))
        if (submittedId != j.getString("commandId") || j.optString("deviceId") != selected)
            Text(j.optString("result",j.optString("display_status",j.getString("summary"))))
        if(state=="PENDING_APPROVAL") j.optJSONObject("pendingApproval")?.let { p ->
            val expiry=java.time.Instant.parse(p.getString("expiresAt")).toEpochMilli()
            var valid by remember(p.getString("approvalId")) { mutableStateOf(System.currentTimeMillis()<expiry) }
            var deciding by remember(p.getString("approvalId")) {mutableStateOf(false)}
            LaunchedEffect(p.getString("approvalId"),visible) {
                if(visible){delay((expiry-System.currentTimeMillis()).coerceAtLeast(0));valid=false;rev++}
            }
            Text(p.getString("summary"),style=MaterialTheme.typography.titleMedium);Text(tr(R.string.expires,p.getString("expiresAt")))
            p.optString("button_label").takeIf{it.isNotBlank()}?.let{Text(tr(R.string.detected_button,it))}
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) { listOf("APPROVE" to tr(R.string.approve),"DENY" to tr(R.string.deny)).forEach { (v,label) ->
                Button(enabled=valid && !deciding,onClick={scope.action(::issue){
                    if(System.currentTimeMillis()>=expiry){valid=false;rev++;return@action}
                    deciding=true
                    try{api.controller(route+"/approvals/"+p.getString("approvalId"),
                        JSONObject().put("decision",v).put("observationId",p.getString("observationId")).put("actionDigest",p.getString("actionDigest")))}
                    finally{deciding=false;rev++}
                }}){Text(label)}
            } }
        }
        if(state=="PENDING_INPUT") j.optJSONObject("pendingQuestion")?.let { p ->
            Text(p.getString("prompt"));Field(tr(R.string.answer),answer,{answer=it})
            Button(enabled=answer.isNotBlank(),onClick={scope.action(::issue){api.controller(route+"/questions/"+p.getString("questionId"),JSONObject().put("answer",answer));answer="";rev++}}){Text(tr(R.string.send_answer))}
        }
        if(state !in finishedJobs)
            OutlinedButton(onClick={scope.action(::issue){api.controller(route+"/cancel",JSONObject());rev++}}){Text(tr(R.string.cancel_job))}
        TextButton(onClick={rev++}){Text(tr(R.string.refresh_status))}
        j.optJSONArray("history")?.let { history -> Panel { Timeline((0 until history.length()).map(history::getJSONObject)) } }
        DebugLogs(JSONObject().put("state",state).put("step",j.getInt("step")).put("commandId",j.getString("commandId")).toString(2))
    }
    if(info.isNotEmpty())Text(info,modifier=Modifier.fillMaxWidth())
    if(manage) RelayDashboard(api,"controller",visible)
    if(selected.isNotBlank()) {
        var confirming by remember(selected){mutableStateOf(false)}
        TextButton(onClick={confirming=true}){Text(tr(R.string.unpair))}
        if(confirming) AlertDialog(onDismissRequest={confirming=false},title={Text(tr(R.string.unpair_question))},
            confirmButton={TextButton(onClick={confirming=false;scope.action(::issue){api.controller("/v1/devices/"+selected,method="DELETE");refreshDevices()}}){Text(tr(R.string.remove))}},
            dismissButton={TextButton(onClick={confirming=false}){Text(tr(R.string.keep))}})
    }
}
