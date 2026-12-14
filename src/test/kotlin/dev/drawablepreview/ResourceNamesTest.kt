package dev.drawablepreview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResourceNamesTest {
    @Test
    fun `parses bitmap in qualified drawable folder`() {
        val f = ResourceNames.parseResourceFile("drawable-night-xxhdpi", "ic_star.png")!!
        assertEquals(DrawableKind.DRAWABLE, f.kind)
        assertEquals(listOf("night", "xxhdpi"), f.qualifiers)
        assertEquals("ic_star", f.name)
        assertEquals(FileFormat.BITMAP, f.format)
        assertFalse(f.isNinePatch)
    }

    @Test
    fun `nine patch name drops the whole 9 png suffix`() {
        val f = ResourceNames.parseResourceFile("drawable-xhdpi", "bubble.9.png")!!
        assertEquals("bubble", f.name)
        assertTrue(f.isNinePatch)
        assertEquals(FileFormat.BITMAP, f.format)
    }

    @Test
    fun `parses mipmap webp and xml`() {
        assertEquals(FileFormat.BITMAP, ResourceNames.parseResourceFile("mipmap-xxxhdpi", "ic_launcher.webp")!!.format)
        val xml = ResourceNames.parseResourceFile("mipmap-anydpi-v26", "ic_launcher.xml")!!
        assertEquals(DrawableKind.MIPMAP, xml.kind)
        assertEquals(FileFormat.XML, xml.format)
        assertEquals(listOf("anydpi", "v26"), xml.qualifiers)
        assertEquals(FileFormat.BITMAP, ResourceNames.parseResourceFile("drawable", "photo.JPEG")!!.format)
    }

    @Test
    fun `rejects other folders and extensions`() {
        assertNull(ResourceNames.parseResourceFile("layout", "main.xml"))
        assertNull(ResourceNames.parseResourceFile("values", "colors.xml"))
        assertNull(ResourceNames.parseResourceFile("drawablex", "a.png"))
        assertNull(ResourceNames.parseResourceFile("drawable", "notes.txt"))
        assertNull(ResourceNames.parseResourceFile("drawable", ".png"))
        assertNull(ResourceNames.parseResourceFile("drawable", "noext"))
    }

    @Test
    fun `code qualifier detection`() {
        fun kind(code: String) = ResourceNames.parseCodeQualifier(ResourceNames.textBeforeIdentifier(code, code.length))
        assertEquals(DrawableKind.DRAWABLE, kind("setImageResource(R.drawable."))
        assertEquals(DrawableKind.DRAWABLE, kind("setImageResource(R.drawable.ic_"))
        assertEquals(DrawableKind.MIPMAP, kind("val x = R.mipmap.ic_la"))
        assertEquals(DrawableKind.DRAWABLE, kind("foo(com.example.lib.R.drawable.ab"))
        assertEquals(DrawableKind.DRAWABLE, kind("R.drawable."))
        assertEquals(DrawableKind.DRAWABLE, kind("x = R . drawable . "))
        assertNull(kind("android.R.drawable.ic_"))
        assertNull(kind("R.string.app"))
        assertNull(kind("R.drawable"))
        assertNull(kind("myR.drawable.x"))
        assertNull(kind("drawable.x"))
        assertNull(kind(""))
    }

    @Test
    fun `text before identifier strips only the identifier`() {
        assertEquals("R.drawable.", ResourceNames.textBeforeIdentifier("R.drawable.ic_a", 15).toString())
        assertEquals("R.drawable.", ResourceNames.textBeforeIdentifier("R.drawable.ic_a + 1", 15).toString())
        assertEquals("", ResourceNames.textBeforeIdentifier("abc", 3).toString())
    }

    @Test
    fun `xml references`() {
        assertEquals(ResourceRef(DrawableKind.DRAWABLE, "ic_star"), ResourceNames.parseXmlReference("@drawable/ic_star"))
        assertEquals(ResourceRef(DrawableKind.MIPMAP, "ic_launcher"), ResourceNames.parseXmlReference("@mipmap/ic_launcher"))
        assertEquals(ResourceRef(DrawableKind.DRAWABLE, "x", "com.lib"), ResourceNames.parseXmlReference("@com.lib:drawable/x"))
        val framework = ResourceNames.parseXmlReference("@android:drawable/ic_delete")!!
        assertTrue(framework.isFramework)
        assertNull(ResourceNames.parseXmlReference("@color/red"))
        assertNull(ResourceNames.parseXmlReference("@drawable/"))
        assertNull(ResourceNames.parseXmlReference("drawable/x"))
        assertNull(ResourceNames.parseXmlReference("?attr/selectableItemBackground"))
    }
}
