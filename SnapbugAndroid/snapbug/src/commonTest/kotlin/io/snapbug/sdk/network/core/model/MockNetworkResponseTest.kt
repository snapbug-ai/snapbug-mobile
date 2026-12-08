package io.snapbug.sdk.network.core.model

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Characterization tests for the deterministic URL/method matching in
 * [MockNetworkResponse.Expectation].
 */
class MockNetworkResponseTest {

    private fun expectation(urlPattern: String, method: String) =
        MockNetworkResponse.Expectation(urlPattern = urlPattern, method = method)

    @Test
    fun matchesRequiresFullRegexMatchOfUrl() {
        val exp = expectation(".*/users/\\d+", "GET")
        assertTrue(exp.matches("https://api/users/42", "GET"))
        // partial match should fail because Regex.matches requires the whole string
        assertFalse(exp.matches("https://api/users/42/posts", "GET"))
    }

    @Test
    fun wildcardMethodMatchesAnyMethod() {
        val exp = expectation(".*", "*")
        assertTrue(exp.matches("https://x", "GET"))
        assertTrue(exp.matches("https://x", "DELETE"))
        assertTrue(exp.matches("https://x", "patch"))
    }

    @Test
    fun methodMatchingIsCaseInsensitive() {
        val exp = expectation("https://x", "post")
        assertTrue(exp.matches("https://x", "POST"))
        assertTrue(exp.matches("https://x", "Post"))
    }

    @Test
    fun nonMatchingMethodFails() {
        val exp = expectation(".*", "GET")
        assertFalse(exp.matches("https://x", "POST"))
    }

    @Test
    fun nonMatchingUrlFailsEvenWithWildcardMethod() {
        val exp = expectation("https://only/this", "*")
        assertFalse(exp.matches("https://other", "GET"))
    }
}
