package dev.drawablepreview.render

import dev.drawablepreview.DrawableKind
import dev.drawablepreview.tree.ProjectViewIconRefresher
import com.intellij.openapi.vfs.newvfs.BulkFileListener
import com.intellij.openapi.vfs.newvfs.events.VFileContentChangeEvent
import com.intellij.openapi.vfs.newvfs.events.VFileEvent
import com.intellij.openapi.vfs.newvfs.events.VFileMoveEvent
import com.intellij.openapi.vfs.newvfs.events.VFilePropertyChangeEvent

/**
 * Evicts thumbnails when files change. Keys already contain the modification stamp, so this
 * mostly frees memory early; it also handles folder deletes/renames/moves (which change the
 * resource qualifiers) and `values*` changes (which can change colors used by vectors).
 */
class ThumbnailVfsListener : BulkFileListener {
    override fun after(events: List<VFileEvent>) {
        val service = ThumbnailService.getInstanceIfCreated() ?: return
        var changed = false
        for (event in events) {
            val oldPath = when (event) {
                is VFileMoveEvent -> event.oldPath
                is VFilePropertyChangeEvent -> event.oldPath
                else -> event.path
            }
            if (isValuesFile(event.path) || isValuesFile(oldPath)) {
                // Colors may have changed; vectors referencing them must be re-rendered.
                service.invalidateAll()
                ProjectViewIconRefresher.requestRefreshAll()
                return
            }
            if (isDrawablePath(event.path) || isDrawablePath(oldPath)) changed = true
            if (event is VFileContentChangeEvent) {
                service.invalidatePath(event.path)
            } else {
                service.invalidatePathPrefix(oldPath)
                service.invalidatePath(oldPath)
            }
        }
        // Tree nodes keep their old Icon object until the view is updated.
        if (changed) ProjectViewIconRefresher.requestRefreshAll()
    }

    private fun isDrawablePath(path: String): Boolean {
        val parentName = path.substringBeforeLast('/').substringAfterLast('/')
        return DrawableKind.fromFolderName(parentName) != null || DrawableKind.fromFolderName(path.substringAfterLast('/')) != null
    }

    private fun isValuesFile(path: String): Boolean {
        if (!path.endsWith(".xml")) return false
        val parentName = path.substringBeforeLast('/').substringAfterLast('/')
        return parentName == "values" || parentName.startsWith("values-")
    }
}
