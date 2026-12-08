package app.pouchwise

import app.pouchwise.model.Brands
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer

// Limits from Play Console Help: answer 9866151 (graphics, short description), 13393723 (title, full description).
class StoreListingTest {
    private val listing = File("../fastlane/metadata/android")
    private val locales = listOf("en-GB", "ru-RU")
    private val limits = listOf("title" to 30, "short_description" to 80, "full_description" to 4000)

    private fun existing(file: File): File = file.also { assertTrue("${it.path} is missing", it.isFile) }

    private fun text(locale: String, name: String): String =
        existing(File(listing, "$locale/$name.txt")).readText().replace("\r\n", "\n")

    @Test
    fun textsFitPlayLimits() {
        for (locale in locales) for ((name, max) in limits) {
            val text = text(locale, name)
            assertTrue("$locale/$name is empty", text.isNotBlank())
            assertTrue("$locale/$name has ${text.length} characters, Play takes $max", text.length <= max)
        }
    }

    @Test
    fun textsHaveNoSpacesOrLineBreaksAtTheEnds() {
        for (locale in locales) for ((name, _) in limits) {
            val text = text(locale, name)
            assertEquals("$locale/$name starts or ends with spaces or line breaks", text.trim(), text)
        }
    }

    @Test
    fun noBrandNamesInTheListing() {
        for (locale in locales) for ((name, _) in limits) {
            val text = text(locale, name)
            for (brand in Brands.known) {
                val word = Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(brand.name) + "(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
                assertFalse("${brand.name} in $locale/$name", word.containsMatchIn(text))
            }
        }
    }

    @Test
    fun picturesMatchPlaySpecs() {
        val images = File(listing, "en-GB/images")
        val iconFile = File(images, "icon.png")
        val icon = png(iconFile)
        assertEquals(512 to 512, icon.size)
        assertEquals("the icon must be a 32-bit PNG", RGBA_8, icon.format)
        assertTrue(iconFile.length() <= 1024 * 1024)

        val feature = png(File(images, "featureGraphic.png"))
        assertEquals(1024 to 500, feature.size)
        assertEquals("the feature graphic must be a 24-bit PNG", RGB_8, feature.format)

        for (file in File(images, "phoneScreenshots").listFiles().orEmpty()) {
            val shot = png(file)
            val longSide = maxOf(shot.size.first, shot.size.second)
            val shortSide = minOf(shot.size.first, shot.size.second)
            assertTrue("${file.name}: ${shot.size}", shortSide >= 320 && longSide <= 3840 && longSide <= 2.3 * shortSide)
            assertEquals("${file.name} must be a 24-bit PNG", RGB_8, shot.format)
        }
    }

    private class Png(val size: Pair<Int, Int>, val format: Pair<Int, Int>)

    /** Width × height and (bit depth, colour type) from the PNG header; javax.imageio is not on Android's classpath. */
    private fun png(file: File): Png {
        val bytes = existing(file).readBytes()
        assertTrue("${file.name} is not a PNG", bytes.size > 26 && bytes.copyOfRange(1, 4).decodeToString() == "PNG")
        val header = ByteBuffer.wrap(bytes)
        return Png(header.getInt(16) to header.getInt(20), bytes[24].toInt() to bytes[25].toInt())
    }

    private companion object {
        val RGB_8 = 8 to 2
        val RGBA_8 = 8 to 6
    }
}
