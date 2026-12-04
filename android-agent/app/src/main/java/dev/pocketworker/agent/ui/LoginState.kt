package dev.pocketworker.agent.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.pocketworker.agent.R
import dev.pocketworker.agent.tr
import dev.pocketworker.agent.core.network.LoginFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import dev.pocketworker.agent.core.network.LoginStage
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal class LoginState(private val saved: SavedStateHandle) : ViewModel() {
    var pending by mutableStateOf<String?>(null)
        private set
    var lastRole by mutableStateOf(saved.get<String>("login.role"))
        private set
    var message by mutableStateOf(if (lastRole != null) tr(R.string.login_interrupted) else "")
        private set
    var revision by mutableStateOf(0)
        private set
    private var attempt: Job? = null

    private val resumed = MutableStateFlow(false)

    fun setResumed(value: Boolean) { resumed.value = value }

    suspend fun awaitReturn() = withContext(Dispatchers.Main.immediate) {
        message = tr(R.string.auth_return_help)
        if (withTimeoutOrNull(120_000) { resumed.first { it } } != true) throw LoginFailure(LoginStage.RETURN_TIMEOUT)
        message = tr(R.string.auth_finishing)
    }

    init { saved.remove<String>("login.role") }

    fun start(role: String, authenticate: suspend () -> Unit) {
        if (pending != null) return
        pending = role
        lastRole = role
        saved["login.role"] = role
        message = tr(R.string.login_waiting)
        attempt = viewModelScope.launch {
            try {
                authenticate()
                message = tr(if (role == "plan") R.string.plan_connected else R.string.relay_signed)
            } catch (e: CancellationException) {
                message = tr(R.string.login_cancelled)
                throw e
            } catch (e: Exception) {
                message = if (e is LoginFailure) e.message else when (e.message) {
                    tr(R.string.login_cancelled), tr(R.string.login_timeout), tr(R.string.model_consent) -> e.message.orEmpty()
                    else -> tr(R.string.login_unverified)
                }
            } finally {
                pending = null
                saved.remove<String>("login.role")
                revision++
            }
        }
    }

    fun cancel() { attempt?.cancel() }
}
