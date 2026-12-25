package com.korebit.roxy.data

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.uuid.Uuid

/** Product photos, kept in the app's private storage. */
class Photos(private val context: Context, private val folder: File = File(context.filesDir, "photos")) {
    init {
        folder.mkdirs()
    }

    fun file(name: String) = File(folder, name)

    /** Every photo gets a new name so no cache can show the previous one. */
    suspend fun save(typeId: String, content: ByteArray): String = withContext(Dispatchers.IO) {
        "$typeId-${Uuid.random().toHexString().take(8)}.jpg".also { file(it).writeBytes(content) }
    }

    fun delete(name: String) {
        file(name).delete()
    }

    fun deleteAll() {
        folder.listFiles()?.forEach { it.delete() }
    }

    /** Shrinks the photo to a light JPEG, already rotated upright. `null` if it is not an image. */
    suspend fun prepare(uri: Uri): ByteArray? = withContext(Dispatchers.Default) {
        val request = ImageRequest.Builder(context).data(uri).size(MAX_SIDE).allowHardware(false).build()
        val image = (ImageLoader(context).execute(request) as? SuccessResult)?.image ?: return@withContext null
        ByteArrayOutputStream().also { image.toBitmap().compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
    }

    private companion object {
        const val MAX_SIDE = 1024
    }
}
