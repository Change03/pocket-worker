package dev.pocketworker.agent.core.network

import okhttp3.HttpUrl.Companion.toHttpUrl

internal object RelayAddress {
    fun origin(value: String): String {
        val text=value.trim()
        require(text.isNotEmpty() && text.none { it.isWhitespace() || it=='\\' })
        val url=(if (text.contains("://")) text else "https://"+text).toHttpUrl()
        require(url.isHttps && url.username.isEmpty() && url.password.isEmpty() && url.query==null && url.fragment==null &&
            url.encodedPath.all { it=='/' } && (url.host.contains('.') || url.host.contains(':')))
        return url.newBuilder().encodedPath("/").build().toString().trimEnd('/')
    }
}

internal data class WorkerInvite(val origin: String,val ticket: String) {
    companion object {
        fun parse(value: String): WorkerInvite {
            val uri=java.net.URI(value)
            require(uri.scheme=="pocketworker" && uri.rawAuthority=="enroll" && uri.rawPath.isEmpty())
            val values=uri.rawQuery.split('&').map { it.substringBefore('=') to java.net.URLDecoder.decode(it.substringAfter('='),"UTF-8") }
            require(values.size==2 && values.single { it.first=="v" }.second=="1")
            val origin=RelayAddress.origin(values.single { it.first=="relay_url" }.second)
            val ticket=Regex("ticket=([0-9]{6}\\.[A-Za-z0-9_-]{43})").matchEntire(uri.rawFragment.orEmpty())!!.groupValues[1]
            return WorkerInvite(origin,ticket)
        }
    }
}
