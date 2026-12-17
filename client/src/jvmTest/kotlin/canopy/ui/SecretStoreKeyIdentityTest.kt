package canopy.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class SecretStoreKeyIdentityTest {
    @Test
    fun catalogProviderIdentityIgnoresResolvedEndpoint() {
        assertEquals(
            "deepseek",
            SecretStore.keyIdentity("deepseek", "https://api.deepseek.com", customEndpoint = false),
        )
        assertEquals(
            "deepseek",
            SecretStore.keyIdentity("deepseek", "https://mirror.example/v1", customEndpoint = false),
        )
    }

    @Test
    fun customEndpointsGetStableDistinctIdentities() {
        val a = SecretStore.keyIdentity("custom", " https://one.example/v1/ ", customEndpoint = true)
        val same = SecretStore.keyIdentity("custom", "https://one.example/v1", customEndpoint = true)
        val b = SecretStore.keyIdentity("custom", "https://two.example/v1", customEndpoint = true)
        assertEquals(a, same)
        assertNotEquals(a, b)
        assertEquals("custom", SecretStore.keyIdentity("custom", "", customEndpoint = true))
    }
}
