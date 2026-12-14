package dev.drawablepreview.render

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.util.concurrency.AppExecutorUtil
import dev.drawablepreview.FileFormat
import dev.drawablepreview.ResourceFile
import dev.drawablepreview.ResourceNames
import dev.drawablepreview.android.AndroidResourceBridge
import java.awt.image.BufferedImage
import java.util.concurrent.ConcurrentHashMap
import javax.swing.Icon

/**
 * Renders and caches drawable thumbnails.
 *
 * Threading contract:
 *  - [cachedIcon] is cheap and safe on any thread, including the EDT.
 *  - [renderIcon] decodes synchronously and must NOT be called on the EDT. Used from completion's
 *    expensive renderer, which the platform already runs in the background.
 *  - [requestIcon] decodes on a small bounded pool and calls back when done. Used by the project view.
 */
@Service(Service.Level.APP)
class ThumbnailService : Disposable {
    private val cache = ThumbnailCache<BufferedImage>(MAX_ENTRIES)
    private val executor = AppExecutorUtil.createBoundedApplicationPoolExecutor("Drawable Preview Renderer", 2)
    private val inFlight = ConcurrentHashMap.newKeySet<ThumbnailKey>()

    /** Returns the icon if already rendered, [NOT_RENDERABLE] if known unrenderable, `null` if unknown. */
    fun cachedIcon(file: VirtualFile, logicalSize: Int): Icon? {
        val key = keyOf(file, ThumbnailIcon.pixelSizeFor(logicalSize))
        return when (val cached = cache.get(key)) {
            null -> null
            CachedThumbnail.NotRenderable -> NOT_RENDERABLE
            is CachedThumbnail.Rendered -> ThumbnailIcon(cached.value, logicalSize)
        }
    }

    /** Synchronous render (background threads only). Returns `null` when the file cannot be previewed. */
    fun renderIcon(project: Project?, file: VirtualFile, logicalSize: Int): Icon? {
        val image = renderImage(project, file, ThumbnailIcon.pixelSizeFor(logicalSize)) ?: return null
        return ThumbnailIcon(image, logicalSize)
    }

    /** Synchronous render to at most [pixelSize] device pixels (background threads only). */
    fun renderImage(project: Project?, file: VirtualFile, pixelSize: Int): BufferedImage? {
        if (ApplicationManager.getApplication().isDispatchThread) {
            LOG.error("Drawable thumbnails must not be decoded on the EDT")
            return null
        }
        return renderCached(project, file, pixelSize)
    }

    /**
     * Schedules a background render unless one is cached or already running.
     * [onRendered] runs on a pooled thread after a new image was put into the cache.
     */
    fun requestIcon(project: Project?, file: VirtualFile, logicalSize: Int, onRendered: () -> Unit) {
        val pixelSize = ThumbnailIcon.pixelSizeFor(logicalSize)
        val key = keyOf(file, pixelSize)
        if (cache.get(key) != null || !inFlight.add(key)) return
        executor.execute {
            try {
                if (project?.isDisposed == true || !file.isValid) return@execute
                val image = renderCached(project, file, pixelSize)
                if (image != null) onRendered()
            } finally {
                inFlight.remove(key)
            }
        }
    }

    fun invalidatePath(path: String) = cache.invalidatePath(path)

    fun invalidatePathPrefix(dirPath: String) = cache.invalidatePathPrefix(dirPath)

    fun invalidateAll() = cache.clear()

    private fun renderCached(project: Project?, file: VirtualFile, pixelSize: Int): BufferedImage? {
        val key = keyOf(file, pixelSize)
        when (val cached = cache.get(key)) {
            is CachedThumbnail.Rendered -> return cached.value
            CachedThumbnail.NotRenderable -> return null
            null -> Unit
        }
        val image = try {
            renderUncached(project, file, pixelSize)
        } catch (e: ProcessCanceledException) {
            throw e // do not cache: a cancelled render is not a failed render
        } catch (e: Exception) {
            LOG.debug("Cannot render ${file.path}", e)
            null
        }
        cache.put(key, if (image != null) CachedThumbnail.Rendered(image) else CachedThumbnail.NotRenderable)
        return image
    }

    private fun renderUncached(project: Project?, file: VirtualFile, pixelSize: Int): BufferedImage? {
        if (!file.isValid || file.isDirectory) return null
        val resource = describe(file) ?: return null
        if (file.length > ThumbnailRenderer.MAX_BITMAP_BYTES) return null
        val bytes = file.contentsToByteArray()
        val colorResolver: (String) -> String? = { name ->
            if (project == null) null
            else ReadAction.computeBlocking<String?, RuntimeException> { AndroidResourceBridge.resolveColor(project, file, name) }
        }
        return ThumbnailRenderer.render(bytes, resource.format, pixelSize, colorResolver)
    }

    override fun dispose() {
        cache.clear()
    }

    companion object {
        private val LOG = logger<ThumbnailService>()
        private const val MAX_ENTRIES = 1024

        /** Project view icon size, in unscaled (logical) pixels. */
        const val ICON_SIZE = 16

        /** Completion popup icon size, in unscaled (logical) pixels. */
        const val LOOKUP_ICON_SIZE = 20

        /** Preview size in the documentation popup next to completion, in unscaled (logical) pixels. */
        const val PREVIEW_SIZE = 128

        /** Marker returned by [cachedIcon] for files known not to be previewable. Never displayed. */
        val NOT_RENDERABLE: Icon = object : Icon {
            override fun paintIcon(c: java.awt.Component?, g: java.awt.Graphics?, x: Int, y: Int) = Unit
            override fun getIconWidth() = 0
            override fun getIconHeight() = 0
        }

        fun getInstance(): ThumbnailService = service()

        fun getInstanceIfCreated(): ThumbnailService? =
            ApplicationManager.getApplication().getServiceIfCreated(ThumbnailService::class.java)

        /** Parses the drawable/mipmap folder + file name, or `null` if this is not a previewable file. */
        fun describe(file: VirtualFile): ResourceFile? {
            val parent = file.parent ?: return null
            return ResourceNames.parseResourceFile(parent.name, file.name)
        }

        /** Cheap pre-check usable on the EDT: is it worth trying to preview this file at all? */
        fun isCandidate(file: VirtualFile): Boolean {
            if (file.isDirectory) return false
            val resource = describe(file) ?: return false
            // Only `<vector>` XML can be rendered, but we cannot know without reading it; the first
            // render caches NotRenderable for other XML drawables.
            return resource.format == FileFormat.BITMAP || resource.format == FileFormat.XML
        }

        private fun keyOf(file: VirtualFile, pixelSize: Int) = ThumbnailKey(file.path, file.modificationStamp, pixelSize)
    }
}
