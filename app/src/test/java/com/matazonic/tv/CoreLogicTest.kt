package com.matazonic.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerAddressTest {
    @Test fun addsHttpWhenMissing() = assertEquals("http://192.168.1.20:4533", normalizeServer("192.168.1.20:4533"))
    @Test fun trimsSpacesAndTrailingSlash() = assertEquals("http://music.local/navidrome", normalizeServer("  http://music.local/navidrome/  "))
    @Test fun keepsHttps() = assertEquals("https://example.com", normalizeServer("https://example.com"))
    @Test fun tailscaleUsesHttps() = assertEquals("https://box.tail1234.ts.net/music", normalizeServer("http://box.tail1234.ts.net/music"))
    @Test fun tailscaleWithoutSchemeUsesHttps() = assertEquals("https://box.tail1234.ts.net", normalizeServer("box.tail1234.ts.net"))
}

class SubsonicTokenTest {
    // Example from the Subsonic API documentation.
    @Test fun matchesSubsonicSpec() = assertEquals("26719a1196d2a940705a59634eb18eab", subsonicToken("sesame", "c19b2d"))
    @Test fun saltChangesToken() = assertTrue(subsonicToken("pw", "a") != subsonicToken("pw", "b"))
}

class UpdaterVersionTest {
    @Test fun newerPatch() = assertTrue(Updater.isNewer("0.10.5", "0.10.4"))
    @Test fun numericNotAlphabetical() = assertTrue(Updater.isNewer("0.10.0", "0.9.0"))
    @Test fun sameIsNotNewer() = assertFalse(Updater.isNewer("v0.11.0", "0.11.0"))
    @Test fun olderIsNotNewer() = assertFalse(Updater.isNewer("0.8.0", "0.10.4"))
    @Test fun capitalVTag() = assertTrue(Updater.isNewer("V0.10.4", "0.10.3"))
    @Test fun shorterVersion() = assertTrue(Updater.isNewer("1.0", "0.99.9"))
}

class EqPresetsTest {
    @Test fun offIsNull() = assertNull(EqPresets.gain("Off", 1000))
    @Test fun unknownPresetIsNull() = assertNull(EqPresets.gain("Nope", 1000))
    @Test fun bassBoostLiftsLows() = assertEquals(6.0, EqPresets.gain("Bass boost", 60)!!, 0.001)
    @Test fun bassBoostLeavesHighsFlat() = assertEquals(0.0, EqPresets.gain("Bass boost", 14000)!!, 0.001)
    @Test fun clampsBelowRange() = assertEquals(6.0, EqPresets.gain("Bass boost", 20)!!, 0.001)
    @Test fun interpolatesBetweenPoints() {
        val g = EqPresets.gain("Bass boost", 120)!!
        assertTrue("between 4 and 6 dB, was $g", g in 4.0..6.0)
    }
    @Test fun everyPresetListed() = assertTrue(EqPresets.names.containsAll(listOf("Off", "Rock", "Vocal", "Loudness")))
}

class FormatTimeTest {
    @Test fun minutes() = assertEquals("3:07", formatTime(187_000))
    @Test fun hours() = assertEquals("1:02:03", formatTime(3_723_000))
    @Test fun negativeIsZero() = assertEquals("0:00", formatTime(-5))
}

class HandoffTest {
    private val now = 1798575655000L // 2026-12-29T20:20:55Z
    private fun q(by: String, changed: String = "2026-12-29T20:00:00.055001663Z", pos: Long = 60_000) =
        SharedQueue(listOf(song("a"), song("b")), 1, pos, by, changed)
    private fun song(id: String) = Song(id, id, "", "", null, 200, 1)
    @Test fun offersWhatThePhoneLeft() = assertTrue(Handoff.worthIt(q("MatazonicMobile"), "a", 0, now))
    @Test fun notItsOwn() = assertFalse(Handoff.worthIt(q("Matazonic"), "a", 0, now))
    @Test fun notTheSamePlace() = assertFalse(Handoff.worthIt(q("MatazonicMobile"), "b", 55_000, now))
    @Test fun sameSongFurtherOn() = assertTrue(Handoff.worthIt(q("MatazonicMobile"), "b", 5_000, now))
    @Test fun notFromAgesAgo() = assertFalse(Handoff.worthIt(q("MatazonicMobile", "2026-11-29T20:00:00Z"), "a", 0, now))
    @Test fun notWithoutADate() = assertFalse(Handoff.worthIt(q("MatazonicMobile", ""), "a", 0, now))
}
