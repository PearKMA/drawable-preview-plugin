package dev.drawablepreview.android

import com.android.ide.common.rendering.api.ResourceNamespace
import com.android.ide.common.resources.ResourceItem
import com.android.resources.ResourceType
import com.android.tools.idea.res.StudioResourceRepositoryManager
import com.android.tools.idea.util.toVirtualFile
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import dev.drawablepreview.DrawableKind
import org.jetbrains.android.facet.AndroidFacet
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The ONLY place that touches Android plugin APIs that are internal or not covered by any
 * compatibility promise. When an Android Studio update breaks the plugin, fix it here.
 *
 * APIs used (all from the bundled `org.jetbrains.android` plugin):
 *  - [AndroidFacet.getInstance] (android-common.jar) — stable in practice, but not an official API.
 *  - [StudioResourceRepositoryManager.getAppResources] (android.jar) — internal, Studio-only.
 *  - `com.android.tools.idea.util.toVirtualFile(PathString)` (android.jar, FileExtensions.kt) — internal.
 *  - `ResourceItem` / `ResourceNamespace` / `ResourceType` come from sdk-common/layoutlib-api,
 *    which are public Android tooling libraries.
 *
 * Every entry point catches [LinkageError] (removed/changed class or method) and degrades to
 * "no preview" instead of breaking completion or the project view. The error is logged once.
 *
 * All methods must be called inside a read action, never on the EDT for the repository lookups
 * (the first access to a module's resource repository can be slow).
 */
object AndroidResourceBridge {
    private val LOG = logger<AndroidResourceBridge>()
    private val linkageErrorReported = AtomicBoolean(false)

    /** True if [element] belongs to a module with an Android facet. */
    fun isAndroidContext(element: PsiElement): Boolean = guarded(false) {
        AndroidFacet.getInstance(element) != null
    }

    /** True if [file] belongs to a module with an Android facet. */
    fun isAndroidFile(project: Project, file: VirtualFile): Boolean = guarded(false) {
        AndroidFacet.getInstance(file, project) != null
    }

    /** All files of resource [kind]/[name] visible from [context]'s module (module + dependencies + AARs). */
    fun findResourceFiles(context: PsiElement, kind: DrawableKind, name: String): List<VirtualFile> = guarded(emptyList()) {
        val facet = AndroidFacet.getInstance(context) ?: return@guarded emptyList()
        findFiles(facet, kind, name)
    }

    /** Same as [findResourceFiles] with a file as the context. */
    fun findResourceFiles(project: Project, contextFile: VirtualFile, kind: DrawableKind, name: String): List<VirtualFile> =
        guarded(emptyList()) {
            val facet = AndroidFacet.getInstance(contextFile, project) ?: return@guarded emptyList()
            findFiles(facet, kind, name)
        }

    /**
     * Resolves `@color/[name]` to a literal color (`#RRGGBB`/`#AARRGGBB`...) in the module of [contextFile].
     * Follows `@color/` aliases a few levels deep. Returns `null` for color state lists, theme
     * attributes or anything unresolvable.
     */
    fun resolveColor(project: Project, contextFile: VirtualFile, name: String): String? = guarded(null) {
        val facet = AndroidFacet.getInstance(contextFile, project) ?: return@guarded null
        val repo = StudioResourceRepositoryManager.getAppResources(facet)
        var current = name
        repeat(MAX_COLOR_ALIAS_DEPTH) {
            val items: List<ResourceItem> = repo.getResources(ResourceNamespace.RES_AUTO, ResourceType.COLOR, current)
            // Prefer the default configuration (no qualifiers) over night/etc.
            val item = items.minByOrNull { it.configuration.qualifierString.length } ?: return@guarded null
            if (item.isFileBased) return@guarded null // <selector> color state list
            val value = item.resourceValue?.value?.trim() ?: return@guarded null
            when {
                value.startsWith("#") -> return@guarded value
                value.startsWith("@color/") -> current = value.removePrefix("@color/")
                else -> return@guarded null
            }
        }
        null
    }

    private fun findFiles(facet: AndroidFacet, kind: DrawableKind, name: String): List<VirtualFile> {
        val type = when (kind) {
            DrawableKind.DRAWABLE -> ResourceType.DRAWABLE
            DrawableKind.MIPMAP -> ResourceType.MIPMAP
        }
        val repo = StudioResourceRepositoryManager.getAppResources(facet)
        return repo.getResources(ResourceNamespace.RES_AUTO, type, name)
            .asSequence()
            .filter { it.isFileBased }
            .mapNotNull { it.source?.toVirtualFile() }
            .distinct()
            .toList()
    }

    private inline fun <T> guarded(default: T, block: () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e // includes ProcessCanceledException
    } catch (e: LinkageError) {
        if (linkageErrorReported.compareAndSet(false, true)) {
            LOG.warn("Android plugin API changed; drawable previews are disabled. Update AndroidResourceBridge.", e)
        }
        default
    } catch (e: Exception) {
        LOG.debug("Android resource lookup failed", e)
        default
    }

    private const val MAX_COLOR_ALIAS_DEPTH = 4
}
