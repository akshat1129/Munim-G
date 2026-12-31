package com.akshat.staffregister.print

import android.net.Uri
import android.os.Build
import android.os.Environment
import java.io.File
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.akshat.staffregister.domain.BillPrint
import com.akshat.staffregister.domain.EscPos
import com.akshat.staffregister.domain.ImageResult
import com.akshat.staffregister.domain.PaperWidth
import com.akshat.staffregister.domain.PrintLine
import com.akshat.staffregister.domain.PrintStyle
import com.akshat.staffregister.domain.ShopDetails
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Phase B3 on a real phone: drawing the bill, the printer's dots, and saving to the gallery. */
@RunWith(AndroidJUnit4::class)
class BillOutputDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val pictures = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
        requireNotNull(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES))
    } else null
    private val gallery = BillGallery(context, pictures)
    private val saved = mutableListOf<String>()

    @After fun removeTestImages() {
        saved.forEach { deleteImage(it) }
    }

    private fun deleteImage(value: String) {
        val uri = Uri.parse(value)
        if (pictures != null) {
            val file = File(requireNotNull(uri.path))
            check(file.canonicalFile.startsWith(pictures.canonicalFile))
            if (file.exists()) check(file.delete())
        } else context.contentResolver.delete(uri, null, null)
    }

    @Test fun pictureIsExactlyThePrintersWidth() {
        PaperWidth.entries.forEach { paper ->
            val bitmap = BillImage.render(BillPrint.testPage(null, paper), paper)
            assertEquals(paper.dots, bitmap.width)
            assertTrue(bitmap.height > 0)
        }
        // The gallery image: twice the size, with a margin of two characters each side.
        val big = BillImage.render(listOf(PrintLine("x")), PaperWidth.MM58, scale = 2, margin = true)
        assertEquals((384 + 48) * 2, big.width)
    }

    @Test fun largeLinesAreTwiceAsTall() {
        val one = BillImage.render(listOf(PrintLine("a")), PaperWidth.MM58).height
        val two = BillImage.render(listOf(PrintLine("a"), PrintLine("a")), PaperWidth.MM58).height
        val large = BillImage.render(listOf(PrintLine("a", PrintStyle.LARGE)), PaperWidth.MM58).height
        val lineHeight = two - one
        assertEquals(one + lineHeight, large)
    }

    @Test fun theRupeeSignIsDrawnInsideItsOwnCell() {
        // "₹" in the first cell and nothing else: every black dot lies in the first 12 dots.
        val mono = BillImage.toMono(BillImage.render(listOf(PrintLine("₹")), PaperWidth.MM58))
        var black = 0
        for (y in 0 until mono.height) for (x in 0 until mono.width) if (mono[x, y]) {
            black++
            assertTrue("dot at $x is outside the first cell", x < 14)
        }
        assertTrue("the ₹ sign printed nothing", black > 10)
    }

    @Test fun aBillBecomesPrinterCommandsInBands() {
        val shop = ShopDetails("Test Store", "1 Main Road", "12345", "Thanks")
        val lines = BillPrint.testPage(shop, PaperWidth.MM58)
        val mono = BillImage.toMono(BillImage.render(lines, PaperWidth.MM58))
        assertEquals(384, mono.width)
        val doc = EscPos.document(mono)
        val bands = doc.drop(1).dropLast(1)
        assertEquals((mono.height + EscPos.BAND_ROWS - 1) / EscPos.BAND_ROWS, bands.size)
        bands.forEach { assertEquals(48, it[4].toInt()) }
        // The picture has ink, and its top-left corner (above the first letters) is blank.
        assertTrue(bands.any { b -> b.drop(8).any { it != 0.toByte() } })
        assertFalse(mono[0, 0])
    }

    @Test fun galleryImagesGoToADateFolderAndAreWrittenOver() {
        val png = BillImage.png(BillImage.render(listOf(PrintLine("Bill #9001")), PaperWidth.MM58))
        val (first, uri) = gallery.save(png, "B3 Test Bills", "2026-12-06", 9001, existing = null)
        assertEquals(ImageResult.SAVED, first)
        assertNotNull(uri); saved += uri!!
        assertEquals("Pictures/B3 Test Bills/2026-12-06/" to "Bill-9001.png", pathOf(uri))

        // Saved again: the same image is written over, not a second copy.
        val (again, sameUri) = gallery.save(png, "B3 Test Bills", "2026-12-06", 9001, existing = uri)
        assertEquals(ImageResult.SAVED, again)
        assertEquals(uri, sameUri)

        // After the folder is renamed: a new image in the new folder; the old one stays.
        val (moved, newUri) = gallery.save(png, "B3 Test Bills 2", "2026-12-06", 9001, existing = uri)
        assertEquals(ImageResult.SAVED, moved)
        saved += newUri!!
        assertNotEquals(uri, newUri)
        assertEquals("Pictures/B3 Test Bills 2/2026-12-06/", pathOf(newUri).first)
        assertEquals("Pictures/B3 Test Bills/2026-12-06/", pathOf(uri).first)
    }

    @Test fun anImageThatWasDeletedIsSavedAfresh() {
        val png = BillImage.png(BillImage.render(listOf(PrintLine("Bill #9002")), PaperWidth.MM58))
        val (_, uri) = gallery.save(png, "B3 Test Bills", "2026-12-06", 9002, existing = null)
        deleteImage(uri!!)
        val (result, fresh) = gallery.save(png, "B3 Test Bills", "2026-12-06", 9002, existing = uri)
        assertEquals(ImageResult.SAVED, result)
        saved += fresh!!
        // File URIs reuse the original path. MediaStore assigns a new content id.
        if (pictures == null) assertNotEquals(uri, fresh) else {
            assertEquals(uri, fresh)
            org.junit.Assert.assertArrayEquals(png, File(Uri.parse(fresh).path!!).readBytes())
        }
    }

    private fun pathOf(uri: String): Pair<String, String> {
        if (pictures != null) {
            val file = File(requireNotNull(Uri.parse(uri).path))
            return "Pictures/" + file.parentFile!!.relativeTo(pictures).path + "/" to file.name
        }
        return context.contentResolver.query(
            Uri.parse(uri),
            arrayOf(MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.DISPLAY_NAME),
            null, null, null
        )!!.use { c -> c.moveToFirst(); c.getString(0) to c.getString(1) }
    }
}
