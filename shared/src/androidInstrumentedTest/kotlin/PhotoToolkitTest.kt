import android.content.ContentUris
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.ExifInterface
import android.net.Uri
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class PhotoToolkitTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val resolver = context.contentResolver
    private val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    private fun ids(): Set<Long> = mutableSetOf<Long>().apply {
        resolver.query(collection, arrayOf(MediaStore.Images.Media._ID), null, null, null)?.use {
            while (it.moveToNext()) add(it.getLong(0))
        } ?: error("Cannot query images")
    }
    private fun fixture(file: File, w: Int, h: Int, noisy: Boolean = false) {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            val random = java.util.Random(123)
            val pixels = IntArray(w * h) { i ->
                if (noisy) Color.rgb(random.nextInt(256), random.nextInt(256), random.nextInt(256))
                else if (i / w < h / 2) {
                    if (i % w < w / 2) Color.RED else Color.GREEN
                } else if (i % w < w / 2) Color.BLUE else Color.YELLOW
            }
            bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
            assertTrue(file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 100, it) })
        } finally { bitmap.recycle() }
        ExifInterface(file.absolutePath).apply {
            setAttribute(ExifInterface.TAG_MAKE, "CleanKit test camera")
            setAttribute(ExifInterface.TAG_GPS_LATITUDE, "52/1,0/1,0/1")
            setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
            setAttribute(ExifInterface.TAG_GPS_LONGITUDE, "21/1,0/1,0/1")
            setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, "E")
            saveAttributes()
        }
    }
    private fun verify(op: MediaWorkshopOp, width: Int = 320, height: Int = 240,
                       expectedW: Int = width, expectedH: Int = height,
                       mime: String = "image/jpeg", noisy: Boolean = false,
                       prepare: ((File) -> Unit)? = null,
                       inspect: (Bitmap, ByteArray, ByteArray) -> Unit = { _, _, _ -> }) = runBlocking {
        val input = File.createTempFile("photo_test_", ".jpg", context.cacheDir)
        val before = ids()
        var output: Uri? = null
        try {
            if (prepare == null) fixture(input, width, height, noisy) else prepare(input)
            val original = input.readBytes()
            val (status, name) = executePhotoOp(context, Uri.fromFile(input), op)
            assertEquals(op.name, WorkshopStatus.SUCCESS, status)
            assertNotNull(name)
            val added = ids() - before
            assertEquals("Expected one new image", 1, added.size)
            val uri = ContentUris.withAppendedId(collection, added.single())
            output = uri
            resolver.query(uri, arrayOf(MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.MIME_TYPE, MediaStore.Images.Media.IS_PENDING), null, null, null)?.use {
                assertTrue(it.moveToFirst())
                assertEquals(name, it.getString(0))
                assertEquals(mime, it.getString(1))
                assertEquals(0, it.getInt(2))
            } ?: error("Missing output row")
            val bytes = checkNotNull(resolver.openInputStream(uri)).use { it.readBytes() }
            val options = BitmapFactory.Options()
            val bitmap = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
            try {
                assertEquals(mime, options.outMimeType)
                assertEquals(expectedW, bitmap.width)
                assertEquals(expectedH, bitmap.height)
                assertArrayEquals("Original modified", original, input.readBytes())
                inspect(bitmap, bytes, original)
            } finally { bitmap.recycle() }
        } finally {
            output?.let { resolver.delete(it, null, null) }
            // Remove only newly created CleanKit images if an assertion failed before output lookup.
            for (id in ids() - before) {
                val uri = ContentUris.withAppendedId(collection, id)
                val name = resolver.query(uri, arrayOf(MediaStore.Images.Media.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
                if (name != null && listOf("CleanKit_PHOTO_", "CleanPhoto_", "LitePhoto_").any { name.startsWith(it) }) resolver.delete(uri, null, null)
            }
            input.delete()
        }
    }
    private fun corners(bitmap: Bitmap, vararg colors: Int) {
        val x = bitmap.width / 4
        val y = bitmap.height / 4
        val actual = listOf(bitmap.getPixel(x,y), bitmap.getPixel(bitmap.width-1-x,y),
            bitmap.getPixel(x,bitmap.height-1-y), bitmap.getPixel(bitmap.width-1-x,bitmap.height-1-y))
        for ((i, c) in actual.withIndex()) {
            val expected = colors[i]
            assertTrue("Corner $i color mismatch", kotlin.math.abs(Color.red(c)-Color.red(expected)) < 45 &&
                kotlin.math.abs(Color.green(c)-Color.green(expected)) < 45 && kotlin.math.abs(Color.blue(c)-Color.blue(expected)) < 45)
        }
    }
    @Test fun cleanExif() = verify(MediaWorkshopOp.CLEAN_PHOTO_EXIF) { b, bytes, original ->
        val source = ExifInterface(original.inputStream())
        assertEquals("CleanKit test camera", source.getAttribute(ExifInterface.TAG_MAKE))
        assertNotNull(source.getAttribute(ExifInterface.TAG_GPS_LATITUDE))
        val exif = ExifInterface(bytes.inputStream())
        assertNull(exif.getAttribute(ExifInterface.TAG_MAKE))
        assertNull(exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE))
        assertNull(exif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE))
        corners(b, Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW)
    }
    @Test fun compress() = verify(MediaWorkshopOp.COMPRESS_PHOTO, 2400, 1800, 1600, 1200, noisy = true) { _, bytes, original -> assertTrue(bytes.size < original.size) }
    @Test fun quality50() = verify(MediaWorkshopOp.PHOTO_QUALITY_50, noisy = true) { _, bytes, original -> assertTrue(bytes.size < original.size) }
    @Test fun quality90() = verify(MediaWorkshopOp.PHOTO_QUALITY_90, noisy = true) { _, bytes, original -> assertTrue(bytes.size < original.size) }
    @Test fun rotate90() = verify(MediaWorkshopOp.PHOTO_ROTATE_90, expectedW = 240, expectedH = 320) { b, _, _ -> corners(b, Color.BLUE, Color.RED, Color.YELLOW, Color.GREEN) }
    @Test fun rotate180() = verify(MediaWorkshopOp.PHOTO_ROTATE_180) { b, _, _ -> corners(b, Color.YELLOW, Color.BLUE, Color.GREEN, Color.RED) }
    @Test fun rotate270() = verify(MediaWorkshopOp.PHOTO_ROTATE_270, expectedW = 240, expectedH = 320) { b, _, _ -> corners(b, Color.GREEN, Color.YELLOW, Color.RED, Color.BLUE) }
    @Test fun flipHorizontal() = verify(MediaWorkshopOp.PHOTO_FLIP_H) { b, _, _ -> corners(b, Color.GREEN, Color.RED, Color.YELLOW, Color.BLUE) }
    @Test fun flipVertical() = verify(MediaWorkshopOp.PHOTO_FLIP_V) { b, _, _ -> corners(b, Color.BLUE, Color.YELLOW, Color.RED, Color.GREEN) }
    @Test fun cropSquare() = verify(MediaWorkshopOp.PHOTO_CROP_SQUARE, expectedW = 240)
    @Test fun crop43() = verify(MediaWorkshopOp.PHOTO_CROP_43, 400, 240, 320, 240)
    @Test fun crop169() = verify(MediaWorkshopOp.PHOTO_CROP_169, expectedH = 180)
    @Test fun crop916() = verify(MediaWorkshopOp.PHOTO_CROP_916, expectedW = 135)
    @Test fun resize1080() = verify(MediaWorkshopOp.PHOTO_RESIZE_1080, 2400, 1200, 1080, 540)
    @Test fun resize2160() = verify(MediaWorkshopOp.PHOTO_RESIZE_2160, 2400, 1200, 2160, 1080)
    @Test fun jpeg() = verify(MediaWorkshopOp.PHOTO_JPEG)
    @Test fun png() = verify(MediaWorkshopOp.PHOTO_PNG, mime = "image/png")
    @Test fun webp() = verify(MediaWorkshopOp.PHOTO_WEBP, mime = "image/webp")
    @Test fun noUpscale() = verify(MediaWorkshopOp.PHOTO_RESIZE_1080)
    @Test fun invalidImage() = runBlocking {
        val input = File.createTempFile("photo_invalid_", ".jpg", context.cacheDir)
        try {
            input.writeText("Not an image")
            val before = ids()
            assertEquals(WorkshopStatus.ERROR to null, executePhotoOp(context, Uri.fromFile(input), MediaWorkshopOp.PHOTO_PNG))
            assertEquals(before, ids())
        } finally { input.delete() }
    }
    private fun transparentFixture(file: File) {
        val b = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888)
        try {
            b.eraseColor(Color.TRANSPARENT)
            for (y in 0 until 240) for (x in 160 until 320) b.setPixel(x, y, Color.RED)
            assertTrue(file.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) })
        } finally { b.recycle() }
    }
    private fun checkAlpha(b: Bitmap) {
        assertEquals("Transparent area", 0, Color.alpha(b.getPixel(40, 120)))
        assertEquals("Opaque area", 255, Color.alpha(b.getPixel(280, 120)))
        assertTrue(Color.red(b.getPixel(280, 120)) > 210)
    }
    @Test fun pngTransparency() = verify(MediaWorkshopOp.PHOTO_PNG, mime = "image/png", prepare = ::transparentFixture) { b, _, _ -> checkAlpha(b) }
    @Test fun webpTransparency() = verify(MediaWorkshopOp.PHOTO_WEBP, mime = "image/webp", prepare = ::transparentFixture) { b, _, _ -> checkAlpha(b) }
    @Test fun exifOrientationPreservedVisually() = verify(MediaWorkshopOp.CLEAN_PHOTO_EXIF, expectedW = 240, expectedH = 320, prepare = { file ->
        fixture(file, 320, 240)
        ExifInterface(file.absolutePath).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }
    }) { b, bytes, _ ->
        corners(b, Color.BLUE, Color.RED, Color.YELLOW, Color.GREEN)
        val orientation = ExifInterface(bytes.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        assertTrue(orientation == ExifInterface.ORIENTATION_NORMAL || orientation == ExifInterface.ORIENTATION_UNDEFINED)
    }
    @Test fun portraitResize() = verify(MediaWorkshopOp.PHOTO_RESIZE_1080, 1200, 2400, 540, 1080)
    @Test fun panoramaResize() = verify(MediaWorkshopOp.PHOTO_RESIZE_2160, 4320, 720, 2160, 360)
    @Test fun largePhotoCompression() = verify(MediaWorkshopOp.COMPRESS_PHOTO, 4000, 3000, 1600, 1200) { _, bytes, original ->
        assertTrue("Compressed file must be smaller", bytes.size < original.size)
    }
    @Test fun portraitCrop() = verify(MediaWorkshopOp.PHOTO_CROP_169, 240, 480, 240, 135)
    @Test fun quality50SmallerThan90() {
        var size50 = 0
        verify(MediaWorkshopOp.PHOTO_QUALITY_50, noisy = true) { _, bytes, _ -> size50 = bytes.size }
        verify(MediaWorkshopOp.PHOTO_QUALITY_90, noisy = true) { _, bytes, _ -> assertTrue(bytes.size > size50) }
    }
    @Test fun repeatedProcessingNoCacheLeaks() {
        val before = context.cacheDir.walkTopDown().filter { it.isFile }.map { it.relativeTo(context.cacheDir).path }.toSet()
        repeat(3) { verify(MediaWorkshopOp.PHOTO_PNG, mime = "image/png") }
        val after = context.cacheDir.walkTopDown().filter { it.isFile }.map { it.relativeTo(context.cacheDir).path }.toSet()
        assertEquals("Unexpected cache files", emptySet<String>(), after - before)
    }
    @Test fun missingInput() = runBlocking {
        val file = File.createTempFile("photo_missing_", ".jpg", context.cacheDir)
        assertTrue(file.delete())
        val before = ids()
        assertEquals(WorkshopStatus.ERROR to null, executePhotoOp(context, Uri.fromFile(file), MediaWorkshopOp.PHOTO_PNG))
        assertEquals(before, ids())
    }

}
