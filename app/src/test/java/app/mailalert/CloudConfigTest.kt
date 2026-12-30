package app.mailalert

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudConfigTest {
    private val sampleGoogleServicesJson = """
        {
          "project_info": {
            "project_number": "123456789012",
            "project_id": "my-mailalert-free",
            "storage_bucket": "my-mailalert-free.appspot.com"
          },
          "client": [
            {
              "client_info": {
                "mobilesdk_app_id": "1:123456789012:android:abcdef1234567890",
                "android_client_info": {
                  "package_name": "app.mailalert"
                }
              },
              "oauth_client": [
                {
                  "client_id": "123456789012-androidhash.apps.googleusercontent.com",
                  "client_type": 1
                },
                {
                  "client_id": "123456789012-webclient99.apps.googleusercontent.com",
                  "client_type": 3
                }
              ],
              "api_key": [
                {
                  "current_key": "AIzaSyExampleKey1234567890abcdef"
                }
              ]
            }
          ]
        }
    """.trimIndent()

    @Test
    fun parsesValidGoogleServicesJson() {
        val result = CloudConfig.parseGoogleServicesJson(sampleGoogleServicesJson)
        assertTrue(result.isSuccess)
        val cfg = result.getOrThrow()
        assertEquals("my-mailalert-free", cfg.projectId)
        assertEquals("123456789012", cfg.senderId)
        assertEquals("1:123456789012:android:abcdef1234567890", cfg.appId)
        assertEquals("AIzaSyExampleKey1234567890abcdef", cfg.apiKey)
        assertEquals("123456789012-webclient99.apps.googleusercontent.com", cfg.webClientId)
        assertEquals("https://asia-south1-my-mailalert-free.cloudfunctions.net/register", cfg.relayUrl)
        assertEquals(ConfigSource.USER_CUSTOM, cfg.source)
        assertTrue(cfg.hasFirebaseApp)
        assertTrue(cfg.isPushReady)
        assertFalse(cfg.isMerchantReady)
    }

    @Test
    fun parsesWhenWebClientIsMissingStillValidForManualCompletion() {
        val withoutWebClient = sampleGoogleServicesJson.replace("\"client_type\": 3", "\"client_type\": 1")
        val cfg = CloudConfig.parseGoogleServicesJson(withoutWebClient).getOrThrow()
        assertEquals("", cfg.webClientId)
        assertTrue(cfg.hasFirebaseApp)
        assertFalse(cfg.isPushReady)
    }

    @Test
    fun rejectsWrongPackageNameWithFriendlyMessage() {
        val wrongPkg = sampleGoogleServicesJson.replace("app.mailalert", "com.other.app")
        val result = CloudConfig.parseGoogleServicesJson(wrongPkg)
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("app.mailalert"))
    }

    @Test
    fun rejectsInvalidJsonAndCleartextUrls() {
        assertTrue(CloudConfig.parseGoogleServicesJson("not json").isFailure)

        val bad = FirebaseConfig(
            projectId = "BAD_ID",
            senderId = "abc",
            appId = "wrong",
            apiKey = "short",
            webClientId = "not-a-web-client",
            relayUrl = "http://insecure.example.com/register",
            verifyUrl = "http://insecure.example.com/verify"
        )
        val errors = CloudConfig.validate(bad)
        assertEquals(7, errors.size)
    }

    @Test
    fun emptyConfigRepresentsZeroFirebaseLocalMode() {
        val localOnly = FirebaseConfig()
        assertEquals(ConfigSource.NONE, localOnly.source)
        assertFalse(localOnly.hasFirebaseApp)
        assertFalse(localOnly.isPushReady)
        assertFalse(localOnly.isMerchantReady)
    }

    @Test
    fun relayUrlAllowlistRejectsArbitraryDomainsCredentialsAndQueries() {
        assertTrue(CloudConfig.isAllowedRelayEndpoint("https://asia-south1-my-app.cloudfunctions.net/register"))
        assertTrue(CloudConfig.isAllowedRelayEndpoint("https://register-abc123-el.a.run.app/register"))

        assertFalse(CloudConfig.isAllowedRelayEndpoint("https://evil.example.com/register"))
        assertFalse(CloudConfig.isAllowedRelayEndpoint("https://evil.cloudfunctions.net.attacker.com/register"))
        assertFalse(CloudConfig.isAllowedRelayEndpoint("https://user:pass@asia-south1-my-app.cloudfunctions.net/register"))
        assertFalse(CloudConfig.isAllowedRelayEndpoint("https://asia-south1-my-app.cloudfunctions.net/register?x=1"))
        assertFalse(CloudConfig.isAllowedRelayEndpoint("https://asia-south1-my-app.cloudfunctions.net/register#frag"))
        assertFalse(CloudConfig.isAllowedRelayEndpoint("https://127.0.0.1/register"))
        assertFalse(CloudConfig.isAllowedRelayEndpoint("https://asia-south1-my-app.cloudfunctions.net:8443/register"))
        assertFalse(CloudConfig.isAllowedRelayEndpoint("https://asia-south1-my-app.cloudfunctions.net/"))
        assertFalse(CloudConfig.isAllowedRelayEndpoint("https://asia-south1-my-app.cloudfunctions.net/../other"))
    }

    @Test
    fun rejectsOversizedAndDeeplyNestedJson() {
        val deeplyNested = "{\"a\":".repeat(50) + "1" + "}".repeat(50)
        assertTrue(CloudConfig.parseGoogleServicesJson(deeplyNested).isFailure)

        val oversized = "{" + " ".repeat(CloudConfig.MAX_JSON_BYTES + 10) + "}"
        assertTrue(CloudConfig.parseGoogleServicesJson(oversized).isFailure)
    }
}
