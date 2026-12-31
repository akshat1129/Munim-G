package com.akshat.staffregister.print

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.akshat.staffregister.domain.BillImageNames
import com.akshat.staffregister.domain.ImageResult
import java.io.File

/**
 * Saves bill images in the phone's gallery (scope 10.3): Pictures/<folder>/<YYYY-MM-DD>/Bill-<n>.png,
 * so each date shows up as a device folder. Android 10 and newer need no permission; Android 8 and 9
 * need the storage permission.
 */
class BillGallery internal constructor(
    private val context: Context,
    // Device tests use their own Pictures folder on Android 8/9, without access to shared storage.
    private val privatePictures: File?
) {
    constructor(context: Context) : this(context, null)

    fun needsPermission(): Boolean =
        privatePictures == null && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED

    /**
     * Writes [png] for bill [number] of [billDate]. [existing] is the image saved for this bill before:
     * when it is still in the same folder it is written over, so a bill never has two images there.
     * Returns the result and the image's address.
     */
    fun save(png: ByteArray, folder: String, billDate: String, number: Int, existing: String?): Pair<ImageResult, String?> {
        if (needsPermission()) return ImageResult.NO_PERMISSION to null
        return try {
            val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) saveToMediaStore(png, folder, billDate, number, existing)
            else saveToFile(png, folder, billDate, number)
            if (uri == null) ImageResult.FAILED to null else ImageResult.SAVED to uri
        } catch (e: Exception) {
            ImageResult.FAILED to null
        }
    }

    private fun saveToMediaStore(png: ByteArray, folder: String, billDate: String, number: Int, existing: String?): String? {
        val resolver = context.contentResolver
        val dir = BillImageNames.relativeDir(folder, billDate)
        // Write over this bill's earlier image if it is still there, in the same folder, and still ours.
        existing?.let { Uri.parse(it) }?.takeIf { it.scheme == "content" }?.let { old ->
            val sameDir = runCatching {
                resolver.query(old, arrayOf(MediaStore.MediaColumns.RELATIVE_PATH), null, null, null)?.use { c ->
                    c.moveToFirst() && c.getString(0) == dir
                } ?: false
            }.getOrDefault(false)
            if (sameDir) {
                val written = runCatching {
                    resolver.openOutputStream(old, "wt")?.use { it.write(png) } != null
                }.getOrDefault(false)
                if (written) return old.toString()
            }
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, BillImageNames.fileName(number))
            put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
            put(MediaStore.MediaColumns.RELATIVE_PATH, dir)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        try {
            resolver.openOutputStream(uri)?.use { it.write(png) } ?: throw IllegalStateException("no stream")
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        return uri.toString()
    }

    @Suppress("DEPRECATION")
    private fun saveToFile(png: ByteArray, folder: String, billDate: String, number: Int): String? {
        val pictures = privatePictures ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        val dir = File(pictures, "${BillImageNames.folder(folder)}/$billDate").apply { mkdirs() }
        val file = File(dir, BillImageNames.fileName(number))
        file.writeBytes(png)
        if (privatePictures == null) {
            MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf("image/png"), null)
        }
        return Uri.fromFile(file).toString()
    }

    /** Where images go, as the owner sees it in the gallery. */
    fun placeLabel(folder: String, billDate: String): String = "Pictures/${BillImageNames.folder(folder)}/$billDate"
}
