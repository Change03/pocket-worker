package dev.pocketworker.agent.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import dev.pocketworker.agent.R
import dev.pocketworker.agent.tr
import dev.pocketworker.agent.core.network.HttpFailure
import dev.pocketworker.agent.core.network.RelayApi
import dev.pocketworker.agent.core.network.WorkerInvite
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable internal fun InviteScanner(api: RelayApi,enabled: Boolean,connected: ()->Unit) {
    val scope=rememberCoroutineScope()
    var busy by remember {mutableStateOf(false)}
    var error by remember {mutableStateOf("")}
    var replace by remember {mutableStateOf<WorkerInvite?>(null)}
    fun enroll(invite: WorkerInvite) {
        if(busy || !enabled) return
        busy=true;error=""
        scope.launch {
            try { api.enroll(invite); connected() }
            catch(e:CancellationException){throw e}
            catch(e:Exception){error=tr(if(e is HttpFailure && e.status==410) R.string.invite_expired else R.string.connection_network)}
            finally {busy=false}
        }
    }
    val scanner=rememberLauncherForActivityResult(ScanContract()){ result->
        result.contents?.let { raw ->
            val invite=runCatching { WorkerInvite.parse(raw) }.getOrNull()
            if(invite==null)error=tr(R.string.invite_invalid)
            else if(api.store.get("relay.worker").isNotEmpty() || (api.store.get("relay.controller").isNotEmpty() && api.base!=invite.origin)) replace=invite
            else enroll(invite)
        }
    }
    OutlinedButton(enabled=enabled && !busy,onClick={scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
        .setPrompt(tr(R.string.worker_scan_hint)).setBeepEnabled(false))}) {Text(tr(R.string.scan_controller))}
    if(busy) LinearProgressIndicator()
    if(error.isNotEmpty()) Text(error,color=MaterialTheme.colorScheme.error)
    replace?.let { invite -> AlertDialog(onDismissRequest={replace=null},title={Text(tr(R.string.replace_pair_title))},text={Text(invite.origin)},
        confirmButton={TextButton(onClick={replace=null;enroll(invite)}){Text(tr(R.string.pair_device))}},
        dismissButton={TextButton(onClick={replace=null}){Text(tr(R.string.keep))}}) }
}
