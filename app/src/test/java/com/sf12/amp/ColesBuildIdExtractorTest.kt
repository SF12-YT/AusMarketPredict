package com.sf12.amp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ColesBuildIdExtractorTest {
    @Test
    fun extractsBuildIdFromNextData() {
        val html = """<script id="__NEXT_DATA__" type="application/json">{"props":{},"buildId":"20261224.1-abc123"}</script>"""
        assertEquals("20261224.1-abc123", ColesBuildIdExtractor.extract(html))
    }

    @Test
    fun extractsBuildIdFromStaticManifestPath() {
        val html = """<script src="/_next/static/20261224.1-abc123/_buildManifest.js"></script>"""
        assertEquals("20261224.1-abc123", ColesBuildIdExtractor.extract(html))
    }

    @Test
    fun extractsBuildIdFromNextDataRoute() {
        val html = """{"route":"/_next/data/20261224.1-abc123/en/search/products.json"}"""
        assertEquals("20261224.1-abc123", ColesBuildIdExtractor.extract(html))
    }

    @Test
    fun identifiesTrafficChallenge() {
        val html = """<html><title>Request unsuccessful</title>Incapsula incident ID</html>"""
        assertNull(ColesBuildIdExtractor.extract(html))
        assertTrue(ColesBuildIdExtractor.failureMessage(html).contains("traffic-security challenge"))
    }

    @Test
    fun identifiesVirtualQueuePage() {
        val html = """<html><body>You are in the virtual queue waiting room</body></html>"""
        assertNull(ColesBuildIdExtractor.extract(html))
        assertTrue(ColesBuildIdExtractor.failureMessage(html).contains("waiting-room"))
    }
}
