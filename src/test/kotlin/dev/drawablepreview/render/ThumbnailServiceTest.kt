package dev.drawablepreview.render

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.WriteAction
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import dev.drawablepreview.tree.DrawableFileIconProvider
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO

class ThumbnailServiceTest : BasePlatformTestCase() {
    private val service get() = ThumbnailService.getInstance()

    override fun tearDown() {
        try {
            service.invalidateAll()
        } finally {
            super.tearDown()
        }
    }

    fun `test renders and caches png off the EDT`() {
        val file = createBinary("res/drawable-xxhdpi/ic_a.png", png(Color.RED))
        assertNull(service.cachedIcon(file, ThumbnailService.ICON_SIZE))

        val icon = onPool { service.renderIcon(project, file, ThumbnailService.ICON_SIZE) }
        assertNotNull(icon)
        assertInstanceOf(service.cachedIcon(file, ThumbnailService.ICON_SIZE), ThumbnailIcon::class.java)
    }

    fun `test unrenderable xml is cached as not renderable`() {
        val file = createBinary("res/drawable/bg.xml", "<shape/>".toByteArray())
        assertNull(onPool { service.renderIcon(project, file, ThumbnailService.ICON_SIZE) })
        assertSame(ThumbnailService.NOT_RENDERABLE, service.cachedIcon(file, ThumbnailService.ICON_SIZE))
    }

    fun `test content change invalidates the cached thumbnail`() {
        val file = createBinary("res/drawable/ic_b.png", png(Color.RED))
        onPool { service.renderIcon(project, file, ThumbnailService.ICON_SIZE) }
        assertNotNull(service.cachedIcon(file, ThumbnailService.ICON_SIZE))

        WriteAction.runAndWait<Exception> { file.setBinaryContent(png(Color.BLUE)) }
        // New modification stamp -> new key; listener also dropped the old entry.
        assertNull(service.cachedIcon(file, ThumbnailService.ICON_SIZE))
    }

    fun `test files outside drawable folders are ignored`() {
        val file = createBinary("res/layout/main.xml", "<LinearLayout/>".toByteArray())
        assertFalse(ThumbnailService.isCandidate(file))
        assertNull(DrawableFileIconProvider().getIcon(file, 0, project))
    }

    fun `test file icon provider never decodes synchronously and serves the cache afterwards`() {
        val file = createBinary("res/mipmap-xhdpi/ic_launcher.png", png(Color.GREEN))
        val provider = DrawableFileIconProvider()
        // First call: nothing cached -> default icon, background render scheduled.
        assertNull(provider.getIcon(file, 0, project))
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (service.cachedIcon(file, ThumbnailService.ICON_SIZE) == null && System.nanoTime() < deadline) {
            Thread.sleep(20)
        }
        assertInstanceOf(provider.getIcon(file, 0, project), ThumbnailIcon::class.java)
    }

    private fun createBinary(path: String, bytes: ByteArray): VirtualFile {
        val file = myFixture.tempDirFixture.createFile(path)
        WriteAction.runAndWait<Exception> { file.setBinaryContent(bytes) }
        return file
    }

    private fun <T> onPool(block: () -> T): T =
        ApplicationManager.getApplication().executeOnPooledThread<T> { block() }.get(10, TimeUnit.SECONDS)

    private fun png(color: Color): ByteArray {
        val img = BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.color = color
        g.fillRect(0, 0, 64, 64)
        g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
    }
}
