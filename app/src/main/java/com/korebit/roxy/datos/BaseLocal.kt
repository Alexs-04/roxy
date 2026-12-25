package com.korebit.roxy.datos

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import com.korebit.roxy.shared.Categoria
import kotlinx.coroutines.flow.Flow

/** `porSubir` marca lo que el servidor todavía no conoce. */
@Entity(tableName = "tipo_importe")
data class TipoImporteLocal(
    @PrimaryKey val id: String,
    val nombre: String,
    val categoria: Categoria,
    @ColumnInfo("valor_centavos") val valorCentavos: Long,
    val activo: Boolean,
    /** Nombre del archivo dentro de la carpeta de fotos. */
    @ColumnInfo("foto_archivo") val fotoArchivo: String? = null,
    /** Versión de la foto que tiene el servidor. */
    @ColumnInfo("foto_actualizada_en") val fotoActualizadaEn: Long? = null,
    @ColumnInfo("foto_por_subir") val fotoPorSubir: Boolean = false,
    @ColumnInfo("foto_por_bajar") val fotoPorBajar: Boolean = false,
    @ColumnInfo("por_subir") val porSubir: Boolean = false,
    /** Aumenta con cada edición; evita dar por subido un cambio hecho mientras se subía el anterior. */
    val version: Int = 0,
)

@Entity(tableName = "comprobante", indices = [Index("codigo", unique = true), Index("creado_en")])
data class ComprobanteLocal(
    @PrimaryKey val id: String,
    val codigo: String,
    @ColumnInfo("creado_en") val creadoEn: Long,
    @ColumnInfo("vence_en") val venceEn: Long?,
    /** Dinero que falta devolver. Se guarda calculado para poder filtrar y sumar en SQL. */
    @ColumnInfo("por_devolver_centavos") val porDevolverCentavos: Long,
    @ColumnInfo("por_subir") val porSubir: Boolean,
)

@Entity(
    tableName = "renglon",
    primaryKeys = ["comprobante_id", "posicion"],
    foreignKeys = [
        ForeignKey(ComprobanteLocal::class, ["id"], ["comprobante_id"], onDelete = ForeignKey.CASCADE),
    ],
)
data class RenglonLocal(
    @ColumnInfo("comprobante_id") val comprobanteId: String,
    val posicion: Int,
    @ColumnInfo("tipo_importe_id") val tipoImporteId: String,
    val nombre: String,
    @ColumnInfo("valor_centavos") val valorCentavos: Long,
    val cantidad: Int,
)

@Entity(
    tableName = "devolucion",
    foreignKeys = [
        ForeignKey(ComprobanteLocal::class, ["id"], ["comprobante_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("comprobante_id")],
)
data class DevolucionLocal(
    @PrimaryKey val id: String,
    @ColumnInfo("comprobante_id") val comprobanteId: String,
    @ColumnInfo("devuelto_en") val devueltoEn: Long,
    @ColumnInfo("aceptar_vencido") val aceptarVencido: Boolean = false,
    @ColumnInfo("por_subir") val porSubir: Boolean = false,
    /** Otro teléfono ya había devuelto esos envases. No cuenta, pero se conserva para que se vea. */
    val rechazada: Boolean = false,
)

@Entity(
    tableName = "pieza_devuelta",
    primaryKeys = ["devolucion_id", "renglon"],
    foreignKeys = [
        ForeignKey(DevolucionLocal::class, ["id"], ["devolucion_id"], onDelete = ForeignKey.CASCADE),
    ],
)
data class PiezaLocal(
    @ColumnInfo("devolucion_id") val devolucionId: String,
    val renglon: Int,
    val cantidad: Int,
)

/** La cuenta a la que pertenecen los datos de este teléfono; a lo mucho hay una. */
@Entity(tableName = "cuenta")
data class CuentaLocal(
    @ColumnInfo("vendedor_id") val vendedorId: String,
    val negocio: String,
    val correo: String,
    /** Última revisión recibida del servidor. */
    val revision: Long = 0,
    @PrimaryKey val id: Int = 0,
)

data class DevolucionCompleta(
    @Embedded val devolucion: DevolucionLocal,
    @Relation(parentColumn = "id", entityColumn = "devolucion_id") val piezas: List<PiezaLocal>,
)

data class ComprobanteCompleto(
    @Embedded val comprobante: ComprobanteLocal,
    @Relation(parentColumn = "id", entityColumn = "comprobante_id") val renglones: List<RenglonLocal>,
    @Relation(entity = DevolucionLocal::class, parentColumn = "id", entityColumn = "comprobante_id")
    val devoluciones: List<DevolucionCompleta>,
)

data class Resumen(val centavos: Long, val comprobantes: Int)

@Dao
interface RoxyDao {
    // Catálogo
    @Query("SELECT * FROM tipo_importe ORDER BY nombre COLLATE NOCASE")
    fun catalogo(): Flow<List<TipoImporteLocal>>

    @Query("SELECT * FROM tipo_importe WHERE id = :id")
    suspend fun tipo(id: String): TipoImporteLocal?

    @Query("SELECT * FROM tipo_importe WHERE por_subir")
    suspend fun tiposPorSubir(): List<TipoImporteLocal>

    @Query("SELECT * FROM tipo_importe WHERE foto_por_subir")
    suspend fun fotosPorSubir(): List<TipoImporteLocal>

    @Query("SELECT * FROM tipo_importe WHERE foto_por_bajar")
    suspend fun fotosPorBajar(): List<TipoImporteLocal>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun sembrar(tipos: List<TipoImporteLocal>)

    @Upsert
    suspend fun guardar(tipo: TipoImporteLocal)

    @Query("UPDATE tipo_importe SET por_subir = 0 WHERE id = :id AND version = :version")
    suspend fun tipoSubido(id: String, version: Int)

    @Query(
        "UPDATE tipo_importe SET foto_por_subir = 0, foto_actualizada_en = :actualizadaEn " +
            "WHERE id = :id AND foto_archivo = :archivo",
    )
    suspend fun fotoSubida(id: String, archivo: String, actualizadaEn: Long?)

    @Query(
        "UPDATE tipo_importe SET foto_por_bajar = 0, foto_archivo = :archivo " +
            "WHERE id = :id AND NOT foto_por_subir",
    )
    suspend fun fotoBajada(id: String, archivo: String): Int

    // Comprobantes
    @Query("SELECT COALESCE(SUM(por_devolver_centavos), 0) AS centavos, COUNT(*) AS comprobantes FROM comprobante WHERE por_devolver_centavos > 0")
    fun resumen(): Flow<Resumen>

    @Transaction
    @Query(
        "SELECT * FROM comprobante WHERE (por_devolver_centavos > 0) = :pendientes AND codigo LIKE '%' || :codigo || '%' " +
            "ORDER BY creado_en DESC LIMIT :limite",
    )
    fun comprobantes(pendientes: Boolean, codigo: String, limite: Int): Flow<List<ComprobanteCompleto>>

    @Transaction
    @Query("SELECT * FROM comprobante WHERE id = :id")
    fun observarComprobante(id: String): Flow<ComprobanteCompleto?>

    @Transaction
    @Query("SELECT * FROM comprobante WHERE id = :id")
    suspend fun comprobante(id: String): ComprobanteCompleto?

    @Query("SELECT id FROM comprobante WHERE codigo = :codigo")
    suspend fun idPorCodigo(codigo: String): String?

    @Transaction
    @Query("SELECT * FROM comprobante WHERE por_subir ORDER BY creado_en")
    suspend fun comprobantesPorSubir(): List<ComprobanteCompleto>

    @Upsert
    suspend fun guardar(comprobante: ComprobanteLocal)

    @Upsert
    suspend fun guardarRenglones(renglones: List<RenglonLocal>)

    @Query("UPDATE comprobante SET por_subir = 0 WHERE id = :id")
    suspend fun comprobanteSubido(id: String)

    @Query("UPDATE comprobante SET por_devolver_centavos = :centavos WHERE id = :id")
    suspend fun actualizarPorDevolver(id: String, centavos: Long)

    // Devoluciones
    @Transaction
    @Query("SELECT * FROM devolucion WHERE por_subir ORDER BY devuelto_en")
    suspend fun devolucionesPorSubir(): List<DevolucionCompleta>

    @Upsert
    suspend fun guardar(devolucion: DevolucionLocal)

    @Upsert
    suspend fun guardarPiezas(piezas: List<PiezaLocal>)

    @Query("UPDATE devolucion SET por_subir = 0, rechazada = :rechazada WHERE id = :id")
    suspend fun devolucionResuelta(id: String, rechazada: Boolean)

    // Cuenta
    @Query("SELECT * FROM cuenta")
    fun observarCuenta(): Flow<CuentaLocal?>

    @Query("SELECT * FROM cuenta")
    suspend fun cuenta(): CuentaLocal?

    @Upsert
    suspend fun guardar(cuenta: CuentaLocal)

    @Query("UPDATE cuenta SET revision = :revision")
    suspend fun avanzarRevision(revision: Long)

    @Query("DELETE FROM comprobante")
    suspend fun borrarComprobantes()

    @Query("DELETE FROM tipo_importe")
    suspend fun borrarCatalogo()

    @Query("DELETE FROM cuenta")
    suspend fun borrarCuenta()

    @Query(
        "SELECT (SELECT COUNT(*) FROM tipo_importe WHERE por_subir OR foto_por_subir) + " +
            "(SELECT COUNT(*) FROM comprobante WHERE por_subir) + (SELECT COUNT(*) FROM devolucion WHERE por_subir)",
    )
    fun cambiosPorSubir(): Flow<Int>
}

@Database(
    entities = [
        TipoImporteLocal::class,
        ComprobanteLocal::class,
        RenglonLocal::class,
        DevolucionLocal::class,
        PiezaLocal::class,
        CuentaLocal::class,
    ],
    version = 1,
)
abstract class BaseLocal : RoomDatabase() {
    abstract fun dao(): RoxyDao
}
