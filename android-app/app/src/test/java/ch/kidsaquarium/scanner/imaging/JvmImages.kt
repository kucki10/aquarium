package ch.kidsaquarium.scanner.imaging

import java.io.File
import java.io.InputStream

/**
 * Test-only JPEG/PNG IO. Android unit tests COMPILE against android.jar (which
 * has no java.awt / javax.imageio) but RUN on a full desktop JVM — so we reach
 * ImageIO through reflection. Ugly but contained.
 */
object JvmImages {

    private val imageIO = Class.forName("javax.imageio.ImageIO")

    /** Decode an image stream to an ARGB IntArray + width + height. */
    fun readArgb(stream: InputStream): Triple<IntArray, Int, Int> {
        val img = imageIO.getMethod("read", InputStream::class.java).invoke(null, stream)
            ?: error("ImageIO.read returned null")
        val c = img.javaClass
        val w = c.getMethod("getWidth").invoke(img) as Int
        val h = c.getMethod("getHeight").invoke(img) as Int
        val px = IntArray(w * h)
        c.getMethod(
            "getRGB",
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
            IntArray::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
        ).invoke(img, 0, 0, w, h, px, 0, w)
        return Triple(px, w, h)
    }

    /** Write an ARGB IntArray as a PNG file. */
    fun writePng(px: IntArray, w: Int, h: Int, file: File) {
        val biClass = Class.forName("java.awt.image.BufferedImage")
        val typeIntArgb = biClass.getField("TYPE_INT_ARGB").getInt(null)
        val img = biClass.getConstructor(
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
        ).newInstance(w, h, typeIntArgb)
        biClass.getMethod(
            "setRGB",
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
            IntArray::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
        ).invoke(img, 0, 0, w, h, px, 0, w)
        val rendered = Class.forName("java.awt.image.RenderedImage")
        imageIO.getMethod("write", rendered, String::class.java, File::class.java)
            .invoke(null, img, "png", file)
    }
}
