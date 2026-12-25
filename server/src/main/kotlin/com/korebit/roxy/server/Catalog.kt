package com.korebit.roxy.server

import com.korebit.roxy.shared.DepositType
import com.korebit.roxy.shared.FieldError
import com.korebit.roxy.shared.SaveDepositType
import io.ktor.http.ContentType
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import org.jetbrains.exposed.v1.jdbc.upsert
import kotlin.time.Clock
import kotlin.uuid.Uuid

class Photo(val contentType: ContentType, val content: ByteArray)

class Catalog(private val database: ServerDatabase, private val clock: Clock) {
    /** Creates or replaces. The app provides the id, so repeating the request duplicates nothing. */
    suspend fun save(seller: Uuid, id: Uuid, data: SaveDepositType): DepositType {
        ensureValid(data.validate())
        return database.query {
            val newRevision = nextRevision(seller)
            DepositTypes.upsert(onUpdateExclude = listOf(DepositTypes.photoUpdatedAt)) {
                it[sellerId] = seller
                it[DepositTypes.id] = id
                it[name] = data.name.trim()
                it[category] = data.category
                it[amount] = data.amount
                it[active] = data.active
                it[revision] = newRevision
            }
            DepositTypes.selectAll().where { ownedBy(seller, id) }.single().toDepositType()
        }
    }

    suspend fun savePhoto(seller: Uuid, id: Uuid, content: ByteArray): DepositType {
        val type = imageTypeOf(content)
            ?: invalidData(FieldError("photo", "Debe ser una imagen JPEG, PNG o WebP"))
        return database.query {
            val newRevision = nextRevision(seller)
            val updated = DepositTypes.update({ ownedBy(seller, id) }) {
                it[photoUpdatedAt] = clock.now().truncatedToMillis()
                it[revision] = newRevision
            }
            if (updated == 0) notFound("No existe ese importe")
            DepositTypePhotos.upsert {
                it[sellerId] = seller
                it[depositTypeId] = id
                it[contentType] = type.toString()
                it[DepositTypePhotos.content] = content
            }
            DepositTypes.selectAll().where { ownedBy(seller, id) }.single().toDepositType()
        }
    }

    suspend fun photo(seller: Uuid, id: Uuid): Photo = database.query {
        DepositTypePhotos.selectAll()
            .where { (DepositTypePhotos.sellerId eq seller) and (DepositTypePhotos.depositTypeId eq id) }
            .singleOrNull()
            ?.let { Photo(ContentType.parse(it[DepositTypePhotos.contentType]), it[DepositTypePhotos.content]) }
            ?: notFound("Ese importe no tiene foto")
    }

    private fun ownedBy(seller: Uuid, id: Uuid) =
        (DepositTypes.id eq id) and (DepositTypes.sellerId eq seller)
}

internal fun ResultRow.toDepositType() = DepositType(
    id = this[DepositTypes.id],
    name = this[DepositTypes.name],
    category = this[DepositTypes.category],
    amount = this[DepositTypes.amount],
    active = this[DepositTypes.active],
    photoUpdatedAt = this[DepositTypes.photoUpdatedAt],
)

/** Decided by content; the client's Content-Type cannot be trusted. */
internal fun imageTypeOf(bytes: ByteArray): ContentType? {
    fun has(position: Int, vararg signature: Int) =
        bytes.size >= position + signature.size && signature.indices.all { bytes[position + it] == signature[it].toByte() }
    return when {
        has(0, 0xFF, 0xD8, 0xFF) -> ContentType.Image.JPEG
        has(0, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> ContentType.Image.PNG
        has(0, 0x52, 0x49, 0x46, 0x46) && has(8, 0x57, 0x45, 0x42, 0x50) -> ContentType("image", "webp")
        else -> null
    }
}
