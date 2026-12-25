package com.korebit.roxy.server

import com.korebit.roxy.shared.Category
import com.korebit.roxy.shared.Cents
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

class ServerDatabase private constructor(private val dataSource: DataSource) : AutoCloseable {
    private val database = Database.connect(dataSource)

    /** JDBC blocks its thread, so every transaction runs on [Dispatchers.IO]. */
    suspend fun <T> query(block: JdbcTransaction.() -> T): T =
        withContext(Dispatchers.IO) { transaction(database) { block() } }

    override fun close() {
        (dataSource as? AutoCloseable)?.close()
    }

    companion object {
        fun connect(config: ServerConfig) = connect(
            HikariDataSource(
                HikariConfig().apply {
                    jdbcUrl = config.databaseUrl
                    username = config.databaseUser
                    password = config.databasePassword
                },
            ),
        )

        /** Applies pending migrations before accepting queries. */
        fun connect(dataSource: DataSource): ServerDatabase {
            Flyway.configure().dataSource(dataSource).load().migrate()
            return ServerDatabase(dataSource)
        }
    }
}

// The real schema lives in db/migration; these tables only describe it for queries.

object Sellers : Table("seller") {
    val id = uuid("id")
    val businessName = varchar("business_name", 80)
    val email = varchar("email", 254)
    val passwordHash = text("password_hash")
    val createdAt = instant("created_at")
    val revision = long("revision")
    override val primaryKey = PrimaryKey(id)
}

object Sessions : Table("session") {
    val tokenHash = text("token_hash")
    val sellerId = uuid("seller_id").references(Sellers.id)
    val expiresAt = instant("expires_at")
    override val primaryKey = PrimaryKey(tokenHash)
}

object DepositTypes : Table("deposit_type") {
    val id = uuid("id")
    val sellerId = uuid("seller_id").references(Sellers.id)
    val name = varchar("name", 80)
    val category = enumerationByName<Category>("category", 20)
    val amount = cents("amount_cents")
    val active = bool("active")
    val photoUpdatedAt = instant("photo_updated_at").nullable()
    val revision = long("revision")
    override val primaryKey = PrimaryKey(sellerId, id)
}

object DepositTypePhotos : Table("deposit_type_photo") {
    val sellerId = uuid("seller_id")
    val depositTypeId = uuid("deposit_type_id")
    val contentType = varchar("content_type", 20)
    val content = binary("content")
    override val primaryKey = PrimaryKey(sellerId, depositTypeId)
}

object Receipts : Table("receipt") {
    val id = uuid("id")
    val sellerId = uuid("seller_id").references(Sellers.id)
    val code = varchar("code", 9)
    val createdAt = instant("created_at")
    val expiresAt = instant("expires_at").nullable()
    val revision = long("revision")
    override val primaryKey = PrimaryKey(id)
}

object ReceiptLines : Table("receipt_line") {
    val receiptId = uuid("receipt_id").references(Receipts.id)
    val position = integer("position")
    val depositTypeId = uuid("deposit_type_id")
    val name = varchar("name", 80)
    val amount = cents("amount_cents")
    val quantity = integer("quantity")
    override val primaryKey = PrimaryKey(receiptId, position)
}

object Refunds : Table("refund") {
    val id = uuid("id")
    val receiptId = uuid("receipt_id").references(Receipts.id)
    val refundedAt = instant("refunded_at")
    override val primaryKey = PrimaryKey(id)
}

object RefundedItems : Table("refunded_item") {
    val refundId = uuid("refund_id").references(Refunds.id)
    val position = integer("position")
    val quantity = integer("quantity")
    override val primaryKey = PrimaryKey(refundId, position)
}

/**
 * Must come first in every transaction that writes seller data: besides providing the revision number, it locks the
 * seller's row and serializes simultaneous changes from their phones.
 */
internal fun nextRevision(seller: Uuid): Long {
    Sellers.update({ Sellers.id eq seller }) { it[revision] = revision + 1L }
    return Sellers.select(Sellers.revision).where { Sellers.id eq seller }.single()[Sellers.revision]
}

private fun Table.instant(name: String): Column<Instant> = timestampWithTimeZone(name).transform(
    wrap = { it.toInstant().toKotlinInstant() },
    unwrap = { it.toJavaInstant().atOffset(ZoneOffset.UTC) },
)

private fun Table.cents(name: String): Column<Cents> =
    long(name).transform(wrap = { Cents(it) }, unwrap = { it.value })

/** PostgreSQL stores microseconds; with milliseconds, what is read always equals what was sent. */
fun Instant.truncatedToMillis(): Instant = Instant.fromEpochMilliseconds(toEpochMilliseconds())
