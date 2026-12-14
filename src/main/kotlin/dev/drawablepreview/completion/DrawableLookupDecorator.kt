package dev.drawablepreview.completion

import com.intellij.codeInsight.lookup.LookupElement
import com.intellij.codeInsight.lookup.LookupElementDecorator
import com.intellij.codeInsight.lookup.LookupElementPresentation
import com.intellij.codeInsight.lookup.LookupElementRenderer
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiFile
import com.intellij.openapi.util.ClassConditionKey
import dev.drawablepreview.DensitySelector
import dev.drawablepreview.ResourceNames
import dev.drawablepreview.ResourceRef
import dev.drawablepreview.android.AndroidResourceBridge
import dev.drawablepreview.render.ThumbnailService
import javax.swing.Icon

/**
 * Wraps a completion item for a drawable/mipmap resource and shows its thumbnail as the icon.
 *
 * - [renderElement] (cheap, may run on the EDT): delegates, then applies an icon only if one was
 *   already computed for this item.
 * - [getExpensiveRenderer] (run by the platform in a background read action once the popup is
 *   visible): resolves the resource files, picks the best density, decodes (cached) and sets the icon.
 *
 * Everything else (insert handler, lookup string, object, weighing) is the delegate's.
 * [DrawableDocumentationTargetProvider] uses [ref] and [candidates] for the large side preview.
 */
class DrawableLookupDecorator(
    delegate: LookupElement,
    val ref: ResourceRef,
    val context: PsiFile,
) : LookupElementDecorator<LookupElement>(delegate) {

    @Volatile
    private var icon: Icon? = null

    @Volatile
    private var resolved: List<VirtualFile>? = null

    override fun renderElement(presentation: LookupElementPresentation) {
        super.renderElement(presentation)
        icon?.let { presentation.icon = it }
    }

    override fun getExpensiveRenderer(): LookupElementRenderer<out LookupElement> = ExpensiveRenderer

    /** All files of this resource, best density first. Read action, background thread. */
    fun candidates(): List<VirtualFile> {
        resolved?.let { return it }
        if (!context.isValid) return emptyList()
        val files = AndroidResourceBridge.findResourceFiles(context, ref.kind, ref.name)
        return DensitySelector.sort(files, ::qualifiersOf).also { resolved = it }
    }

    private fun computeIcon(): Icon? {
        icon?.let { return it }
        val service = ThumbnailService.getInstance()
        for (file in candidates()) {
            val rendered = service.renderIcon(context.project, file, ThumbnailService.LOOKUP_ICON_SIZE)
            if (rendered != null) {
                icon = rendered
                return rendered
            }
        }
        return null
    }

    private object ExpensiveRenderer : LookupElementRenderer<DrawableLookupDecorator>() {
        override fun renderElement(element: DrawableLookupDecorator, presentation: LookupElementPresentation) {
            // Keep the delegate's own expensive rendering (e.g. Kotlin type text), then add our icon.
            @Suppress("UNCHECKED_CAST")
            val delegateRenderer = element.delegate.expensiveRenderer as LookupElementRenderer<LookupElement>?
            if (delegateRenderer != null) delegateRenderer.renderElement(element.delegate, presentation)
            else element.delegate.renderElement(presentation)
            element.computeIcon()?.let { presentation.icon = it }
        }
    }

    companion object {
        /** Finds this decorator even if other code wrapped it again. */
        val KEY: ClassConditionKey<DrawableLookupDecorator> = ClassConditionKey.create(DrawableLookupDecorator::class.java)

        fun qualifiersOf(file: VirtualFile): List<String> =
            file.parent?.let { ResourceNames.parseResourceFile(it.name, file.name)?.qualifiers }.orEmpty()
    }
}
