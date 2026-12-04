package dev.pocketworker.agent.core.network

import dev.pocketworker.agent.R
import dev.pocketworker.agent.tr
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

internal enum class LoginStage(val hint: Int) {
    CALLBACK(R.string.auth_callback_help), CONSENT(R.string.auth_consent_help), REGISTRATION(R.string.auth_registration_help),
    RETURN_TIMEOUT(R.string.auth_return_expired), DISCOVERY(R.string.auth_discovery_help),
    TOKEN_EXCHANGE(R.string.auth_exchange_help), TOKEN_RESPONSE(R.string.auth_response_help), IDENTITY_KEYS(R.string.auth_keys_help),
    ID_FORMAT(R.string.auth_identity_help), ID_SIGNATURE(R.string.auth_identity_help), ID_ISSUER(R.string.auth_identity_help),
    ID_AUDIENCE(R.string.auth_identity_help), ID_NONCE(R.string.auth_identity_help), ID_EXPIRED(R.string.auth_clock_help),
    ACCOUNT_CHANGED(R.string.auth_account_help), PLAN_SCOPE(R.string.auth_scope_help), STORAGE(R.string.auth_storage_help)
}

internal enum class LoginProblem(val hint: Int) {
    DNS(R.string.auth_dns_help), TLS(R.string.auth_tls_help), TIMEOUT(R.string.auth_timeout_help),
    CONNECT(R.string.auth_network_help), CONNECTION_LOST(R.string.auth_network_help), NON_JSON(R.string.auth_non_json_help),
    RESPONSE_TOO_LARGE(R.string.auth_response_help), ACCESS_TOKEN_MISSING(R.string.auth_response_help),
    TOKEN_TYPE(R.string.auth_response_help), INVALID_EXPIRY(R.string.auth_response_help),
    ID_TOKEN_MISSING(R.string.auth_identity_help), UNEXPECTED(R.string.auth_unexpected_help)
}

internal class LoginFailure(val stage: LoginStage, val http: Int? = null, providerCode: String? = null,
                            val problem: LoginProblem? = null) : Exception() {
    val safeCode = providerCode?.takeIf { it in allowed }
    val diagnostic = listOfNotNull(stage.name,http?.let { "HTTP "+it },safeCode,problem?.name).joinToString(" / ")
    override val message: String get() {
        val hint = when {
            problem != null -> problem.hint
            safeCode == "invalid_grant" -> R.string.auth_grant_help
            safeCode in setOf("invalid_client","unauthorized_client") -> R.string.auth_registration_help
            stage == LoginStage.TOKEN_EXCHANGE && http == 403 -> R.string.auth_refused_help
            http == 429 || (http != null && http in 500..599) -> R.string.auth_provider_busy
            else -> stage.hint
        }
        return tr(hint) + "\n" + diagnostic
    }

    companion object {
        val allowed = setOf("invalid_grant","invalid_client","unauthorized_client","access_denied","invalid_scope",
            "invalid_request","invalid_token","temporarily_unavailable","server_error","interaction_required","consent_required",
            "login_required","invalid_refresh_token","token_expired","refresh_token_expired","refresh_token_invalidated","refresh_token_reused",
            "subscription_sharing_user_not_eligible",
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
} catch (e: Exception) {
    val causes = generateSequence<Throwable>(e) { it.cause }.take(8).toList()
    val problem = when {
        causes.any { it is UnknownHostException } -> LoginProblem.DNS
        causes.any { it is SSLException || it is java.security.cert.CertificateException } -> LoginProblem.TLS
        causes.any { it is InterruptedIOException } -> LoginProblem.TIMEOUT
        causes.any { it is ConnectException || it is NoRouteToHostException } -> LoginProblem.CONNECT
        e is IOException -> LoginProblem.CONNECTION_LOST
        stage == LoginStage.TOKEN_EXCHANGE || stage == LoginStage.DISCOVERY -> LoginProblem.UNEXPECTED
        else -> null
    }
    throw LoginFailure(stage, problem = problem)
}
