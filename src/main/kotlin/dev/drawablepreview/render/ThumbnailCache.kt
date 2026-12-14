package dev.drawablepreview.render

/**
 * Cache key: a file version (path + VFS modification stamp) at one pixel size.
 * A changed file gets a new stamp, so stale entries are never returned even before they are evicted.
 */
data class ThumbnailKey(val path: String, val modificationStamp: Long, val pixelSize: Int)

/** Result of a render attempt. [NotRenderable] is cached too, so unsupported files are not retried. */
sealed interface CachedThumbnail<out T> {
    data class Rendered<T>(val value: T) : CachedThumbnail<T>
    data object NotRenderable : CachedThumbnail<Nothing>
}

/**
 * Thread-safe, bounded LRU cache of thumbnails. All operations are O(1) except [invalidatePath]
 * and [invalidatePathPrefix], which scan the (small, bounded) map.
 */
class ThumbnailCache<T>(private val maxEntries: Int) {
    init {
        require(maxEntries > 0) { "maxEntries must be positive" }
    }

    private val map = object : LinkedHashMap<ThumbnailKey, CachedThumbnail<T>>(16, 0.75f, /* accessOrder = */ true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<ThumbnailKey, CachedThumbnail<T>>?): Boolean =
            size > maxEntries
    }

    @Synchronized
    fun get(key: ThumbnailKey): CachedThumbnail<T>? = map[key]

    @Synchronized
    fun put(key: ThumbnailKey, value: CachedThumbnail<T>) {
        map[key] = value
    }

    /** Removes every version and size of [path]. */
    @Synchronized
    fun invalidatePath(path: String) {
        map.keys.removeIf { it.path == path }
    }

    /** Removes every entry under a directory (used when a folder is deleted, moved or renamed). */
    @Synchronized
    fun invalidatePathPrefix(dirPath: String) {
        val prefix = dirPath.trimEnd('/') + "/"
        map.keys.removeIf { it.path.startsWith(prefix) || it.path == dirPath }
    }

    @Synchronized
    fun clear() = map.clear()

    @Synchronized
    fun size(): Int = map.size
}
