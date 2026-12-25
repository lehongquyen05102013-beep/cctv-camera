package com.example

import com.example.data.CameraBrand
import com.example.data.CameraUrlBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraUrlBuilderTest {

    @Test
    fun buildStreamUrl_axisAndYooseeAndHikvision() {
        val axisUrl = CameraUrlBuilder.buildStreamUrl(
            brand = CameraBrand.AXIS,
            host = "192.168.1.50",
            rtspPort = 554,
            username = "root",
            password = "p@ss",
            channel = 1,
            isSubStream = false,
        )
        assertTrue(axisUrl.startsWith("rtsp://root:p%40ss@192.168.1.50:554/axis-media/media.amp"))

        val yooseeUrl = CameraUrlBuilder.buildStreamUrl(
            brand = CameraBrand.YOOSEE,
            host = "192.168.1.88",
            rtspPort = 554,
            username = "admin",
            password = "123",
            channel = 1,
            isSubStream = false,
        )
        assertEquals("rtsp://admin:123@192.168.1.88:554/onvif1", yooseeUrl)

        val hikSub = CameraUrlBuilder.buildStreamUrl(
            brand = CameraBrand.HIKVISION,
            host = "cam.example.com",
            rtspPort = 10554,
            username = "admin",
            password = "pw",
            channel = 2,
            isSubStream = true,
        )
        assertEquals("rtsp://admin:pw@cam.example.com:10554/Streaming/Channels/202", hikSub)
    }

    @Test
    fun isValidStreamUrl_rejectsUnsafeSchemes() {
        assertTrue(CameraUrlBuilder.isValidStreamUrl("rtsp://192.168.1.10:554/stream1"))
        assertTrue(CameraUrlBuilder.isValidStreamUrl("https://demo.example.com/live.m3u8"))
        assertFalse(CameraUrlBuilder.isValidStreamUrl("javascript:alert(1)"))
        assertFalse(CameraUrlBuilder.isValidStreamUrl("file:///etc/passwd"))
    }

    @Test
    fun guessBrand_detectsFromTextAndPorts() {
        assertEquals(CameraBrand.AXIS, CameraUrlBuilder.guessBrandFromText("AXIS P5655-E PTZ"))
        assertEquals(CameraBrand.YOOSEE, CameraUrlBuilder.guessBrandFromPorts(listOf(554, 5000)))
        assertEquals(CameraBrand.TAPO, CameraUrlBuilder.guessBrandFromPorts(listOf(554, 2020)))
        assertEquals(CameraBrand.XMEYE, CameraUrlBuilder.guessBrandFromPorts(listOf(554, 8899)))
    }
}
