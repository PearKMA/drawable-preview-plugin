package dev.drawablepreview.completion

import com.intellij.codeInsight.lookup.LookupElement
import com.intellij.lang.documentation.DocumentationMarkup
import com.intellij.model.Pointer
import com.intellij.openapi.util.text.StringUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.platform.backend.documentation.DocumentationResult
import com.intellij.platform.backend.documentation.DocumentationTarget
import com.intellij.platform.backend.documentation.LookupElementDocumentationTargetProvider
import com.intellij.platform.backend.presentation.TargetPresentation
import com.intellij.psi.PsiFile
import dev.drawablepreview.ResourceNames
import dev.drawablepreview.render.ThumbnailIcon
import dev.drawablepreview.render.ThumbnailRenderer
import dev.drawablepreview.render.ThumbnailService
import kotlin.math.roundToInt

/**
 * Supplies the documentation shown next to the completion popup (auto-popup or Ctrl+Q / F1) for
 * drawable items: a ~128px preview, the file used, its intrinsic size and the available variants.
 * Only items wrapped by [DrawableCompletionContributor] are handled; everything else falls through
 * to the other providers.
 */
class DrawableDocumentationTargetProvider : LookupElementDocumentationTargetProvider {
    override fun documentationTarget(psiFile: PsiFile, element: LookupElement, offset: Int): DocumentationTarget? {
        val drawable = element.`as`(DrawableLookupDecorator.KEY) ?: return null
        return DrawableDocumentationTarget(drawable)
    }
}

private class DrawableDocumentationTarget(private val element: DrawableLookupDecorator) : DocumentationTarget {
    private val title: String =
        element.lookupString.takeIf { it.startsWith("@") } ?: "R.${element.ref.kind.folderPrefix}.${element.ref.name}"

    override fun createPointer(): Pointer<out DocumentationTarget> = Pointer.hardPointer(this)

    override fun computePresentation(): TargetPresentation = TargetPresentation.builder(title).presentation()

    /** Called by the platform in a background read action, never on the EDT. */
    override fun computeDocumentation(): DocumentationResult? {
        val candidates = element.candidates()
        if (candidates.isEmpty()) return null
        val project = element.context.project
        val service = ThumbnailService.getInstance()
        val pixelSize = ThumbnailIcon.pixelSizeFor(ThumbnailService.PREVIEW_SIZE)

        var shown: VirtualFile? = null
        var image: java.awt.image.BufferedImage? = null
        for (file in candidates) {
            image = service.renderImage(project, file, pixelSize)
            if (image != null) {
                shown = file
                break
            }
        }
        val file = shown ?: candidates.first()

        val html = buildString {
            append(DocumentationMarkup.DEFINITION_START).append(StringUtil.escapeXmlEntities(title)).append(DocumentationMarkup.DEFINITION_END)
            append(DocumentationMarkup.CONTENT_START)
            if (image != null) {
                // Image is rendered at device resolution; width/height are in logical pixels.
                val w = (image.width.toDouble() * ThumbnailService.PREVIEW_SIZE / pixelSize).roundToInt().coerceAtLeast(1)
                val h = (image.height.toDouble() * ThumbnailService.PREVIEW_SIZE / pixelSize).roundToInt().coerceAtLeast(1)
                // A data: URL is rendered directly by the doc pane (AdaptiveImageView); a bare key is
                // not a URL and fails with MalformedURLException, leaving the panel stuck on "Loading".
                append("<img src=\"").append(toDataUrl(image)).append("\" width=\"$w\" height=\"$h\">")
            } else {
                append("<i>No preview for this drawable type (only bitmaps and &lt;vector&gt; are rendered).</i>")
            }
            append(DocumentationMarkup.CONTENT_END)
            append(DocumentationMarkup.SECTIONS_START)
            section("File:", "${file.parent?.name}/${file.name}")
            describeSize(file)?.let { section("Size:", it) }
            if (candidates.size > 1) {
                section("Variants:", candidates.joinToString(", ") { it.parent?.name.orEmpty() })
            }
            append(DocumentationMarkup.SECTIONS_END)
        }
        return DocumentationResult.documentation(html)
    }

    private fun StringBuilder.section(label: String, value: String) {
        append(DocumentationMarkup.SECTION_HEADER_START).append(label)
            .append(DocumentationMarkup.SECTION_SEPARATOR).append(StringUtil.escapeXmlEntities(value))
            .append(DocumentationMarkup.SECTION_END)
    }

    private fun describeSize(file: VirtualFile): String? {
        val format = file.parent?.let { ResourceNames.parseResourceFile(it.name, file.name)?.format } ?: return null
        if (file.length > ThumbnailRenderer.MAX_BITMAP_BYTES) return null
        return try {
            ThumbnailRenderer.describeSize(file.contentsToByteArray(), format)
        } catch (e: java.io.IOException) {
            null
        }
    }

    private fun toDataUrl(image: java.awt.image.BufferedImage): String {
        val bytes = java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(image, "png", it) }.toByteArray()
        return "data:image/png;base64," + java.util.Base64.getEncoder().encodeToString(bytes)
    }
}
