package com.matazonic.tv

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Base64

class BookAuthTest {
    private fun user(s: String) = BookAuth.passes(JSONObject(s))
    @Test fun newServersGiveAPassAndAKey() {
        assertEquals("a" to "r", user("""{"accessToken":"a","refreshToken":"r"}"""))
        assertEquals("a" to "r", user("""{"token":"old","accessToken":"a","refreshToken":"r"}"""))
    }
    @Test fun olderServersGiveOneThatLasts() = assertEquals("old" to "", user("""{"token":"old"}"""))
    @Test fun nothingUsable() { assertNull(user("{}")); assertNull(user("""{"token":null}""")) }
    @Test fun knowsWhenAPassRunsOut() {
        val body = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"userId":"x","exp":1700000000}""".toByteArray())
        assertEquals(1_700_000_000_000, BookAuth.runsOut("h.$body.s")); assertEquals(Long.MAX_VALUE, BookAuth.runsOut("old-style"))
    }
}
