package dev.pocketworker.agent

import dev.pocketworker.agent.core.accessibility.NamedApps
import org.junit.Assert.*
import org.junit.Test

class NamedAppsTest {
    private val apps = mapOf("com.nhn.android.search" to "NAVER", "com.nhn.android.blog" to "Naver Blog", "com.kakao.talk" to "KakaoTalk")
    @Test fun matchesOnlyInstalledAppsByNameOrAlias() {
        assertEquals(setOf("com.nhn.android.search"), NamedApps.match("네이버로 검색해서 블로그 작성해줘", apps))
        assertEquals(setOf("com.nhn.android.search"), NamedApps.match("네이버 열어줘", apps))
        assertEquals(setOf("com.nhn.android.blog"), NamedApps.match("Open Naver Blog", apps))
        assertEquals(setOf("com.nhn.android.blog"), NamedApps.match("네이버블로그 열어줘",apps))
        assertTrue(NamedApps.match("쿠팡 열어줘",apps).isEmpty())
        assertTrue(NamedApps.match("open SuperNaver",apps).isEmpty())
    }
    @Test fun resolvesAmbiguityFromOwnersReply() {
        val twins=mapOf("app.notes.one" to "Notes", "app.notes.two" to "Notes")
        assertTrue(NamedApps.match("open Notes",twins).isEmpty())
        assertEquals(setOf("app.notes.two"),NamedApps.match("app.notes.two",twins))
    }
    @Test fun recognizesAnExplicitFollowUp() {
        assertEquals(setOf("com.nhn.android.search"),NamedApps.match("거기서 검색해 줘",apps,"com.nhn.android.search"))
        assertTrue(NamedApps.match("Open another app",apps,"com.nhn.android.search").isEmpty())
    }
}
