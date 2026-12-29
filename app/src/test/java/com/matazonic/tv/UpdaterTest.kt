package com.matazonic.tv

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdaterTest {
    private fun release(vararg names: String) = JSONObject(names.joinToString(",", """{"assets":[""", "]}") { """{"name":"$it","browser_download_url":"https://x/$it"}""" })
    @Test fun findsTheTvAppWhateverTheOrder() {
        assertEquals("https://x/Matazonic.apk", tvApk(release("Matazonic.apk", "MatazonicRemote.apk", "MatazonicWatch.apk", "SHA256SUMS.txt")))
        assertEquals("https://x/Matazonic.apk", tvApk(release("SHA256SUMS.txt", "MatazonicWatch.apk", "MatazonicRemote.apk", "Matazonic.apk")))
    }
    @Test fun neverOffersTheOtherApps() { assertNull(tvApk(release("MatazonicRemote.apk", "MatazonicWatch.apk"))); assertNull(tvApk(release())); assertNull(tvApk(JSONObject())) }
}
