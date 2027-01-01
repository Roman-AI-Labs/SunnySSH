package com.sunnyssh.app

import com.sunnyssh.app.api.TailscaleHttpServer
import com.sunnyssh.app.core.TailscaleAddress
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetAddress

class TailscaleAddressTest {
    @Test
    fun acceptsOnlyIpv4CgnatTailscaleRange() {
        val allowed = listOf("100.64.0.1", "100.100.1.1", "100.105.8.57", "100.127.255.254")
        for (ip in allowed) {
            assertTrue("$ip should be Tailscale", TailscaleAddress.isTailscale(InetAddress.getByName(ip)))
        }
        val rejected = listOf(
            "100.63.255.255", "100.128.0.1", "100.0.0.1", "192.168.1.68", "10.0.0.1",
            "127.0.0.1", "0.0.0.0", "172.16.0.1", "8.8.8.8", "::1", "fd7a:115c:a1e0::1"
        )
        for (ip in rejected) {
            assertFalse("$ip must not be accepted", TailscaleAddress.isTailscale(InetAddress.getByName(ip)))
        }
        assertFalse(TailscaleAddress.isTailscale(null))
    }

    @Test
    fun httpServerRefusesNonTailscaleBindAddressesBeforeOpeningSocket() {
        val addresses = listOf("0.0.0.0", "127.0.0.1", "192.168.1.68", "::1", "100.128.0.1")
        for (ip in addresses) {
            val server = TailscaleHttpServer(
                bindAddress = InetAddress.getByName(ip),
                port = 18787,
                handler = { throw AssertionError("handler must not be called") }
            )
            try {
                server.start()
                fail("Server must refuse to bind $ip")
            } catch (e: IllegalArgumentException) {
                assertTrue(e.message!!.contains("Refusing to bind"))
            }
        }
    }

}
