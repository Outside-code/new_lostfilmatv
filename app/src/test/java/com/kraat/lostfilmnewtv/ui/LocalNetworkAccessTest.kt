package com.kraat.lostfilmnewtv.ui

import java.net.InetAddress
import java.net.UnknownHostException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalNetworkAccessTest {
    @Test
    fun serverOnTvOrPublicVpsDoesNotRequestLanAccess() {
        for (host in listOf("127.0.0.1", "localhost", "[::1]", "203.0.113.1", "[2001:db8::1]")) {
            assertFalse(host, isLanServer("http://$host:8090"))
        }
        assertFalse(isLanServer("https://server.example") { arrayOf(InetAddress.getByName("203.0.113.1")) })
    }

    @Test
    fun privateServersAndLocalNamesRequirePermission() {
        for (host in listOf("192.168.1.1", "172.20.1.2", "10.0.0.1", "169.254.1.1", "[fd00::1]", "[fe80::1]")) {
            assertTrue(host, isLanServer("http://$host:8090"))
        }
        assertTrue(isLanServer("http://tv.local:8090") { error("Do not resolve .local before permission") })
        assertTrue(isLanServer("https://server.example/path") { arrayOf(InetAddress.getByName("10.0.0.3")) })
    }

    @Test
    fun invalidAddressOrDnsFailureDoesNotTriggerPermissionDialog() {
        assertFalse(isLanServer("invalid"))
        assertFalse(isLanServer("https://unavailable.example") { throw UnknownHostException() })
    }
}
