package dev.pocketworker.agent.core.network

import dev.pocketworker.agent.R
import dev.pocketworker.agent.tr
import kotlinx.coroutines.CancellationException

internal enum class LoginStage(val hint: Int) {
    CALLBACK(R.string.auth_callback_help), CONSENT(R.string.auth_consent_help), REGISTRATION(R.string.auth_registration_help),
    TOKEN_EXCHANGE(R.string.auth_exchange_help), IDENTITY_KEYS(R.string.auth_keys_help),
    ID_FORMAT(R.string.auth_identity_help), ID_SIGNATURE(R.string.auth_identity_help), ID_ISSUER(R.string.auth_identity_help),
    ID_AUDIENCE(R.string.auth_identity_help), ID_NONCE(R.string.auth_identity_help), ID_EXPIRED(R.string.auth_clock_help),
    ACCOUNT_CHANGED(R.string.auth_account_help), PLAN_SCOPE(R.string.auth_scope_help), STORAGE(R.string.auth_storage_help)
}

internal class LoginFailure(val stage: LoginStage, val http: Int? = null, providerCode: String? = null) : Exception() {
    val safeCode = providerCode?.takeIf { it in allowed }
    val diagnostic = listOfNotNull(stage.name,http?.let { "HTTP "+it },safeCode).joinToString(" / ")
    override val message: String get() = tr(if (safeCode=="invalid_grant") R.string.auth_grant_help else stage.hint) + "\n" + diagnostic

    companion object {
        val allowed = setOf("invalid_grant","invalid_client","unauthorized_client","access_denied","invalid_scope",
            "invalid_request","invalid_token","temporarily_unavailable","server_error","interaction_required","consent_required",
            "login_required","invalid_refresh_token","subscription_sharing_user_not_eligible",
            "chatpass_v2_scope_not_authorized","chatpass_v2_invalid_authorization_context")
    }
}

internal suspend fun <T> loginStep(stage: LoginStage, action: suspend () -> T): T = try {
    action()
} catch (e: CancellationException) {
    throw e
} catch (e: LoginFailure) {
    throw e
} catch (e: HttpFailure) {
    throw LoginFailure(stage,e.status,e.oauthError)
} catch (_: Exception) {
    throw LoginFailure(stage)
}
