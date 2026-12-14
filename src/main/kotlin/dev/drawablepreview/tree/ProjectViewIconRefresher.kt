package dev.drawablepreview.tree

import com.intellij.ide.projectView.ProjectView
import com.intellij.openapi.application.EDT
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
import com.intellij.ui.IconDeferrer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Coalesces "a thumbnail became available" notifications into one project view refresh,
 * so opening a folder with hundreds of drawables triggers a handful of refreshes, not hundreds.
 */
@Service(Service.Level.PROJECT)
class ProjectViewIconRefresher(private val project: Project, scope: CoroutineScope) {
    private val requests = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    init {
        @OptIn(FlowPreview::class)
        scope.launch {
            requests.debounce(REFRESH_DELAY_MS).collect {
                withContext(Dispatchers.EDT) {
                    if (!project.isDisposed) {
                        // PsiFile icons go through the platform's deferred-icon cache, which may still
                        // hold the default icon we returned before the thumbnail existed.
                        IconDeferrer.getInstance().clearCache()
                        ProjectView.getInstance(project).refresh()
                    }
                }
            }
        }
    }

    fun requestRefresh() {
        requests.tryEmit(Unit)
    }

    companion object {
        private const val REFRESH_DELAY_MS = 250L

        /** Refreshes every open project's view, e.g. after colors changed. */
        fun requestRefreshAll() {
            for (project in ProjectManager.getInstance().openProjects) getInstance(project)?.requestRefresh()
        }

        fun getInstance(project: Project): ProjectViewIconRefresher? =
            if (project.isDisposed) null else project.getService(ProjectViewIconRefresher::class.java)
    }
}
