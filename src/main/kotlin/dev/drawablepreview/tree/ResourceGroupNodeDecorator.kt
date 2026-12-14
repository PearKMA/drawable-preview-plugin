package dev.drawablepreview.tree

import com.intellij.ide.projectView.PresentationData
import com.intellij.ide.projectView.ProjectViewNode
import com.intellij.ide.projectView.ProjectViewNodeDecorator
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiFile
import dev.drawablepreview.DensitySelector
import dev.drawablepreview.render.ThumbnailService

/**
 * The Android view groups density variants of one resource into a single node
 * (`ic_launcher (5)`, Android's `AndroidResGroupNode`). That node sets a folder-like icon itself
 * and does not ask `FileIconProvider`, so it is decorated here.
 *
 * Detection is structural (a node whose value is a list of drawable/mipmap files with one
 * resource name), so no internal Android class is referenced. Single-file nodes are left to
 * [DrawableFileIconProvider].
 */
class ResourceGroupNodeDecorator : ProjectViewNodeDecorator, DumbAware {
    override fun decorate(node: ProjectViewNode<*>, data: PresentationData) {
        val files = groupFiles(node) ?: return
        val project = node.project ?: return
        val service = ThumbnailService.getInstance()
        val ordered = DensitySelector.sort(files) { ThumbnailService.describe(it)?.qualifiers.orEmpty() }
        for (file in ordered) {
            val cached = service.cachedIcon(file, ThumbnailService.ICON_SIZE)
            when {
                cached === ThumbnailService.NOT_RENDERABLE -> continue // try the next density
                cached != null -> {
                    data.setIcon(cached)
                    return
                }
                else -> {
                    // Unknown yet: render in the background; the refresh re-runs this decorator.
                    service.requestIcon(project, file, ThumbnailService.ICON_SIZE) {
                        ProjectViewIconRefresher.getInstance(project)?.requestRefresh()
                    }
                    return
                }
            }
        }
    }

    private fun groupFiles(node: ProjectViewNode<*>): List<VirtualFile>? {
        val value = node.value as? List<*> ?: return null
        if (value.size < 2) return null
        val files = value.map { (it as? PsiFile)?.virtualFile ?: return null }
        val names = files.map { ThumbnailService.describe(it)?.name ?: return null }
        if (names.toSet().size != 1 || !files.all(ThumbnailService::isCandidate)) return null
        return files
    }
}
