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
    @Test fun onlyExplicitLaunchCommandsSkipPlanning() {
        val naver=apps.filterKeys { it == "com.nhn.android.search" }
        for (text in listOf("네이버 열어줘", "네이버를 열어 주세요!", "네이버 앱 실행해줘", "Please open NAVER.", "Launch Naver app"))
            assertEquals(text,"com.nhn.android.search",NamedApps.launchOnlyPackage(text,naver))
        for (text in listOf("네이버에서 검색 후 네이버 열어줘", "네이버 열어줘 그리고 결제해줘", "open Naver and publish", "네이버 열지 마", "Open Maps"))
            assertNull(text,NamedApps.launchOnlyPackage(text,naver))
        assertNull(NamedApps.launchOnlyPackage("네이버 열어줘",emptyMap()))
        assertNull(NamedApps.launchOnlyPackage("네이버 열어줘",naver + ("another.app" to "네이버")))
    }

    @Test fun resolvesAmbiguityFromOwnersReply() {
        val twins=mapOf("app.notes.one" to "Notes", "app.notes.two" to "Notes")
        assertTrue(NamedApps.match("open Notes",twins).isEmpty())
        assertEquals(setOf("app.notes.two"),NamedApps.match("app.notes.two",twins))
    }
    @Test fun switchingUsesOneExactInstalledName() {
        assertEquals("com.nhn.android.blog", NamedApps.resolveExact(" 네이버 블로그 ", apps))
        assertEquals("com.nhn.android.search", NamedApps.resolveExact("naver", apps))
        assertNull(NamedApps.resolveExact("open Naver", apps))
        assertNull(NamedApps.resolveExact("Notes", mapOf("one" to "Notes", "two" to "Notes")))
        assertNull(NamedApps.resolveExact("Settings", apps))
        assertEquals(listOf("one","two"),NamedApps.chooser(mapOf("one" to "Notes","two" to "Notes")))
        assertTrue(NamedApps.chooser(apps).contains("Naver Blog"))
    }
    @Test fun recognizesAnExplicitFollowUp() {
        assertEquals(setOf("com.nhn.android.search"),NamedApps.match("거기서 검색해 줘",apps,"com.nhn.android.search"))
        assertTrue(NamedApps.match("Open another app",apps,"com.nhn.android.search").isEmpty())
    }
}
