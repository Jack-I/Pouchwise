package app.pouchwise.ui.screens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PrivacyPolicyTest {
    private val repo = File("..")
    private val onMain = "https://github.com/Jack-I/Pouchwise/blob/main/"

    @Test
    fun linkOpensAFileOnMain() {
        assertTrue(PRIVACY_POLICY_URL, PRIVACY_POLICY_URL.startsWith(onMain))
        val file = File(repo, PRIVACY_POLICY_URL.removePrefix(onMain))
        assertTrue("${file.path} is missing", file.isFile)
    }

    @Test
    fun policyIsLabelledAndFilledIn() {
        val file = File(repo, "PRIVACY.md")
        assertTrue("${file.path} is missing", file.isFile)
        val text = file.readText()
        assertTrue(text.lineSequence().first().contains("privacy policy", ignoreCase = true))
        assertTrue(text.contains("Политика конфиденциальности"))
        assertFalse("a <placeholder> is left", Regex("<[^>\n]+>").containsMatchIn(text))
    }
}
