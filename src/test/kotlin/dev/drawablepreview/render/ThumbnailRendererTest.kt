package dev.drawablepreview.render

import dev.drawablepreview.FileFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

class ThumbnailRendererTest {
    @Test
    fun `png is scaled down keeping aspect ratio`() {
        val image = ThumbnailRenderer.render(png(200, 100, Color.RED), FileFormat.BITMAP, 32)!!
        assertEquals(32, image.width)
        assertEquals(16, image.height)
        assertEquals(Color.RED.rgb, image.getRGB(16, 8))
    }

    @Test
    fun `small bitmap is not upscaled`() {
        val image = ThumbnailRenderer.render(png(8, 8, Color.BLUE), FileFormat.BITMAP, 32)!!
        assertEquals(8, image.width)
    }

    @Test
    fun `corrupt or empty bitmap gives null`() {
        assertNull(ThumbnailRenderer.render(byteArrayOf(1, 2, 3, 4), FileFormat.BITMAP, 32))
        assertNull(ThumbnailRenderer.render(ByteArray(0), FileFormat.BITMAP, 32))
    }

    @Test
    fun `vector drawable renders with resolved color`() {
        val image = ThumbnailRenderer.render(VECTOR.toByteArray(), FileFormat.XML, 32) { name ->
            if (name == "brand") "#FF00FF00" else null
        }
        assertNotNull(image)
        assertEquals(32, image!!.width)
        assertEquals(Color.GREEN.rgb, image.getRGB(16, 16))
    }

    @Test
    fun `unresolved color falls back instead of failing`() {
        val image = ThumbnailRenderer.render(VECTOR.toByteArray(), FileFormat.XML, 24)
        assertNotNull(image)
        assertEquals(Color(0x75, 0x75, 0x75).rgb, image!!.getRGB(12, 12))
    }

    @Test
    fun `non vector xml drawables are not rendered`() {
        assertNull(ThumbnailRenderer.render(SHAPE.toByteArray(), FileFormat.XML, 32))
        assertNull(ThumbnailRenderer.render("<selector/>".toByteArray(), FileFormat.XML, 32))
        assertNull(ThumbnailRenderer.render("not xml at all".toByteArray(), FileFormat.XML, 32))
    }

    @Test
    fun `root tag detection skips prolog and comments`() {
        assertTrue(ThumbnailRenderer.isVectorDrawable("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<!-- c -->\n<vector a=\"b\"/>"))
        assertFalse(ThumbnailRenderer.isVectorDrawable("<adaptive-icon/>"))
        assertEquals("layer-list", ThumbnailRenderer.rootTag("<layer-list>"))
    }

    @Test
    fun `reference substitution`() {
        val out = ThumbnailRenderer.substituteReferences(
            """a="@color/x" b="?attr/colorControlNormal" c="@android:color/white" d="@dimen/s" e="#123" f="?android:attr/textColor" g="@color/y"""",
        ) { if (it == "x") "#FF112233" else null }
        assertEquals(
            """a="#FF112233" b="${ThumbnailRenderer.FALLBACK_COLOR}" c="#FFFFFFFF" d="24dp" e="#123" f="${ThumbnailRenderer.FALLBACK_COLOR}" g="${ThumbnailRenderer.FALLBACK_COLOR}"""",
            out,
        )
    }

    @Test
    fun `describes intrinsic size without full decode`() {
        assertEquals("200 × 100 px", ThumbnailRenderer.describeSize(png(200, 100, Color.RED), FileFormat.BITMAP))
        assertEquals("24dp × 24dp (vector)", ThumbnailRenderer.describeSize(VECTOR.toByteArray(), FileFormat.XML))
        assertNull(ThumbnailRenderer.describeSize(SHAPE.toByteArray(), FileFormat.XML))
        assertNull(ThumbnailRenderer.describeSize(byteArrayOf(1, 2, 3), FileFormat.BITMAP))
    }

    private fun png(w: Int, h: Int, color: Color): ByteArray {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.color = color
        g.fillRect(0, 0, w, h)
        g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
    }

    private companion object {
        val VECTOR = """
            <?xml version="1.0" encoding="utf-8"?>
            <vector xmlns:android="http://schemas.android.com/apk/res/android"
                android:width="24dp" android:height="24dp"
                android:viewportWidth="24" android:viewportHeight="24">
                <path android:fillColor="@color/brand" android:pathData="M0,0h24v24h-24z"/>
            </vector>
        """.trimIndent()

        val SHAPE = """
            <shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
                <solid android:color="#FF0000"/>
            </shape>
        """.trimIndent()
    }
}
