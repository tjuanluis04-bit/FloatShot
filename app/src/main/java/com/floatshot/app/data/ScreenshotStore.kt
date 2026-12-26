package com.floatshot.app.data

import android.content.ContentUris
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume

/** Una captura recién guardada. */
data class SavedShot(
    val uri: Uri,
    val name: String,
    val mode: CaptureMode,
    val width: Int,
    val height: Int,
)

/** Elemento de la lista de capturas recientes. */
data class ShotItem(
    val uri: Uri,
    val name: String,
    val mode: CaptureMode?,
    val addedSeconds: Long,
)

/** Guarda y lista las capturas en Imágenes/FloatShot usando MediaStore. */
object ScreenshotStore {
    const val FOLDER = "FloatShot"
    private const val JPEG_QUALITY = 95

    private val collection: Uri get() = MediaStore.Images.Media.EXTERNAL_CONTENT_URI

    suspend fun save(
        context: Context,
        bitmap: Bitmap,
        format: ImageFormat,
        mode: CaptureMode,
        suffix: String = "",
    ): SavedShot? = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        // Los recortes circulares necesitan transparencia, así que siempre van en PNG.
        val effective = if (mode == CaptureMode.CIRCLE) ImageFormat.PNG else format
        val name = buildName(mode, effective, suffix)
        try {
            val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                saveScoped(appContext, bitmap, effective, name)
            } else {
                saveLegacy(appContext, bitmap, effective, name)
            }
            uri?.let { SavedShot(it, name, mode, bitmap.width, bitmap.height) }
        } catch (e: Exception) {
            null
        }
    }

    suspend fun listRecent(context: Context, limit: Int = 12): List<ShotItem> =
        withContext(Dispatchers.IO) {
            try {
                queryRecent(context.contentResolver, limit)
            } catch (e: Exception) {
                emptyList()
            }
        }

    suspend fun delete(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.delete(uri, null, null) > 0
        } catch (e: Exception) {
            false
        }
    }

    // ---------------------------------------------------------------------------------

    @Suppress("DEPRECATION")
    private fun queryRecent(resolver: ContentResolver, limit: Int): List<ShotItem> {
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_ADDED,
        )
        val selection: String
        val selectionArgs: Array<String>
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            selection = "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?"
            selectionArgs = arrayOf("${Environment.DIRECTORY_PICTURES}/$FOLDER/%")
        } else {
            selection = "${MediaStore.Images.Media.DATA} LIKE ?"
            selectionArgs = arrayOf("%/${Environment.DIRECTORY_PICTURES}/$FOLDER/%")
        }
        val query = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, selectionArgs)
            putStringArray(
                ContentResolver.QUERY_ARG_SORT_COLUMNS,
                arrayOf(MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media._ID)
            )
            putInt(
                ContentResolver.QUERY_ARG_SORT_DIRECTION,
                ContentResolver.QUERY_SORT_DIRECTION_DESCENDING
            )
            putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
        }
        val items = ArrayList<ShotItem>()
        resolver.query(collection, projection, query, null)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
            // Android 8-10 ignora QUERY_ARG_LIMIT, así que el tope se aplica también aquí.
            while (items.size < limit && cursor.moveToNext()) {
                val name = cursor.getString(nameCol) ?: continue
                items += ShotItem(
                    uri = ContentUris.withAppendedId(collection, cursor.getLong(idCol)),
                    name = name,
                    mode = modeFromName(name),
                    addedSeconds = cursor.getLong(dateCol),
                )
            }
        }
        return items
    }

    private fun buildName(mode: CaptureMode, format: ImageFormat, suffix: String): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        return "FloatShot_${mode.key}_$stamp$suffix.${format.ext}"
    }

    /** El modo se guarda en el nombre del archivo: FloatShot_<modo>_<fecha>.<ext> */
    private fun modeFromName(name: String): CaptureMode? =
        CaptureMode.fromKey(name.split('_').getOrNull(1))

    private fun compress(bitmap: Bitmap, format: ImageFormat, out: OutputStream): Boolean {
        val compressFormat = when (format) {
            ImageFormat.PNG -> Bitmap.CompressFormat.PNG
            ImageFormat.JPG -> Bitmap.CompressFormat.JPEG
        }
        return bitmap.compress(compressFormat, JPEG_QUALITY, out)
    }

    private fun saveScoped(context: Context, bitmap: Bitmap, format: ImageFormat, name: String): Uri? {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, format.mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$FOLDER")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: return null
        return try {
            val stream = resolver.openOutputStream(uri) ?: throw IOException("sin flujo de salida")
            stream.use { out ->
                if (!compress(bitmap, format, out)) throw IOException("fallo al comprimir")
            }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun saveLegacy(
        context: Context,
        bitmap: Bitmap,
        format: ImageFormat,
        name: String,
    ): Uri? {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), FOLDER)
        if (!dir.exists() && !dir.mkdirs()) return null
        val file = File(dir, name)
        val written = FileOutputStream(file).use { out -> compress(bitmap, format, out) }
        if (!written) return null
        return suspendCancellableCoroutine<Uri?> { cont ->
            MediaScannerConnection.scanFile(
                context,
                arrayOf(file.absolutePath),
                arrayOf(format.mime)
            ) { _, uri ->
                if (cont.isActive) cont.resume(uri ?: Uri.fromFile(file))
            }
        }
    }
}
