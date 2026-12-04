package dev.pocketworker.agent.ui

import dev.pocketworker.agent.R
import dev.pocketworker.agent.tr
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import dev.pocketworker.agent.AppLanguage
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dev.pocketworker.agent.BuildConfig
import dev.pocketworker.agent.core.SecureStore
import dev.pocketworker.agent.core.accessibility.AgentAccessibilityService
import dev.pocketworker.agent.core.network.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var foreground by mutableStateOf(false)
    private var enabled by mutableStateOf(false)
    var batteryExempt by mutableStateOf(false)
        private set
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = SecureStore(this)
        val api = RelayApi(store)
        if (api.base.isEmpty() && BuildConfig.DEFAULT_RELAY_ORIGIN.isNotEmpty()) api.configure(BuildConfig.DEFAULT_RELAY_ORIGIN)
        if (intent.getBooleanExtra("controller",false)) store.put("role","controller")
        intent.getStringExtra("job")?.let { store.put("relay.job",it) }
        setContent {
            var role by remember { mutableStateOf(store.get("role","worker")) }
            var origin by remember { mutableStateOf(api.base) }
            var base by remember { mutableStateOf(origin) }
            var message by remember { mutableStateOf("") }
            val worker by WorkerForegroundService.running.collectAsState()
            val watch by ControllerWatchService.active.collectAsState()
            var settings by remember { mutableStateOf(false) }
            MaterialTheme(colorScheme = if(isSystemInDarkTheme())darkColorScheme(primary=Color(0xFF9ED6BD),background=Color(0xFF101B18))
                else lightColorScheme(primary=Color(0xFF176956),secondary=Color(0xFF385D50),background=Color(0xFFF5F7F1))) {
                Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background) {
                    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding()
                        .verticalScroll(rememberScrollState()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        Text(tr(R.string.app_name),style=MaterialTheme.typography.headlineLarge)
                        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            listOf("system" to R.string.system,"en" to R.string.english,"ko" to R.string.korean).forEach { (lang,label) ->
                                FilterChip(selected=AppLanguage.choice()==lang,onClick={
                                    AppLanguage.select(this@MainActivity,lang)
                                    if(android.os.Build.VERSION.SDK_INT<33) recreate()
                                },label={Text(tr(label))})
                            }
                        }
                        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            listOf("worker" to tr(R.string.role_worker), "controller" to tr(R.string.role_controller)).forEach { (value,title) ->
                                FilterChip(selected=role==value,onClick={ role=value;store.put("role",value);message="" },label={Text(title)})
                            }
                        }
                        TextButton(onClick={settings=!settings}) { Text(tr(R.string.setup_details)) }
                        if (settings || origin.isEmpty()) {
                        if (origin.isEmpty() || base != origin) Text(tr(R.string.relay_hint))
                        Field(tr(R.string.relay_address),base,{base=it})
                        if (base != origin) OutlinedButton(onClick={
                            runCatching { api.configure(base);origin=api.base;base=origin;message=tr(R.string.address_saved) }
                                .onFailure { message=tr(R.string.invalid_address) }
                        }, enabled=!worker && !watch) { Text(tr(R.string.save_address)) }
                        if (message.isNotEmpty()) Text(message)
                        }
                        HorizontalDivider()
                        key(origin) {
                            if (role=="worker") WorkerScreen(this@MainActivity,api,enabled,foreground)
                            else ControllerScreen(this@MainActivity,api,foreground)
                        }
                    }
                }
            }
        }
    }
    override fun onStart() { super.onStart(); foreground=true }
    override fun onStop() { foreground=false;super.onStop() }
    override fun onResume() {
        super.onResume()
        batteryExempt=getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        val name = ComponentName(this,AgentAccessibilityService::class.java)
        enabled=getSystemService(AccessibilityManager::class.java).getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { ComponentName.unflattenFromString(it.id)==name }
    }
}

@Composable internal fun Field(label: String, value: String, change: (String)->Unit, secret: Boolean=false) {
    OutlinedTextField(value=value,onValueChange=change,label={Text(label)},modifier=Modifier.fillMaxWidth(),singleLine=true,
        visualTransformation=if(secret) PasswordVisualTransformation() else VisualTransformation.None)
}
@Composable internal fun Section(title:String) { Text(title,style=MaterialTheme.typography.titleLarge) }
internal fun CoroutineScope.action(error: (String)->Unit, block:suspend ()->Unit) = launch {
    try { block() } catch (e: CancellationException) { throw e } catch(e:Exception) { error(e.message?.take(180) ?: tr(R.string.generic_error)) }
}
internal fun Context.toggleService(cls: Class<*>,on:Boolean) {
    val intent=Intent(this,cls)
    if (on) startForegroundService(intent) else stopService(intent)
}
