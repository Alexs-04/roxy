package com.korebit.roxy.server

import com.korebit.roxy.shared.ErrorApi
import com.korebit.roxy.shared.ErrorCode
import com.korebit.roxy.shared.INITIAL_CATALOG
import com.korebit.roxy.shared.RegisterSeller
import com.korebit.roxy.shared.Seller
import com.korebit.roxy.shared.Session
import com.korebit.roxy.shared.SignIn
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

/** Who is making the request, according to their token. */
data class CurrentSeller(val id: Uuid, val tokenHash: String)

class Accounts(
    private val database: ServerDatabase,
    private val passwordHasher: PasswordHasher,
    private val clock: Clock,
) {
    suspend fun register(data: RegisterSeller): Session {
        ensureValid(data.validate())
        val seller = Seller(Uuid.random(), data.businessName.trim(), normalize(data.email))
        val hash = withContext(Dispatchers.Default) { passwordHasher.hash(data.password) }
        return database.query {
            val inserted = Sellers.insertIgnore {
                it[id] = seller.id
                it[businessName] = seller.businessName
                it[email] = seller.email
                it[passwordHash] = hash
                it[createdAt] = clock.now()
                it[revision] = 0
            }.insertedCount
            if (inserted == 0) conflict(ErrorCode.EMAIL_IN_USE, "Ya hay una cuenta con ese correo")
            INITIAL_CATALOG.forEach { initial ->
                DepositTypes.insert {
                    it[sellerId] = seller.id
                    it[id] = initial.id
                    it[name] = initial.name
                    it[category] = initial.category
                    it[amount] = initial.amount
                    it[active] = initial.active
                    it[revision] = nextRevision(seller.id)
                }
            }
            openSession(seller)
        }
    }

    suspend fun signIn(data: SignIn): Session {
        val row = database.query {
            Sellers.selectAll().where { Sellers.email eq normalize(data.email) }.singleOrNull()
        }
        val matches = withContext(Dispatchers.Default) {
            passwordHasher.matches(data.password, row?.get(Sellers.passwordHash))
        }
        if (row == null || !matches) {
            throw BusinessException(
                HttpStatusCode.Unauthorized,
                ErrorApi(ErrorCode.INVALID_CREDENTIALS, "Correo o contraseña incorrectos"),
            )
        }
        return database.query {
            openSession(Seller(row[Sellers.id], row[Sellers.businessName], row[Sellers.email]))
        }
    }

    suspend fun authenticate(token: String): CurrentSeller? {
        val hash = Tokens.hash(token)
        return database.query {
            Sessions.selectAll()
                .where { (Sessions.tokenHash eq hash) and (Sessions.expiresAt greater clock.now()) }
                .singleOrNull()
                ?.let { CurrentSeller(it[Sessions.sellerId], hash) }
        }
    }

    suspend fun signOut(seller: CurrentSeller) {
        database.query { Sessions.deleteWhere { tokenHash eq seller.tokenHash } }
    }

    private fun openSession(seller: Seller): Session {
        val now = clock.now()
        val session = Session(Tokens.generate(), (now + SESSION_DURATION).truncatedToMillis(), seller)
        Sessions.deleteWhere { (sellerId eq seller.id) and (expiresAt less now) }
        Sessions.insert {
            it[tokenHash] = Tokens.hash(session.token)
            it[sellerId] = seller.id
            it[expiresAt] = session.expiresAt
        }
        return session
    }

    private fun normalize(email: String) = email.trim().lowercase()

    private companion object {
        val SESSION_DURATION = 90.days
    }
}
