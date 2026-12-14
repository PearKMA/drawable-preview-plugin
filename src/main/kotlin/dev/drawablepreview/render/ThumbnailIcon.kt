package dev.drawablepreview.render

import com.intellij.ui.scale.JBUIScale
import java.awt.Component
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import javax.swing.Icon
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Paints a pre-rendered thumbnail centered in a square of [logicalSize] user-space pixels
 * (scaled by the IDE font/UI scale). The image itself is rendered at device resolution
 * ([pixelSizeFor]), so it stays sharp on Retina/HiDPI screens where the Graphics transform is 2x.
 */
class ThumbnailIcon(private val image: BufferedImage, private val logicalSize: Int) : Icon {
    override fun getIconWidth(): Int = JBUIScale.scale(logicalSize)

    override fun getIconHeight(): Int = JBUIScale.scale(logicalSize)

    override fun paintIcon(c: Component?, g: Graphics, x: Int, y: Int) {
        val box = iconWidth
        val pixelSize = pixelSizeFor(logicalSize).toDouble()
        // Image pixels -> user-space pixels. Keeps aspect ratio; small images are not upscaled.
        val w = (image.width / pixelSize * box).roundToInt().coerceAtLeast(1)
        val h = (image.height / pixelSize * box).roundToInt().coerceAtLeast(1)
        val g2 = g.create() as Graphics2D
        try {
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g2.drawImage(image, x + (box - w) / 2, y + (box - h) / 2, w, h, null)
        } finally {
            g2.dispose()
        }
    }

    override fun toString(): String = "ThumbnailIcon(${image.width}x${image.height} @ $logicalSize)"

    companion object {
        /** Device pixels needed for a [logicalSize] icon: user scale (IDE zoom) x system scale (Retina). */
        fun pixelSizeFor(logicalSize: Int): Int =
            ceil(JBUIScale.scale(logicalSize.toFloat()) * JBUIScale.sysScale()).toInt().coerceAtLeast(1)
    }
}
