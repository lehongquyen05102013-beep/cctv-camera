package com.example

import com.example.network.LocalNetworkHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketException

class LocalNetworkHelperTest {

    @Test
    fun isLocalHost_detectsRfc1918LinkLocalMulticastAndMdns() {
        assertTrue(LocalNetworkHelper.isLocalHost("192.168.1.100"))
        assertTrue(LocalNetworkHelper.isLocalHost("192.168.0.1"))
        assertTrue(LocalNetworkHelper.isLocalHost("10.0.0.5"))
        assertTrue(LocalNetworkHelper.isLocalHost("172.16.0.1"))
        assertTrue(LocalNetworkHelper.isLocalHost("172.31.255.254"))
        assertTrue(LocalNetworkHelper.isLocalHost("169.254.10.20"))
        assertTrue(LocalNetworkHelper.isLocalHost("127.0.0.1"))
        assertTrue(LocalNetworkHelper.isLocalHost("localhost"))
        assertTrue(LocalNetworkHelper.isLocalHost("nvr-home.local"))
        assertTrue(LocalNetworkHelper.isLocalHost("cam01.lan"))
        assertTrue(LocalNetworkHelper.isLocalHost("239.255.255.250"))
        assertTrue(LocalNetworkHelper.isLocalHost("fe80::1"))
        assertTrue(LocalNetworkHelper.isLocalHost("[::1]"))
        assertTrue(LocalNetworkHelper.isLocalHost("fd12:3456::1"))
    }

    @Test
    fun isLocalHost_rejectsPublicIpsAndDomains() {
        assertFalse(LocalNetworkHelper.isLocalHost("8.8.8.8"))
        assertFalse(LocalNetworkHelper.isLocalHost("1.1.1.1"))
        assertFalse(LocalNetworkHelper.isLocalHost("172.15.255.255"))
        assertFalse(LocalNetworkHelper.isLocalHost("172.32.0.1"))
        assertFalse(LocalNetworkHelper.isLocalHost("192.169.1.1"))
        assertFalse(LocalNetworkHelper.isLocalHost("camera.example.com"))
        assertFalse(LocalNetworkHelper.isLocalHost(""))
    }

    @Test
    fun extractHostAndIsLocalUrl_handlesCredentialsAndPorts() {
        assertEquals(
            "192.168.1.55",
            LocalNetworkHelper.extractHost("rtsp://admin:pass@192.168.1.55:554/h264/ch1/main/av_stream")
        )
        assertTrue(LocalNetworkHelper.isLocalUrl("rtsp://admin:pass@192.168.1.55:554/stream1"))
        assertTrue(LocalNetworkHelper.isLocalUrl("http://camera.local:8080/onvif/device_service"))
        assertFalse(LocalNetworkHelper.isLocalUrl("rtsps://ddns.example.org:322/stream1"))
        assertFalse(LocalNetworkHelper.isLocalUrl("https://my-cam.duckdns.org/ISAPI/System/deviceInfo"))
    }

    @Test
    fun friendlyErrorMessage_translatesPermissionAndUnreachableErrorsToVietnamese() {
        val permMsg = LocalNetworkHelper.friendlyErrorMessage(
            context = null,
            error = SecurityException("EPERM (Operation not permitted)"),
            host = "192.168.1.50"
        )
        assertTrue(permMsg.contains("mạng cục bộ", ignoreCase = true))

        val unreachMsg = LocalNetworkHelper.friendlyErrorMessage(
            context = null,
            error = SocketException("ENETUNREACH (Network is unreachable)"),
            host = "192.168.1.50"
        )
        assertTrue(unreachMsg.contains("192.168.1.50") || unreachMsg.contains("Wi-Fi", ignoreCase = true))
    }
}
