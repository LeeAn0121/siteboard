package com.jongwook.siteboard

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WebReleaseTest {
    @Test fun bundledScreensAreCompatible() {
        val release = Regex("""<meta name="siteboard-release" content="web-(\d+)">""")
        val versions = listOf("index", "forms").map { page ->
            val published = File("../web/$page.html").readText()
            val bundled = File("build/generated/siteboardAssets/web/$page.html")
            assertTrue(bundled.length() in 1L..(512L * 1024L))
            assertEquals(published, bundled.readText())
            assertTrue(published.trimEnd().endsWith("</html>"))
            assertTrue(published.contains("""<meta name="siteboard-api" content="1">"""))
            val marker = if (page == "index") """<meta name="workspace-version" content="2">"""
                else """<meta name="siteboard-page" content="forms">"""
            assertTrue(published.contains(marker))
            requireNotNull(release.find(published)).groupValues[1].toInt()
        }
        assertEquals(versions.first(), versions.last())
    }
}
