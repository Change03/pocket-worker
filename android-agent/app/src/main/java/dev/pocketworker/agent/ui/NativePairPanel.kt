package dev.pocketworker.agent.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import dev.pocketworker.agent.R
import dev.pocketworker.agent.core.network.HttpFailure
import dev.pocketworker.agent.core.network.RelayApi
import dev.pocketworker.agent.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable internal fun NativePairPanel(api: RelayApi, visible: Boolean, connected: () -> Unit) {
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    var digits by rememberSaveable { mutableStateOf("") }
    var pending by remember { mutableStateOf(api.pendingNativePair()?.takeIf { it.has("phrase") }) }
    var submitting by remember { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    val onConnected by rememberUpdatedState(connected)

    fun failure(e: Exception, handle: String? = null) {
        if (handle!=null && pending?.optString("handle")!=handle) return
        message = when {
            e is HttpFailure && e.status in setOf(404,409,410) -> {
                api.forgetNativePair(handle); pending=null; digits=""; tr(R.string.native_code_gone)
            }
            e is HttpFailure && e.status == 429 -> tr(R.string.native_rate_limit)
            e is IllegalArgumentException -> tr(R.string.native_code_invalid)
            else -> tr(R.string.native_network_error)
        }
    }
    fun start(value: String) {
        if (submitting || pending != null) return
        submitting=true; message=""; keyboard?.hide()
        scope.launch {
            try { pending=api.startNativePair(value) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { failure(e) }
            finally { submitting=false }
        }
    }

    val scanner = rememberLauncherForActivityResult(ScanContract()) { it.contents?.let(::start) }
    val invite = pending
    LaunchedEffect(invite?.optString("handle"),visible,refresh) {
        if (!visible || invite==null) return@LaunchedEffect
        val handle=invite.getString("handle")
        var interval=10_000L
        while (pending?.optString("handle")==handle) {
            try {
                if (api.finishNativePair(invite)) { pending=null; onConnected(); return@LaunchedEffect }
                message=""; interval=10_000L
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                failure(e,handle)
                if (pending==null) return@LaunchedEffect
                interval = if (e is HttpFailure && e.status==429) maxOf(60_000L,e.retryAfter) else (interval*2).coerceAtMost(60_000L)
            }
            delay(interval)
        }
    }
    Panel {
        Text(tr(if(invite==null) R.string.controller_connect else R.string.native_wait_title),
            style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
        if (invite==null) {
            Text(tr(R.string.native_pair_intro))
            OutlinedTextField(value=digits,onValueChange={digits=it.filter { c -> c in '0'..'9' }.take(6)},
                modifier=Modifier.fillMaxWidth(),label={Text(tr(R.string.native_code_label))},
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),singleLine=true)
            Button(onClick={start(digits)},enabled=api.base.isNotEmpty() && digits.length==6 && !submitting,
                modifier=Modifier.fillMaxWidth()){Text(tr(R.string.use_worker_code))}
            OutlinedButton(onClick={scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                .setPrompt(tr(R.string.scan_prompt)).setBeepEnabled(false))},enabled=!submitting,
                modifier=Modifier.fillMaxWidth()){Text(tr(R.string.scan_qr))}
            if(submitting) LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            Text(invite.getString("name"),style=MaterialTheme.typography.labelLarge)
            Text(invite.getString("phrase"),style=MaterialTheme.typography.headlineMedium,fontFamily=FontFamily.Monospace)
            Text(tr(R.string.native_compare))
            TextButton(onClick={refresh++}){Text(tr(R.string.refresh_status))}
            TextButton(onClick={api.forgetNativePair(invite.getString("handle"));pending=null;digits="";message=""}){Text(tr(R.string.native_change_code))}
        }
        if(message.isNotBlank()) Text(message,color=MaterialTheme.colorScheme.error)
    }
}
