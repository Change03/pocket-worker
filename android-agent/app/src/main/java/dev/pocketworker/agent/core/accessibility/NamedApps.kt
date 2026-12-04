package dev.pocketworker.agent.core.accessibility

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import java.text.Normalizer
import java.util.Locale

internal object NamedApps {
    val aliases = mapOf(
        "com.nhn.android.search" to listOf("네이버", "Naver"),
        "com.nhn.android.blog" to listOf("네이버 블로그", "Naver Blog"),
        "com.coupang.mobile" to listOf("쿠팡", "Coupang"),
        "com.kakao.talk" to listOf("카카오톡", "카톡", "KakaoTalk", "Kakao Talk")
    )
    private val continuation = Regex("""거기[서에]?|그\s*앱|이어서|방금\s*(열|쓰|사용)|\b(there|same app|that app|continue in it)\b""", RegexOption.IGNORE_CASE)
    private val particles = listOf("에서", "으로", "로", "을", "를", "에", "앱", "열어", "켜줘", "실행")
    private fun normalized(value: String) = Normalizer.normalize(value, Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()

    fun installed(context: Context): Map<String, String> {
        val pm = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val homes = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .map { it.activityInfo.packageName }.toSet()
        return pm.queryIntentActivities(launcher, 0).filter {
            val info = it.activityInfo
            info.exported && info.packageName != context.packageName && info.packageName !in homes &&
                (info.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM == 0 || info.packageName in aliases)
        }.associate { it.activityInfo.packageName to it.loadLabel(pm).toString().take(80) }
    }

    fun match(text: String, apps: Map<String, String>, previous: String? = null): Set<String> {
        val words = normalized(text)
        data class Mention(val pkg: String, val range: IntRange)
        val mentions = mutableListOf<Mention>()
        for ((pkg, label) in apps) {
            for (name in (aliases[pkg].orEmpty() + label + pkg).map(::normalized).filter(String::isNotEmpty).distinct()) {
                val pattern = Regex(Regex.escape(name).replace(" ", """\E\s*\Q"""))
                for (m in pattern.findAll(words)) {
                    val before = words.getOrNull(m.range.first - 1)
                    val after = words.substring(m.range.last + 1)
                    val suffix = after.firstOrNull()
                    if (before?.isLetterOrDigit() == true) continue
                    if (suffix?.isLetterOrDigit() == true && particles.none(after::startsWith)) continue
                    mentions += Mention(pkg, m.range)
                }
            }
        }
        val best = mentions.filter { item -> mentions.none { other ->
            other.range != item.range && other.range.first <= item.range.first && other.range.last >= item.range.last
        } }
        if (best.groupBy { it.range }.any { (_, values) -> values.map { it.pkg }.distinct().size > 1 }) return emptySet()
        val matches = best.map { it.pkg }.toSet()
        return if (matches.isEmpty() && previous in apps && continuation.containsMatchIn(words)) setOf(previous!!) else matches
    }
}
