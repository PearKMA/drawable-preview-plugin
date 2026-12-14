package dev.drawablepreview.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ThumbnailCacheTest {
    private fun key(path: String, stamp: Long = 1, size: Int = 32) = ThumbnailKey(path, stamp, size)

    @Test
    fun `stores rendered and not renderable results`() {
        val cache = ThumbnailCache<String>(10)
        cache.put(key("/a.png"), CachedThumbnail.Rendered("A"))
        cache.put(key("/shape.xml"), CachedThumbnail.NotRenderable)
        assertEquals(CachedThumbnail.Rendered("A"), cache.get(key("/a.png")))
        assertSame(CachedThumbnail.NotRenderable, cache.get(key("/shape.xml")))
    }

    @Test
    fun `modification stamp and size are part of the key`() {
        val cache = ThumbnailCache<String>(10)
        cache.put(key("/a.png", stamp = 1), CachedThumbnail.Rendered("old"))
        assertNull(cache.get(key("/a.png", stamp = 2)))
        assertNull(cache.get(key("/a.png", size = 64)))
    }

    @Test
    fun `evicts least recently used`() {
        val cache = ThumbnailCache<String>(2)
        cache.put(key("/1"), CachedThumbnail.Rendered("1"))
        cache.put(key("/2"), CachedThumbnail.Rendered("2"))
        cache.get(key("/1")) // touch 1 -> 2 is eldest
        cache.put(key("/3"), CachedThumbnail.Rendered("3"))
        assertEquals(2, cache.size())
        assertNull(cache.get(key("/2")))
        assertEquals(CachedThumbnail.Rendered("1"), cache.get(key("/1")))
        assertEquals(CachedThumbnail.Rendered("3"), cache.get(key("/3")))
    }

    @Test
    fun `invalidate path removes all versions and sizes`() {
        val cache = ThumbnailCache<String>(10)
        cache.put(key("/a.png", 1, 16), CachedThumbnail.Rendered("x"))
        cache.put(key("/a.png", 2, 32), CachedThumbnail.Rendered("y"))
        cache.put(key("/b.png"), CachedThumbnail.Rendered("z"))
        cache.invalidatePath("/a.png")
        assertEquals(1, cache.size())
    }

    @Test
    fun `invalidate prefix removes folder content only`() {
        val cache = ThumbnailCache<String>(10)
        cache.put(key("/res/drawable/a.png"), CachedThumbnail.Rendered("a"))
        cache.put(key("/res/drawable-hdpi/a.png"), CachedThumbnail.Rendered("b"))
        cache.invalidatePathPrefix("/res/drawable")
        assertNull(cache.get(key("/res/drawable/a.png")))
        assertEquals(CachedThumbnail.Rendered("b"), cache.get(key("/res/drawable-hdpi/a.png")))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects non positive capacity`() {
        ThumbnailCache<String>(0)
    }
}
