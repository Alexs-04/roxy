package com.korebit.roxy.datos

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

/** Fotos de los productos, guardadas en el almacenamiento privado de la app. */
class Fotos(private val contexto: Context, private val carpeta: File = File(contexto.filesDir, "fotos")) {
    init {
        carpeta.mkdirs()
    }

    fun archivo(nombre: String) = File(carpeta, nombre)

    /** Cada foto usa un nombre nuevo para que ninguna caché muestre la anterior. */
    suspend fun guardar(tipoId: String, contenido: ByteArray): String = withContext(Dispatchers.IO) {
        "$tipoId-${Uuid.random().toHexString().take(8)}.jpg".also { archivo(it).writeBytes(contenido) }
    }

    fun borrar(nombre: String) {
        archivo(nombre).delete()
    }

    fun borrarTodas() {
        carpeta.listFiles()?.forEach { it.delete() }
    }

    /** Reduce la foto a un JPEG ligero, ya derecho según su orientación. `null` si no es una imagen. */
    suspend fun preparar(uri: Uri): ByteArray? = withContext(Dispatchers.Default) {
        val peticion = ImageRequest.Builder(contexto).data(uri).size(LADO_MAXIMO).allowHardware(false).build()
        val imagen = (ImageLoader(contexto).execute(peticion) as? SuccessResult)?.image ?: return@withContext null
        ByteArrayOutputStream().also { imagen.toBitmap().compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
    }

    private companion object {
        const val LADO_MAXIMO = 1024
    }
}
