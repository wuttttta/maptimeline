package io.github.wuttttta.maptimeline.data

import io.github.wuttttta.maptimeline.model.TimelineEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream

/**
 * site_fixture.enc was written by the website's own build_site.encrypt() (see make_site_fixture.py),
 * so passing here means the app opens what the live site serves.
 */
class SiteBundleTest {
    private val secret = "tést+key"
    private fun fixture(): ByteArray =
        javaClass.classLoader!!.getResourceAsStream("site_fixture.enc")!!.use { it.readBytes() }

    @Test
    fun pbkdf2MatchesPythonHashlib() {
        val salt = ByteArray(16) { it.toByte() }
        val key = SiteBundle.pbkdf2Sha256(secret.toByteArray(Charsets.UTF_8), salt, 1000, 32)
        assertEquals("0f7dd5292bb1db22e6073e4c6e35860dc5d035b96d94368f545f4ff85495b0d3",
            key.joinToString("") { "%02x".format(it) })
    }

    @Test
    fun wrongKeyIsReportedAsSuch() {
        try {
            SiteBundle.decrypt(fixture(), "nope")
            fail("expected WrongKeyException")
        } catch (_: SiteBundle.WrongKeyException) {
        }
    }

    @Test
    fun decryptsAndParsesTheSitesBundle() {
        val result = SiteBundle.parse(ByteArrayInputStream(SiteBundle.decrypt(fixture(), secret)))
        val e = result.entries
        assertEquals(4, e.size)
        assertTrue(result.warnings.any { it.contains("1 entr") })

        val v1 = e[0] as TimelineEntry.Visit
        assertEquals(1556697600123L, v1.startMs)
        assertEquals("Named Place", v1.name)   // the file's own name beats the cache
        assertEquals("Via Roma 1", v1.address)
        assertEquals(45.5, v1.lat, 1e-9)

        val a1 = e[1] as TimelineEntry.Activity
        assertEquals(1556701200123L, a1.startMs) // 6 fraction digits must not shift the time
        assertEquals("WALKING", a1.activityType)
        assertEquals(1500.0, a1.distanceMeters!!, 0.0)
        assertEquals(3, a1.path.size)            // the malformed point is dropped

        val v2 = e[2] as TimelineEntry.Visit
        assertEquals(1556704800000L, v2.startMs)  // +02:00 offset honoured
        assertEquals("Cafe Test", v2.name)        // name filled from the bundled place cache
        assertEquals("1 Test St", v2.address)

        val a2 = e[3] as TimelineEntry.Activity
        assertEquals(1556708400000L, a2.startMs)  // pre-2022 startTimestampMs
        assertEquals("IN_BUS", a2.activityType)
        assertNull(a2.distanceMeters)
        assertEquals(2, a2.path.size)             // start/end fallback line
    }

    @Test
    fun parsesKeyOrLink() {
        assertEquals(SiteBundle.Target("${SiteBundle.DEFAULT_SITE}/data.enc", "abc"), SiteBundle.parseInput("  abc "))
        assertEquals(
            SiteBundle.Target("https://example.org/sub/data.enc", secret),
            SiteBundle.parseInput("https://example.org/sub/index.html?x=1#t%C3%A9st+key"),
        )
        assertNull(SiteBundle.parseInput("https://example.org/"))
        assertNull(SiteBundle.parseInput("   "))
    }
}
