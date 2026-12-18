package io.github.jimenezgarciaca.nav4android.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalNetworkUtilTest {

    @Test
    fun privateAndLoopbackAddressesAreLocal() {
        listOf(
            "http://192.168.1.10:4533",
            "http://10.0.0.5",
            "https://172.16.3.4/navidrome",
            "http://127.0.0.1:4533",
            "http://169.254.10.20",
            "http://100.101.102.103:4533",
            "http://[fd12:3456::1]:4533",
            "http://[fe80::1]",
            "http://localhost:4533",
        ).forEach { assertTrue(it, LocalNetworkUtil.isLocalUrl(it)) }
    }

    @Test
    fun localHostNamesAreLocal() {
        listOf(
            "http://navidrome:4533",
            "http://nas.local:4533",
            "http://music.home.arpa",
            "http://server.lan",
        ).forEach { assertTrue(it, LocalNetworkUtil.isLocalUrl(it)) }
    }

    @Test
    fun publicAddressesAreNotLocal() {
        listOf(
            "https://music.example.com",
            "https://8.8.8.8",
            "http://172.32.0.1",
            "http://100.128.0.1",
            "http://[2001:db8::1]",
            "",
            null,
            "no es una url",
        ).forEach { assertFalse(it.toString(), LocalNetworkUtil.isLocalUrl(it)) }
    }
}
