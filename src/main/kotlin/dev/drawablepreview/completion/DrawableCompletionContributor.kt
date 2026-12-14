package dev.drawablepreview.completion

import com.intellij.codeInsight.completion.CompletionContributor
import com.intellij.codeInsight.completion.CompletionParameters
import com.intellij.codeInsight.completion.CompletionResult
import com.intellij.codeInsight.completion.CompletionResultSet
import com.intellij.codeInsight.lookup.LookupElement
import com.intellij.openapi.project.DumbAware
import com.intellij.psi.PsiFile
import com.intellij.psi.xml.XmlFile
import dev.drawablepreview.DrawableKind
import dev.drawablepreview.ResourceNames
import dev.drawablepreview.ResourceRef
import dev.drawablepreview.android.AndroidResourceBridge

/**
 * Adds drawable/mipmap thumbnails to completion items for:
 *  - Java/Kotlin: `R.drawable.<caret>`, `R.mipmap.<caret>`, also `com.lib.R.drawable.<caret>`.
 *  - XML: items whose lookup string is `@drawable/name` / `@mipmap/name`.
 *
 * Registered with `order="first"`: it lets every other contributor run via
 * [CompletionResultSet.runRemainingContributors] and re-emits each result in the same order,
 * replacing only matching elements with a [DrawableLookupDecorator]. Nothing is dropped, added
 * or reordered, and contexts that are not drawable references return immediately without
 * intercepting anything.
 *
 * No decoding here: the decorator renders thumbnails in its expensive renderer, which the platform
 * runs in the background after the popup is shown.
 */
class DrawableCompletionContributor : CompletionContributor(), DumbAware {
    override fun fillCompletionVariants(parameters: CompletionParameters, result: CompletionResultSet) {
        val file = parameters.originalFile
        val matcher = matcherFor(parameters, file) ?: return
        if (!AndroidResourceBridge.isAndroidContext(file)) return

        result.runRemainingContributors(parameters) { completionResult: CompletionResult ->
            val element = completionResult.lookupElement
            val ref = matcher(element)
            result.passResult(
                if (ref == null || ref.isFramework) completionResult
                else completionResult.withLookupElement(DrawableLookupDecorator(element, ref, file))
            )
        }
    }

    private fun matcherFor(parameters: CompletionParameters, file: PsiFile): ((LookupElement) -> ResourceRef?)? {
        if (file is XmlFile) {
            return { element -> ResourceNames.parseXmlReference(element.lookupString) }
        }
        val text = parameters.editor.document.immutableCharSequence
        val kind: DrawableKind = ResourceNames.parseCodeQualifier(ResourceNames.textBeforeIdentifier(text, parameters.offset))
            ?: return null
        // The qualifier fixes the resource type; the lookup string is the field name. This works the
        // same for Java, K1 and K2 Kotlin, and never touches LookupElement.psiElement (which can be
        // expensive to compute for K2 items).
        return { element -> element.lookupString.takeIf(::isIdentifier)?.let { ResourceRef(kind, it) } }
    }

    private fun isIdentifier(s: String): Boolean =
        s.isNotEmpty() && Character.isJavaIdentifierStart(s[0]) && s.all(Character::isJavaIdentifierPart)
}
