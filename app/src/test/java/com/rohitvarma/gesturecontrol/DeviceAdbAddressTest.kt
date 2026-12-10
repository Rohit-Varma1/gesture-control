package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceAdbAddressTest {
    @Test
    fun tailscaleAddressWinsOverWifiRegardlessOfEnumerationOrder() {
        assertEquals(
            "100.64.0.10",
            selectAdbHostAddress(
                listOf(
                    DeviceIpv4Address("wlan0", "192.168.50.117"),
                    DeviceIpv4Address("tun0", "100.64.0.10"),
                ),
            ),
        )
    }

    @Test
    fun wifiIsTheFallbackWhenTailscaleIsUnavailable() {
        assertEquals(
            "10.20.30.40",
            selectAdbHostAddress(
                listOf(
                    DeviceIpv4Address("rmnet_data0", "10.90.80.70"),
                    DeviceIpv4Address("wlan0", "10.20.30.40"),
                ),
            ),
        )
    }

    @Test
    fun tailscaleRangeBoundariesAreExact() {
        assertTrue(isTailscaleIpv4("100.64.0.1"))
        assertTrue(isTailscaleIpv4("100.127.255.254"))
        assertFalse(isTailscaleIpv4("100.63.255.255"))
        assertFalse(isTailscaleIpv4("100.128.0.1"))
    }

    @Test
    fun unusableAddressesAreIgnored() {
        assertNull(
            selectAdbHostAddress(
                listOf(
                    DeviceIpv4Address("lo", "127.0.0.1"),
                    DeviceIpv4Address("wlan0", "169.254.2.3"),
                    DeviceIpv4Address("tun0", "not-an-ip"),
                ),
            ),
        )
    }

    @Test
    fun onlyRealTcpPortsAreAccepted() {
        assertFalse(isValidTcpPort(-1))
        assertFalse(isValidTcpPort(0))
        assertTrue(isValidTcpPort(1))
        assertTrue(isValidTcpPort(65_535))
        assertFalse(isValidTcpPort(65_536))
    }
}
