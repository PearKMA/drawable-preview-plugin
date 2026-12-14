package dev.drawablepreview

import org.junit.Assert.assertEquals
import org.junit.Test

class DensitySelectorTest {
    private fun order(vararg folders: String): List<String> =
        DensitySelector.sort(folders.toList()) { it.split('-').drop(1) }

    @Test
    fun `prefers xxhdpi then xhdpi`() {
        assertEquals("drawable-xxhdpi", order("drawable-mdpi", "drawable-xhdpi", "drawable-xxhdpi", "drawable-hdpi").first())
        assertEquals("drawable-xhdpi", order("drawable-mdpi", "drawable-xhdpi", "drawable-xxxhdpi").first())
    }

    @Test
    fun `full order`() {
        assertEquals(
            listOf("d-xxhdpi", "d-xhdpi", "d-xxxhdpi", "d-hdpi", "d", "d-anydpi", "d-mdpi", "d-nodpi", "d-ldpi"),
            order("d-ldpi", "d-nodpi", "d-mdpi", "d-anydpi", "d", "d-hdpi", "d-xxxhdpi", "d-xhdpi", "d-xxhdpi"),
        )
    }

    @Test
    fun `default configuration beats night and other qualifiers`() {
        assertEquals("drawable-mdpi", order("drawable-night-xxhdpi", "drawable-mdpi").first())
        assertEquals("drawable", order("drawable-night", "drawable-land", "drawable").first())
        assertEquals("drawable-night", order("drawable-night-land", "drawable-night").first())
    }

    @Test
    fun `api level qualifier is neutral but lower wins on ties`() {
        assertEquals(listOf("drawable", "drawable-v24"), order("drawable-v24", "drawable"))
        assertEquals("drawable-xxhdpi-v21", order("drawable", "drawable-xxhdpi-v21").first())
    }

    @Test
    fun `adaptive icon folder ranks after bitmap launcher icons`() {
        assertEquals(
            listOf("mipmap-xxhdpi", "mipmap-anydpi-v26", "mipmap-mdpi"),
            order("mipmap-anydpi-v26", "mipmap-mdpi", "mipmap-xxhdpi"),
        )
    }

    @Test
    fun `stable for equal scores and empty input`() {
        assertEquals(listOf("a-xhdpi", "b-xhdpi"), order("a-xhdpi", "b-xhdpi"))
        assertEquals(emptyList<String>(), order())
        assertEquals(null, DensitySelector.best(emptyList<String>()) { emptyList() })
    }
}
