package dev.drawablepreview.tree

import com.intellij.ide.FileIconProvider
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import dev.drawablepreview.render.ThumbnailService
import javax.swing.Icon

/**
 * Replaces the file icon of `res/drawable*` and `res/mipmap*` files with a thumbnail.
 *
 * `FileIconProvider` is used (rather than `ProjectViewNodeDecorator`) because every view that
 * shows a file icon goes through `IconUtil.getIcon` -> `FileIconProvider`: the Project view, the
 * Android view's resource nodes, editor tabs, Recent Files, Search Everywhere, etc.
 *
 * Never decodes here (this may be called on the EDT): returns the cached thumbnail, or `null`
 * (= default icon) and schedules a background render followed by a coalesced view refresh.
 */
class DrawableFileIconProvider : FileIconProvider, DumbAware {
    override fun getIcon(file: VirtualFile, flags: Int, project: Project?): Icon? {
        if (!ThumbnailService.isCandidate(file)) return null
        val service = ThumbnailService.getInstance()
        val cached = service.cachedIcon(file, ThumbnailService.ICON_SIZE)
        if (cached === ThumbnailService.NOT_RENDERABLE) return null
        if (cached != null) return cached
        if (project == null || project.isDisposed) return null
        service.requestIcon(project, file, ThumbnailService.ICON_SIZE) {
            ProjectViewIconRefresher.getInstance(project)?.requestRefresh()
        }
        return null
    }
}
