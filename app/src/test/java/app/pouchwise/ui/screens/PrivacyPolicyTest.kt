package app.pouchwise.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PrivacyPolicyTest {
    private val policy = File("../PRIVACY.md")

    @Test
    fun linkOpensThePublishedPolicyPage() {
        assertEquals("https://sites.google.com/view/pouchwise-privacy", PRIVACY_POLICY_URL)
    }

    @Test
    fun policyIsLabelledAndFilledIn() {
        assertTrue("${policy.path} is missing", policy.isFile)
        val text = policy.readText()
        assertTrue(text.lineSequence().first().contains("privacy policy", ignoreCase = true))
        assertFalse("a <placeholder> is left", Regex("<[^>\n]+>").containsMatchIn(text))
    }

    /** The page is copied from this file, and nothing on it should lead to the code. */
    @Test
    fun policyDoesNotMentionGitHub() {
        assertFalse(policy.readText().contains("github", ignoreCase = true))
    }

    @Test
    fun policyIsInEnglishOnly() {
        assertFalse(Regex("\\p{IsCyrillic}").containsMatchIn(policy.readText()))
    }
}
