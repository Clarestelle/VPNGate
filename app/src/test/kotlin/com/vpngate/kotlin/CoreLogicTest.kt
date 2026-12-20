package com.vpngate.kotlin

import com.vpngate.kotlin.data.model.OpenVpnSummary
import com.vpngate.kotlin.data.model.VpnProtocol
import com.vpngate.kotlin.data.model.VpnServer
import com.vpngate.kotlin.vpn.ProtocolAutoSelector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreLogicTest {

    private fun server(
        uptimeMs: Long = 0,
        sessions: Int = 0,
        pingMs: Int? = null,
        speedBps: Long = 0,
        score: Long = 0,
        proto: String = "UDP",
        port: Int? = 1194
    ) = VpnServer(
        id = "test-1.2.3.4-$proto-$port",
        hostName = "test",
        ip = "1.2.3.4",
        score = score,
        pingMs = pingMs,
        speedBps = speedBps,
        countryLong = "Japan",
        countryShort = "JP",
        numVpnSessions = sessions,
        uptimeMs = uptimeMs,
        totalUsers = 0,
        totalTrafficBytes = 0,
        logType = "2weeks",
        operator = "Volunteer",
        message = "",
        openVpnConfigBase64 = "",
        decodedOvpnConfig = "",
        summary = OpenVpnSummary(proto = proto, remoteHost = "1.2.3.4", remotePort = port)
    )

    @Test
    fun autoSelectorAlwaysPicksOpenVpn() {
        // 唯一真隧道引擎是 OpenVPN，AUTO 不得選探測型協定
        listOf(
            server(proto = "TCP", port = 443),
            server(proto = "UDP", port = 1194, pingMs = 300),
            server(proto = "TCP", port = 1194)
        ).forEach {
            assertEquals(VpnProtocol.OPENVPN, ProtocolAutoSelector.select(it).primary)
        }
    }

    @Test
    fun stabilityScoreRewardsLongUptimeFewSessions() {
        val stable = server(
            uptimeMs = 8L * 24 * 3_600_000,
            sessions = 3,
            pingMs = 40,
            speedBps = 50_000_000,
            score = 500_000
        )
        val flaky = server(uptimeMs = 60_000, sessions = 200, pingMs = 400)
        assertTrue(stable.stabilityScore > flaky.stabilityScore)
        assertTrue(stable.stabilityScore in 0..100)
        assertTrue(stable.isStableHomeLineCandidate)
    }
}
