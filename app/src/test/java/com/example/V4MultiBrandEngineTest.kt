package com.example

import com.example.camera.CameraDevice
import com.example.device.AdapterRegistry
import com.example.device.AudioCapabilitySpec
import com.example.device.AuthMethod
import com.example.device.BrandId
import com.example.device.BuiltInModelDatabase
import com.example.device.CapabilityEntry
import com.example.device.CapabilityReportCodec
import com.example.device.CapabilityStatus
import com.example.device.DeviceCapabilityReport
import com.example.device.DeviceProtocol
import com.example.device.EventCapabilitySpec
import com.example.device.ModelCapabilityProfile
import com.example.device.ModelProfileSchema
import com.example.device.ModelProfileStore
import com.example.device.PtzCapabilitySpec
import com.example.device.RecordingCapabilitySpec
import com.example.device.StreamProfileSpec
import com.example.device.VendorHttpClient
import com.example.device.ZoomCapabilitySpec
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class V4MultiBrandEngineTest {

    @Test
    fun builtInDatabaseCoversAll16RequiredBrandsWithMultipleModelsEach() {
        val requiredBrands = listOf(
            "xiaomi", "hikvision", "dahua", "axis", "tapo", "ezviz", "imou",
            "honeywell", "hanwha", "bosch", "panasonic", "reolink",
            "uniview", "kbvision", "vantech", "samsung"
        )
        val grouped = BuiltInModelDatabase.profiles.groupBy { it.brandId }
        requiredBrands.forEach { brand ->
            val count = grouped[brand]?.size ?: 0
            assertTrue("Expected >= 2 models for brand '$brand' but found $count", count >= 2)
        }
        assertTrue(BuiltInModelDatabase.profiles.any { it.modelId == "GENERIC-ONVIF" && it.isGeneric })
        assertTrue(BuiltInModelDatabase.profiles.any { it.modelId == "GENERIC-RTSP" && it.isGeneric })
    }

    @Test
    fun adapterRegistryProvidesAll14IndependentAdaptersAndMapsBrandsCorrectly() {
        assertEquals(14, AdapterRegistry.allAdapters.size)
        assertEquals("Axis VAPIX Adapter", AdapterRegistry.resolveForBrand(BrandId.AXIS).adapterName)
        assertEquals("Hikvision Adapter", AdapterRegistry.resolveForBrand(BrandId.HIKVISION).adapterName)
        assertEquals("Dahua CGI Adapter", AdapterRegistry.resolveForBrand(BrandId.DAHUA).adapterName)
        assertEquals("Dahua CGI Adapter", AdapterRegistry.resolveForBrand(BrandId.KBVISION).adapterName)
        assertEquals("Hanwha SUNAPI Adapter", AdapterRegistry.resolveForBrand(BrandId.SAMSUNG).adapterName)
        assertEquals("Xiaomi Adapter", AdapterRegistry.resolveForBrand(BrandId.XIAOMI).adapterName)
        assertEquals("EZVIZ Adapter", AdapterRegistry.resolveForBrand(BrandId.EZVIZ).adapterName)
        assertEquals("Imou Adapter", AdapterRegistry.resolveForBrand(BrandId.IMOU).adapterName)
        assertEquals("Tapo Adapter", AdapterRegistry.resolveForBrand(BrandId.TAPO).adapterName)
        assertEquals("Generic RTSP Adapter", AdapterRegistry.resolveForBrand(BrandId.GENERIC, supportsOnvif = false).adapterName)
        assertEquals("Generic ONVIF Adapter", AdapterRegistry.resolveForBrand(BrandId.GENERIC, supportsOnvif = true).adapterName)

        val axisCam = CameraDevice(name = "A", host = "192.168.1.2", mainStreamUrl = "rtsp://192.168.1.2/axis-media/media.amp", manufacturer = "Axis Communications")
        assertEquals("Axis VAPIX Adapter", AdapterRegistry.resolveForDevice(axisCam).adapterName)
    }

    @Test
    fun strictMatchingNeverAssignsWrongModelForUnknownDevices() {
        val store = ModelProfileStore(storageFile = null)

        val hikMatch = store.findStrictMatch(BrandId.HIKVISION, "DS-2DE4425IW-DE", "V5.7.12")
        assertNotNull(hikMatch)
        assertEquals("DS-2DE4425IW-DE", hikMatch!!.first.modelId)
        assertTrue(hikMatch.first.ptzCapability.status == CapabilityStatus.SUPPORTED)
        assertEquals(25, hikMatch.first.zoomCapability.opticalMaxX)

        val axisMatch = store.findStrictMatch(BrandId.AXIS, "P5635-E Mk II", "11.8.65")
        assertNotNull(axisMatch)
        assertEquals("P5635-E-MKII", axisMatch!!.first.modelId)
        assertEquals(AuthMethod.DIGEST_SHA256, axisMatch.first.authenticationMethod)

        val unknownMatch = store.findStrictMatch(BrandId.GENERIC, "MYSTERY-CAM-9999", "1.0.0")
        assertNull(unknownMatch)

        assertTrue(ModelProfileStore.isFirmwareCompatible("V5.7.15", listOf("V5.7.*")))
        assertFalse(ModelProfileStore.isFirmwareCompatible("V6.1.0", listOf("V5.7.*")))
    }

    @Test
    fun schemaValidatorRejectsInvalidJsonAndRoundTripsValidBundles() {
        val invalidJson = """
            {
              "schemaVersion": 1,
              "profiles": [
                {
                  "brandId": "BAD BRAND!",
                  "modelId": "x",
                  "modelName": "",
                  "supportedProtocols": ["FAKE_PROTO"],
                  "defaultRtspPort": 99999
                }
              ]
            }
        """.trimIndent()
        assertTrue(ModelProfileSchema.parseAndValidateDatabaseJson(invalidJson).isFailure)

        val validSample = ModelCapabilityProfile(
            brandId = "reolink",
            modelId = "RLC-1212A",
            modelName = "Reolink RLC-1212A (12MP)",
            series = "RLC PoE",
            firmwareCompatibility = listOf("v3.1.*"),
            supportedProtocols = listOf(DeviceProtocol.REOLINK_API, DeviceProtocol.ONVIF, DeviceProtocol.RTSP),
            streamProfiles = listOf(StreamProfileSpec("Main", "/h264Preview_01_main", "H.265", "4512x2512", 20, 8192, true)),
            resolution = "4512x2512",
            frameRate = 20,
            ptzCapability = PtzCapabilitySpec(CapabilityStatus.UNSUPPORTED),
            zoomCapability = ZoomCapabilitySpec(CapabilityStatus.UNSUPPORTED, 0, CapabilityStatus.SUPPORTED, 4),
            audioCapability = AudioCapabilitySpec(CapabilityStatus.SUPPORTED, CapabilityStatus.SUPPORTED, CapabilityStatus.SUPPORTED, listOf("AAC")),
            eventCapability = EventCapabilitySpec(CapabilityStatus.SUPPORTED, CapabilityStatus.UNSUPPORTED, CapabilityStatus.SUPPORTED, CapabilityStatus.UNSUPPORTED, DeviceProtocol.REOLINK_API),
            recordingCapability = RecordingCapabilitySpec(CapabilityStatus.SUPPORTED, CapabilityStatus.UNSUPPORTED, CapabilityStatus.SUPPORTED, CapabilityStatus.UNSUPPORTED),
            authenticationMethod = AuthMethod.BASIC,
            defaultOnvifPort = 8000
        )

        val exported = ModelProfileSchema.exportProfilesJson(listOf(validSample))
        val parsed = ModelProfileSchema.parseAndValidateDatabaseJson(exported).getOrThrow()
        assertEquals(1, parsed.validProfiles.size)
        assertTrue(parsed.issues.isEmpty())
        assertEquals("RLC-1212A", parsed.validProfiles.first().modelId)
        assertEquals(8000, parsed.validProfiles.first().defaultOnvifPort)
    }

    @Test
    fun localProfileStorePersistsImportsAndDeletesWithoutServer() = runTest {
        val tempFile = File.createTempFile("v4_profiles_test", ".json").apply { delete() }
        try {
            val store1 = ModelProfileStore(storageFile = tempFile)
            val custom = ModelCapabilityProfile(
                brandId = "uniview",
                modelId = "IPC3618LE-CUSTOM",
                modelName = "Uniview Custom 8MP",
                series = "Custom",
                firmwareCompatibility = listOf("IPC-Q3.*"),
                supportedProtocols = listOf(DeviceProtocol.ONVIF, DeviceProtocol.RTSP),
                streamProfiles = listOf(StreamProfileSpec("Main", "/unicast/c1/s0/live", "H.265", "3840x2160", 20, 6144, true)),
                resolution = "3840x2160",
                frameRate = 20
            )
            assertTrue(store1.saveUserProfile(custom).isSuccess)
            assertTrue(tempFile.exists())

            val store2 = ModelProfileStore(storageFile = tempFile)
            val reloaded = store2.findById("IPC3618LE-CUSTOM", "uniview")
            assertNotNull(reloaded)
            assertTrue(reloaded!!.isUserDefined)

            assertTrue(store2.deleteUserProfile("uniview", "IPC3618LE-CUSTOM"))
            assertNull(store2.findById("IPC3618LE-CUSTOM", "uniview"))
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun brandDetectionCapabilityCodecAndDigestParamWorkAccurately() {
        assertEquals(BrandId.XIAOMI, BrandId.detectFromText("MJSXJ05CM", "Mi Home Security"))
        assertEquals(BrandId.KBVISION, BrandId.detectFromText("KX-CF2203N2"))
        assertEquals(BrandId.HANWHA, BrandId.detectFromText("Hanwha Techwin", "XNP-6400RW"))
        assertEquals(BrandId.TAPO, BrandId.detectFromText("TP-Link", "Tapo C200"))

        val report = DeviceCapabilityReport(
            detectedBrand = BrandId.XIAOMI,
            adapterName = "Xiaomi Adapter",
            primaryProtocol = DeviceProtocol.MI_IO,
            streamCapability = CapabilityEntry(CapabilityStatus.REQUIRES_OFFICIAL_SDK, "MIoT"),
            ptzCapability = CapabilityEntry(CapabilityStatus.REQUIRES_OFFICIAL_SDK, "SDK"),
            opticalZoomCapability = CapabilityEntry(CapabilityStatus.UNSUPPORTED),
            audioCapability = CapabilityEntry(CapabilityStatus.REQUIRES_AUTHENTICATION),
            eventCapability = CapabilityEntry(CapabilityStatus.REQUIRES_NETWORK_ACCESS),
            recordingCapability = CapabilityEntry(CapabilityStatus.UNKNOWN)
        )
        val decoded = CapabilityReportCodec.decodeSummary(CapabilityReportCodec.encode(report))
        assertEquals(CapabilityStatus.REQUIRES_OFFICIAL_SDK, decoded["ptz"]?.status)
        assertEquals(CapabilityStatus.UNSUPPORTED, decoded["opticalZoom"]?.status)
        assertEquals(CapabilityStatus.REQUIRES_AUTHENTICATION, decoded["audio"]?.status)
        assertEquals(CapabilityStatus.REQUIRES_NETWORK_ACCESS, decoded["event"]?.status)
        assertEquals(CapabilityStatus.UNKNOWN, decoded["recording"]?.status)

        val header = """Digest realm="AXIS_WS", nonce="abc123", algorithm=SHA-256, qop="auth""""
        assertEquals("AXIS_WS", VendorHttpClient.extractParam(header, "realm"))
        assertEquals("SHA-256", VendorHttpClient.extractParam(header, "algorithm"))
        assertEquals("auth", VendorHttpClient.extractParam(header, "qop"))
    }
}
