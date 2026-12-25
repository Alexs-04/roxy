package com.korebit.roxy.server

import com.korebit.roxy.shared.Categoria
import com.korebit.roxy.shared.Centavos
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.flywaydb.core.Flyway
import org.jetbrains.exposed.v1.core.Column
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.plus
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.time.ZoneOffset
import javax.sql.DataSource
import kotlin.time.Instant
import kotlin.time.toJavaInstant
import kotlin.time.toKotlinInstant
import kotlin.uuid.Uuid

class BaseDeDatos private constructor(private val fuente: DataSource) : AutoCloseable {
    private val base = Database.connect(fuente)

    /** JDBC bloquea el hilo, por eso cada transacción corre en [Dispatchers.IO]. */
    suspend fun <T> transaccion(bloque: JdbcTransaction.() -> T): T =
        withContext(Dispatchers.IO) { transaction(base) { bloque() } }

    override fun close() {
        (fuente as? AutoCloseable)?.close()
    }

    companion object {
        fun conectar(configuracion: Configuracion) = conectar(
            HikariDataSource(
                HikariConfig().apply {
                    jdbcUrl = configuracion.urlBase
                    username = configuracion.usuarioBase
                    password = configuracion.contrasenaBase
                },
            ),
        )

        /** Aplica las migraciones pendientes antes de aceptar consultas. */
        fun conectar(fuente: DataSource): BaseDeDatos {
            Flyway.configure().dataSource(fuente).load().migrate()
            return BaseDeDatos(fuente)
        }
    }
}

// El esquema real está en db/migration; estas tablas solo lo describen para las consultas.

object Vendedores : Table("vendedor") {
    val id = uuid("id")
    val negocio = varchar("negocio", 80)
    val correo = varchar("correo", 254)
    val contrasenaHash = text("contrasena_hash")
    val creadoEn = instante("creado_en")
    val revision = long("revision")
    override val primaryKey = PrimaryKey(id)
}

object Sesiones : Table("sesion") {
    val tokenHash = text("token_hash")
    val vendedorId = uuid("vendedor_id").references(Vendedores.id)
    val expiraEn = instante("expira_en")
    override val primaryKey = PrimaryKey(tokenHash)
}

object TiposImporte : Table("tipo_importe") {
    val id = uuid("id")
    val vendedorId = uuid("vendedor_id").references(Vendedores.id)
    val nombre = varchar("nombre", 80)
    val categoria = enumerationByName<Categoria>("categoria", 20)
    val valor = centavos("valor_centavos")
    val activo = bool("activo")
    val fotoActualizadaEn = instante("foto_actualizada_en").nullable()
    val revision = long("revision")
    override val primaryKey = PrimaryKey(vendedorId, id)
}

object FotosTipoImporte : Table("foto_tipo_importe") {
    val vendedorId = uuid("vendedor_id")
    val tipoImporteId = uuid("tipo_importe_id")
    val tipoContenido = varchar("tipo_contenido", 20)
    val contenido = binary("contenido")
    override val primaryKey = PrimaryKey(vendedorId, tipoImporteId)
}

object Comprobantes : Table("comprobante") {
    val id = uuid("id")
    val vendedorId = uuid("vendedor_id").references(Vendedores.id)
    val codigo = varchar("codigo", 9)
    val creadoEn = instante("creado_en")
    val venceEn = instante("vence_en").nullable()
    val revision = long("revision")
    override val primaryKey = PrimaryKey(id)
}

object Renglones : Table("renglon") {
    val comprobanteId = uuid("comprobante_id").references(Comprobantes.id)
    val posicion = integer("posicion")
    val tipoImporteId = uuid("tipo_importe_id")
    val nombre = varchar("nombre", 80)
    val valor = centavos("valor_centavos")
    val cantidad = integer("cantidad")
    override val primaryKey = PrimaryKey(comprobanteId, posicion)
}

object Devoluciones : Table("devolucion") {
    val id = uuid("id")
    val comprobanteId = uuid("comprobante_id").references(Comprobantes.id)
    val devueltoEn = instante("devuelto_en")
    override val primaryKey = PrimaryKey(id)
}

object PiezasDevueltasTabla : Table("pieza_devuelta") {
    val devolucionId = uuid("devolucion_id").references(Devoluciones.id)
    val posicion = integer("posicion")
    val cantidad = integer("cantidad")
    override val primaryKey = PrimaryKey(devolucionId, posicion)
}

/**
 * Debe ser lo primero de toda transacción que escriba datos del vendedor: además de dar el número
 * de revisión, bloquea su fila y pone en fila los cambios simultáneos de sus teléfonos.
 */
internal fun siguienteRevision(vendedor: Uuid): Long {
    Vendedores.update({ Vendedores.id eq vendedor }) { it[revision] = revision + 1L }
    return Vendedores.select(Vendedores.revision).where { Vendedores.id eq vendedor }.single()[Vendedores.revision]
}

private fun Table.instante(nombre: String): Column<Instant> = timestampWithTimeZone(nombre).transform(
    wrap = { it.toInstant().toKotlinInstant() },
    unwrap = { it.toJavaInstant().atOffset(ZoneOffset.UTC) },
)

private fun Table.centavos(nombre: String): Column<Centavos> =
    long(nombre).transform(wrap = { Centavos(it) }, unwrap = { it.valor })

/** PostgreSQL guarda microsegundos; con milisegundos lo leído siempre es igual a lo enviado. */
fun Instant.enMilisegundos(): Instant = Instant.fromEpochMilliseconds(toEpochMilliseconds())
