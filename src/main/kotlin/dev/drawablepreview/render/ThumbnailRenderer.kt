package dev.drawablepreview.render

import com.android.ide.common.vectordrawable.VdPreview
import dev.drawablepreview.FileFormat
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Decodes drawable files into small images. Pure: no VFS, PSI or read actions, so it can run on
 * any background thread and be unit tested. Returns `null` for anything it cannot render
 * (shape, selector, layer-list, adaptive-icon, corrupt files, missing WebP reader, ...).
 */
object ThumbnailRenderer {
    /** Placeholder for theme attributes and colors that cannot be resolved. Visible on light and dark themes. */
    const val FALLBACK_COLOR = "#FF757575"

    private val ROOT_TAG = Regex("""^\s*(?:<\?xml[^>]*\?>\s*)?(?:<!--.*?-->\s*|<!DOCTYPE[^>]*>\s*)*<([\w:.\-]+)""", RegexOption.DOT_MATCHES_ALL)
    private val COLOR_REFERENCE = Regex("""@(?:\+)?(?:(android):)?color/([\w.]+)""")
    private val THEME_ATTRIBUTE = Regex("""\?(?:[\w.]+:)?(?:attr/)?[\w.]+""")
    private val DIMEN_REFERENCE = Regex("""@(?:android:)?dimen/[\w.]+""")
    private val ATTRIBUTE_VALUE = Regex("""=\s*"([^"]*)"""")

    private val FRAMEWORK_COLORS = mapOf(
        "black" to "#FF000000",
        "white" to "#FFFFFFFF",
        "transparent" to "#00000000",
    )

    /** Upper bound for bitmap input; larger files are skipped rather than decoded (memory). */
    const val MAX_BITMAP_BYTES = 16 * 1024 * 1024

    /**
     * @param colorResolver resolves an app `@color/name` to a literal color, or returns `null`.
     */
    fun render(bytes: ByteArray, format: FileFormat, pixelSize: Int, colorResolver: (String) -> String? = { null }): BufferedImage? {
        require(pixelSize > 0)
        return when (format) {
            FileFormat.BITMAP -> renderBitmap(bytes, pixelSize)
            FileFormat.XML -> renderVector(String(bytes, Charsets.UTF_8), pixelSize, colorResolver)
        }
    }

    fun renderBitmap(bytes: ByteArray, pixelSize: Int): BufferedImage? {
        if (bytes.isEmpty() || bytes.size > MAX_BITMAP_BYTES) return null
        // ImageIO picks the reader from the content. WebP works when the bundled "intellij.webp"
        // plugin has registered its ImageReaderSpi; otherwise read() returns null.
        val image = try {
            ImageIO.read(ByteArrayInputStream(bytes))
        } catch (e: Exception) {
            null
        } ?: return null
        return fit(image, pixelSize)
    }

    private val VECTOR_WIDTH = Regex("""android:width\s*=\s*"([^"]+)"""")
    private val VECTOR_HEIGHT = Regex("""android:height\s*=\s*"([^"]+)"""")

    /**
     * Human-readable intrinsic size: `96 × 96 px` for bitmaps (header only, no full decode),
     * `24dp × 24dp` for vectors. `null` if unknown.
     */
    fun describeSize(bytes: ByteArray, format: FileFormat): String? = when (format) {
        FileFormat.BITMAP -> try {
            ImageIO.createImageInputStream(ByteArrayInputStream(bytes))?.use { input ->
                val reader = ImageIO.getImageReaders(input).asSequence().firstOrNull() ?: return null
                try {
                    reader.input = input
                    "${reader.getWidth(0)} × ${reader.getHeight(0)} px"
                } finally {
                    reader.dispose()
                }
            }
        } catch (e: Exception) {
            null
        }
        FileFormat.XML -> {
            val xml = String(bytes, Charsets.UTF_8)
            val w = VECTOR_WIDTH.find(xml)?.groupValues?.get(1)
            val h = VECTOR_HEIGHT.find(xml)?.groupValues?.get(1)
            if (isVectorDrawable(xml) && w != null && h != null) "$w × $h (vector)" else null
        }
    }

    fun isVectorDrawable(xml: String): Boolean = rootTag(xml) == "vector"

    internal fun rootTag(xml: String): String? = ROOT_TAG.find(xml)?.groupValues?.get(1)

    fun renderVector(xml: String, pixelSize: Int, colorResolver: (String) -> String? = { null }): BufferedImage? {
        if (!isVectorDrawable(xml)) return null
        val prepared = substituteReferences(xml, colorResolver)
        val errors = StringBuilder()
        val image = try {
            VdPreview.getPreviewFromVectorXml(VdPreview.TargetSize.createFromMaxDimension(pixelSize), prepared, errors)
        } catch (e: Exception) {
            null
        }
        // VdPreview reports problems in `errors` and may still return an image; only a missing image is fatal.
        return image?.let { fit(it, pixelSize) }
    }

    /**
     * Replaces resource references inside attribute values with literals VdPreview can parse:
     * `@color/x` via [colorResolver], framework colors from a tiny table, `?attr/...` and
     * unresolved colors with [FALLBACK_COLOR], `@dimen/...` with `24dp`.
     */
    internal fun substituteReferences(xml: String, colorResolver: (String) -> String?): String =
        ATTRIBUTE_VALUE.replace(xml) { attr ->
            val value = attr.groupValues[1]
            val replaced = when {
                COLOR_REFERENCE.matches(value) -> {
                    val m = COLOR_REFERENCE.matchEntire(value)!!
                    val name = m.groupValues[2]
                    val color = if (m.groupValues[1] == "android") FRAMEWORK_COLORS[name] else colorResolver(name)
                    color ?: FALLBACK_COLOR
                }
                THEME_ATTRIBUTE.matches(value) -> FALLBACK_COLOR
                DIMEN_REFERENCE.matches(value) -> "24dp"
                else -> return@replace attr.value
            }
            "=\"$replaced\""
        }

    /** Scales [image] down (never up) to fit in a [pixelSize] square, keeping the aspect ratio. */
    internal fun fit(image: BufferedImage, pixelSize: Int): BufferedImage {
        val w = image.width
        val h = image.height
        if (w <= 0 || h <= 0) return image
        val scale = minOf(1.0, pixelSize.toDouble() / max(w, h))
        val targetW = max(1, (w * scale).roundToInt())
        val targetH = max(1, (h * scale).roundToInt())
        var current = toArgb(image)
        // Progressive halving keeps big bitmaps from aliasing when shrunk to icon size.
        while (current.width / 2 >= targetW && current.height / 2 >= targetH) {
            current = resize(current, current.width / 2, current.height / 2)
        }
        if (current.width != targetW || current.height != targetH) {
            current = resize(current, targetW, targetH)
        }
        return current
    }

    private fun toArgb(image: BufferedImage): BufferedImage {
        if (image.type == BufferedImage.TYPE_INT_ARGB) return image
        return resize(image, image.width, image.height)
    }

    private fun resize(source: BufferedImage, w: Int, h: Int): BufferedImage {
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val g = out.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.drawImage(source, 0, 0, w, h, null)
        } finally {
            g.dispose()
        }
        return out
    }
}
