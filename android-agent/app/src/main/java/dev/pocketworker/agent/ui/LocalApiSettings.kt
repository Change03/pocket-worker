package dev.pocketworker.agent.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.*
import androidx.compose.runtime.*
import dev.pocketworker.agent.R
import dev.pocketworker.agent.core.SecureStore
import dev.pocketworker.agent.tr

@Composable internal fun LocalApiSettings(store: SecureStore, running: Boolean) {
    var mode by remember { mutableStateOf(store.get("provider").takeIf { it == "gemini" } ?: "openai") }
    var model by remember(mode) { mutableStateOf(store.get("model." + mode)) }
    var key by remember(mode) { mutableStateOf(store.get("key." + mode)) }
    var saved by remember(mode) { mutableStateOf(false) }
    Text(tr(R.string.local_api_help))
    Row {
        listOf("openai" to R.string.provider_openai, "gemini" to R.string.provider_gemini).forEach { (id, label) ->
            FilterChip(selected=mode==id, onClick={mode=id}, label={ Text(tr(label)) })
        }
    }
    Field(tr(R.string.model_id),model,{model=it;saved=false})
    Field(tr(R.string.api_key),key,{key=it;saved=false},true)
    OutlinedButton(enabled=!running && model.isNotBlank() && key.isNotBlank(),onClick={
        store.putAll(mapOf("provider" to mode, "model."+mode to model.trim(), "key."+mode to key.trim())); saved=true
    }) { Text(tr(R.string.save_model)) }
    if (saved) Text(tr(R.string.model_saved))
}
