package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VpnSwitchTest {
    private val adGuard = VpnApp.ADGUARD.packageName
    private val tailscale = VpnApp.TAILSCALE.packageName

    @Test
    fun tailscaleOnWithAdGuardInstalledButIdleNeedsNoAdGuardCommand() {
        // Case: AdGuard installed, no VPN up, no automation password set.
        assertFalse(VpnSwitch.adGuardMustStop(VpnApp.TAILSCALE, on = true, adGuardInstalled = true, vpnOwner = null))
    }

    @Test
    fun tailscaleOnWhileAdGuardHoldsTheVpnStopsAdGuardFirst() {
        assertTrue(VpnSwitch.adGuardMustStop(VpnApp.TAILSCALE, on = true, adGuardInstalled = true, vpnOwner = adGuard))
    }

    @Test
    fun aVpnWithNoNamedOwnerIsNotTakenForAdGuards() {
        // It may be OpenVPN's: the password is asked for only when AdGuard is named as the owner.
        assertFalse(VpnSwitch.adGuardMustStop(VpnApp.TAILSCALE, on = true, adGuardInstalled = true, vpnOwner = null))
    }

    @Test
    fun anotherAppsVpnOrNoAdGuardNeedsNoAdGuardCommand() {
        assertFalse(VpnSwitch.adGuardMustStop(VpnApp.TAILSCALE, on = true, adGuardInstalled = true, vpnOwner = "net.openvpn.openvpn"))
        assertFalse(VpnSwitch.adGuardMustStop(VpnApp.TAILSCALE, on = true, adGuardInstalled = false, vpnOwner = null))
        assertFalse(VpnSwitch.adGuardMustStop(VpnApp.TAILSCALE, on = false, adGuardInstalled = true, vpnOwner = tailscale))
    }

    @Test
    fun adGuardsOwnTileAlwaysNeedsIt() {
        assertTrue(VpnSwitch.adGuardMustStop(VpnApp.ADGUARD, on = true, adGuardInstalled = true, vpnOwner = null))
        assertTrue(VpnSwitch.adGuardMustStop(VpnApp.ADGUARD, on = false, adGuardInstalled = true, vpnOwner = adGuard))
    }
}
