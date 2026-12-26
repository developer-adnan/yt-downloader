package app.ytdownloader

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class LogicTest {
    private val id = "aqz-KE-bpKQ"

    @Test fun findsVideoInSharedText() {
        for (text in listOf("https://youtu.be/$id?si=abc", "Watch this https://www.youtube.com/watch?v=$id&t=5", "https://m.youtube.com/watch?app=desktop&v=$id",
            "https://youtube.com/shorts/$id?feature=share", "https://www.youtube.com/live/$id", "https://music.youtube.com/watch?v=$id&si=x"))
            assertEquals(text, id, Links.find(text)?.youtubeId)
        for (text in listOf(null, "", "hello", "https://youtube.com/playlist?list=PL123", "https://youtube.com/@channel", "https://example.com/watch?v=$id"))
            assertNull(text, Links.find(text)?.youtubeId)
    }

    @Test fun findsOtherSites() {
        for (url in listOf("https://www.instagram.com/reel/Chunk8-jurw/?igsh=x", "https://www.instagram.com/p/aye83DjauH/", "https://vt.tiktok.com/ZSabc12/",
            "https://www.tiktok.com/@scout2015/video/6718335390845095173?x=1", "https://fb.watch/abc-12/", "https://www.facebook.com/share/r/1AbCdEf/",
            "https://www.facebook.com/reel/1195289147628387", "https://www.facebook.com/watch/?v=647537299265662", "https://m.facebook.com/watch/?ref=x&v=1"))
            assertEquals(url, Links.find("Look: $url")?.url)
        for (url in listOf("https://www.instagram.com/nasa/", "https://www.facebook.com/", "https://www.tiktok.com/@nasa", "https://evil.com/fb.watch/abc", "https://notinstagram.com/reel/abc"))
            assertNull(url, Links.find(url))
    }

    @Test fun sitesForSavedChoices() {
        assertEquals(listOf("youtube", "facebook", "facebook", "tiktok", "instagram"), listOf("https://youtu.be/$id", "https://fb.watch/a1/",
            "https://m.facebook.com/reel/1", "https://vt.tiktok.com/a", "https://www.instagram.com/reel/tiktok").map { Links.find(it)!!.site })
    }

    @Test fun clocks() {
        assertEquals("1:35", clock(95)); assertEquals("1:02:05", clock(3725))
        assertEquals(95, parseClock("1:35")); assertEquals(3725, parseClock("1:02:05")); assertEquals(90, parseClock("90"))
        assertNull(parseClock("abc")); assertNull(parseClock("1:2:3:4"))
    }

    @Test fun progressCoversBothMp4Streams() {
        assertEquals(50, Engine.percent("PROG none  50.0%", true))
        assertEquals(45, Engine.percent("PROG avc1.64  50.0%", false))
        assertEquals(95, Engine.percent("PROG none  50.0%", false))
        assertNull(Engine.percent("PROG none N/A", true))
    }

    @Test fun options() {
        val mp3 = Engine.options(Download("1", "u", "t", true, 320, 30, 42), File("/x"))
        assertTrue(mp3.containsAll(listOf("320K", "*30-42", "/x/%(title).100B 320kbps 0.30-0.42.%(ext)s")))
        assertFalse(Engine.options(Download("1", "u", "t", false, 1080), File("/x")).contains("--download-sections"))
        assertEquals("25 MB", mp3Size(320, 634))
    }

    @Test fun readableErrors() {
        assertEquals("Video unavailable", DownloadService.explain("WARNING: x\nERROR: [youtube] $id: Video unavailable"))
        assertTrue(DownloadService.explain("ERROR: [youtube] $id: Sign in to confirm you’re not a bot. Use --cookies").startsWith("YouTube is asking"))
        assertTrue(DownloadService.explain("ERROR: [Instagram] abc: Instagram sent an empty media response").contains("needs a login"))
    }

    @Test fun statusFoldersFromWhateverWasPicked() {
        val base = "primary:Android/media/com.whatsapp.w4b/WhatsApp Business"
        fun find(root: String, app: WhatsApp = WhatsApp.BUSINESS, accounts: List<String> = emptyList()) = Statuses.statusFolders(app, root) { accounts }
        for (root in listOf(base, "primary:Android/media/com.whatsapp.w4b", "primary:Android/media", "$base/Media", "$base/Media/.Statuses"))
            assertEquals(root, listOf("$base/Media/.Statuses"), find(root))
        assertTrue("$base/accounts/1001/Media/.Statuses" in find(base, accounts = listOf("$base/accounts/1001")))
        assertEquals(listOf("primary:WhatsApp Business/Media/.Statuses"), find("primary:WhatsApp Business"))
        // The two apps' folder names start alike and must not be mixed up.
        assertTrue(find(base, WhatsApp.PERSONAL).isEmpty())
        assertTrue(find("primary:Android/media/com.whatsapp").isEmpty())
        assertTrue(find("primary:Download").isEmpty())
    }

    @Test fun newerVersions() {
        for ((a, b) in listOf("v1.2.0" to "1.1.0", "1.10.0" to "1.9.9", "2.0" to "1.9.9", "1.2.0.1" to "1.2.0")) {
            assertTrue(Updates.isNewer(a, b)); assertFalse(Updates.isNewer(b, a))
        }
        assertFalse(Updates.isNewer("v1.2.0", "1.2.0")); assertFalse(Updates.isNewer("1.2", "1.2.0")); assertFalse(Updates.isNewer("nightly", "1.2.0"))
    }
}
