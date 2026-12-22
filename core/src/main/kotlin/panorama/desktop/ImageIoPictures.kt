package panorama.desktop

import panorama.Pictures
import panorama.scaledSize
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import javax.imageio.stream.MemoryCacheImageOutputStream

/**
 * Pictures on a desktop, with `javax.imageio`: a JPEG or a PNG, read and scaled.
 *
 * A large picture is read at every second, third or nth pixel, the largest step that still
 * leaves it larger than asked, and then scaled by halves: a photo of a phone is so never held
 * whole in memory. What says which way up a JPEG is (EXIF's orientation) is not read: the
 * pixels are scaled as they are stored.
 */
class ImageIoPictures : Pictures {
    init {
        // No file of a cache, and no window: the service has neither.
        ImageIO.setUseCache(false)
        System.setProperty("java.awt.headless", "true")
    }

    override fun jpeg(data: ByteArray, side: Int): ByteArray? {
        val (read, full) = read(data, side) ?: return null
        // The size asked for is reckoned from the picture's own, not from what was read of it.
        val (width, height) = scaledSize(full.first, full.second, side)
        return encoded(scaled(read, width, height))
    }

    /**
     * The picture, read no larger than it needs to be to give `side` pixels, and its own width
     * and height; null when it is none.
     */
    private fun read(data: ByteArray, side: Int): Pair<BufferedImage, Pair<Int, Int>>? {
        val input = ImageIO.createImageInputStream(ByteArrayInputStream(data)) ?: return null
        input.use {
            val reader = ImageIO.getImageReaders(input).asSequence().firstOrNull() ?: return null
            try {
                reader.setInput(input, true, true)
                val full = reader.getWidth(0) to reader.getHeight(0)
                val step = maxOf(1, maxOf(full.first, full.second) / side)
                val param = reader.defaultReadParam
                if (step > 1) param.setSourceSubsampling(step, step, 0, 0)
                return reader.read(0, param) to full
            } catch (_: Exception) {
                return null
            } finally {
                reader.dispose()
            }
        }
    }

    /** `image` at `width` by `height`, on white where it is see-through, as a JPEG takes it. */
    private fun scaled(image: BufferedImage, width: Int, height: Int): BufferedImage {
        var current = image
        // By halves while it is more than twice too large, so that every pixel counts.
        while (current.width >= width * 2 && current.height >= height * 2) {
            current = drawn(current, maxOf(width, current.width / 2), maxOf(height, current.height / 2))
        }
        return drawn(current, width, height)
    }

    private fun drawn(image: BufferedImage, width: Int, height: Int): BufferedImage {
        val out = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = out.createGraphics()
        try {
            g.color = Color.WHITE
            g.fillRect(0, 0, width, height)
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g.drawImage(image, 0, 0, width, height, null)
        } finally {
            g.dispose()
        }
        return out
    }

    private fun encoded(image: BufferedImage): ByteArray {
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        try {
            val param = writer.defaultWriteParam
            param.compressionMode = ImageWriteParam.MODE_EXPLICIT
            param.compressionQuality = 0.85f
            val out = ByteArrayOutputStream()
            MemoryCacheImageOutputStream(out).use { stream ->
                writer.output = stream
                writer.write(null, IIOImage(image, null, null), param)
            }
            return out.toByteArray()
        } finally {
            writer.dispose()
        }
    }
}
