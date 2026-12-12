package dev.pocketworker.agent.core.network

import dev.pocketworker.agent.R
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

internal enum class RelayIssue(val description: Int) {
    OFFLINE(R.string.relay_offline), DNS(R.string.relay_dns), TLS(R.string.connection_tls),
    TIMEOUT(R.string.relay_timeout), THROTTLED(R.string.relay_throttled), INTERRUPTED(R.string.relay_interrupted),
    REFRESH(R.string.relay_refresh), REPAIR(R.string.relay_repair), DENIED(R.string.relay_denied),
    REPLACED(R.string.relay_replaced), ADDRESS(R.string.relay_upgrade_error)
}

internal class RelayStopped(val issue: RelayIssue) : IOException(issue.name)
internal class SocketClosed(val code: Int, val reason: String) : IOException("close=$code reason=$reason")

internal object RelayDiagnostics {
    private val credential = Regex("""(?i)\b(?:bearer|authorization|cookie|set-cookie|(?:access[_-]?|refresh[_-]?|delegate[_-]?)token|secret|password|ticket|verifier|pairing[_-]?code)\b.*""")
    private val opaque = Regex("""[A-Za-z0-9_+/=-]{24,}|\b\d{6}\b|[\w.+-]+@[\w.-]+""")
    private val links = Regex("""(?i)(?:https?|wss?)://\S+|[?#]\S*""")
    private val controls = Regex("""[\p{Cc}\p{Cf}\p{Zl}\p{Zp}]+""")

    fun clean(value: String, token: String = ""): String {
        val safe = if (token.isEmpty()) value else value.replace(token, "[…]")
        return safe.replace(controls, " ").replace(credential, "[…]").replace(links, "[…]")
            .replace(opaque, "[…]").trim().take(180)
    }

    fun describe(error: Throwable, token: String = ""): String =
        generateSequence(error) { it.cause }.take(3).joinToString(" ← ") {
            val message = clean(it.message.orEmpty(), token)
            val type = when (it) {
                is SocketClosed -> "WS"
                is HttpFailure -> "HTTP " + it.status
                else -> it.javaClass.simpleName
            }
            if (message.isEmpty() || message == type) type else "$type $message"
        }

    fun transient(error: IOException) = when (error) {
        is UnknownHostException -> RelayIssue.DNS
        is SSLException -> RelayIssue.TLS
        is SocketTimeoutException -> RelayIssue.TIMEOUT
        is HttpFailure -> if (error.status == 429) RelayIssue.THROTTLED else RelayIssue.INTERRUPTED
        else -> RelayIssue.INTERRUPTED
    }
}
