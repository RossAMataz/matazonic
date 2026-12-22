package com.matazonic.remote

import org.junit.Assert.assertEquals
import org.junit.Test

class RemoteLogicTest {
    @Test fun tvAddress() {
        val tv = TvDevice("Living room", "192.168.3.182")
        assertEquals("http://192.168.3.182:8484", tv.base)
        assertEquals("192.168.3.182:8484", tv.key)
    }
    @Test fun customPort() = assertEquals("http://10.0.0.5:9000", TvDevice("TV", "10.0.0.5", 9000).base)
    @Test fun artLinksUseTheTv() = assertEquals("http://10.0.0.5:8484/art/abc", TvClient(TvDevice("TV", "10.0.0.5")).art("/art/abc"))
    @Test fun noArt() = assertEquals(null, TvClient(TvDevice("TV", "10.0.0.5")).art(""))
    @Test fun timeFormat() = assertEquals("4:05", fmt(245_000))
    @Test fun negativeTime() = assertEquals("0:00", fmt(-1))
}
