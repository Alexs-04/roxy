package com.korebit.roxy.server

import com.korebit.roxy.shared.CATALOGO_INICIAL
import com.korebit.roxy.shared.CodigoError
import com.korebit.roxy.shared.ErrorApi
import com.korebit.roxy.shared.IniciarSesion
import com.korebit.roxy.shared.RegistrarVendedor
import com.korebit.roxy.shared.Sesion
import com.korebit.roxy.shared.Vendedor
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.selectAll
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.uuid.Uuid

/** Quién hace la petición, según su token. */
data class VendedorActual(val id: Uuid, val tokenHash: String)

class Cuentas(
    private val base: BaseDeDatos,
    private val contrasenas: Contrasenas,
    private val reloj: Clock,
) {
    suspend fun registrar(datos: RegistrarVendedor): Sesion {
        exigirValido(datos.validar())
        val vendedor = Vendedor(Uuid.random(), datos.negocio.trim(), normalizar(datos.correo))
        val hash = withContext(Dispatchers.Default) { contrasenas.cifrar(datos.contrasena) }
        return base.transaccion {
            val insertados = Vendedores.insertIgnore {
                it[id] = vendedor.id
                it[negocio] = vendedor.negocio
                it[correo] = vendedor.correo
                it[contrasenaHash] = hash
                it[creadoEn] = reloj.now()
                it[revision] = 0
            }.insertedCount
            if (insertados == 0) conflicto(CodigoError.CORREO_EN_USO, "Ya hay una cuenta con ese correo")
            CATALOGO_INICIAL.forEach { inicial ->
                TiposImporte.insert {
                    it[vendedorId] = vendedor.id
                    it[id] = inicial.id
                    it[nombre] = inicial.nombre
                    it[categoria] = inicial.categoria
                    it[valor] = inicial.valor
                    it[activo] = inicial.activo
                    it[revision] = siguienteRevision(vendedor.id)
                }
            }
            abrirSesion(vendedor)
        }
    }

    suspend fun iniciarSesion(datos: IniciarSesion): Sesion {
        val fila = base.transaccion {
            Vendedores.selectAll().where { Vendedores.correo eq normalizar(datos.correo) }.singleOrNull()
        }
        val coincide = withContext(Dispatchers.Default) {
            contrasenas.coincide(datos.contrasena, fila?.get(Vendedores.contrasenaHash))
        }
        if (fila == null || !coincide) {
            throw ErrorDeNegocio(
                HttpStatusCode.Unauthorized,
                ErrorApi(CodigoError.CREDENCIALES_INVALIDAS, "Correo o contraseña incorrectos"),
            )
        }
        return base.transaccion {
            abrirSesion(Vendedor(fila[Vendedores.id], fila[Vendedores.negocio], fila[Vendedores.correo]))
        }
    }

    suspend fun autenticar(token: String): VendedorActual? {
        val hash = Tokens.hash(token)
        return base.transaccion {
            Sesiones.selectAll()
                .where { (Sesiones.tokenHash eq hash) and (Sesiones.expiraEn greater reloj.now()) }
                .singleOrNull()
                ?.let { VendedorActual(it[Sesiones.vendedorId], hash) }
        }
    }

    suspend fun cerrarSesion(vendedor: VendedorActual) {
        base.transaccion { Sesiones.deleteWhere { tokenHash eq vendedor.tokenHash } }
    }

    private fun abrirSesion(vendedor: Vendedor): Sesion {
        val ahora = reloj.now()
        val sesion = Sesion(Tokens.generar(), (ahora + DURACION_SESION).enMilisegundos(), vendedor)
        Sesiones.deleteWhere { (vendedorId eq vendedor.id) and (expiraEn less ahora) }
        Sesiones.insert {
            it[tokenHash] = Tokens.hash(sesion.token)
            it[vendedorId] = vendedor.id
            it[expiraEn] = sesion.expiraEn
        }
        return sesion
    }

    private fun normalizar(correo: String) = correo.trim().lowercase()

    private companion object {
        val DURACION_SESION = 90.days
    }
}
