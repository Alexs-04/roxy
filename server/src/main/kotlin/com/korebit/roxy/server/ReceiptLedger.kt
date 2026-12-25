package com.korebit.roxy.server

import com.korebit.roxy.shared.Changes
import com.korebit.roxy.shared.CreateReceipt
import com.korebit.roxy.shared.ErrorCode
import com.korebit.roxy.shared.FieldError
import com.korebit.roxy.shared.Limits
import com.korebit.roxy.shared.Receipt
import com.korebit.roxy.shared.ReceiptCode
import com.korebit.roxy.shared.ReceiptLine
import com.korebit.roxy.shared.Refund
import com.korebit.roxy.shared.RefundedItem
import com.korebit.roxy.shared.RegisterRefund
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import kotlin.time.Clock
import kotlin.uuid.Uuid

/**
 * Receipts for charged deposits. Every operation can be repeated safely, because the app retries them when it is back
 * online.
 */
class ReceiptLedger(private val database: ServerDatabase, private val clock: Clock) {
    suspend fun create(seller: Uuid, id: Uuid, data: CreateReceipt): Receipt {
        ensureValid(data.validate(clock.now()))
        val newReceipt = Receipt(
            id = id,
            code = data.code,
            lines = data.lines.map { it.copy(name = it.name.trim()) },
            createdAt = data.createdAt.truncatedToMillis(),
            expiresAt = data.expiresAt?.truncatedToMillis(),
        )
        return database.query {
            val newRevision = nextRevision(seller)
            ensureOwnTypes(seller, newReceipt.lines)
            val inserted = Receipts.insertIgnore {
                it[Receipts.id] = id
                it[sellerId] = seller
                it[code] = newReceipt.code.value
                it[createdAt] = newReceipt.createdAt
                it[expiresAt] = newReceipt.expiresAt
                it[revision] = newRevision
            }.insertedCount
            if (inserted == 0) return@query resolveDuplicate(seller, newReceipt)

            ReceiptLines.batchInsert(newReceipt.lines.withIndex()) { (i, line) ->
                this[ReceiptLines.receiptId] = id
                this[ReceiptLines.position] = i
                this[ReceiptLines.depositTypeId] = line.depositTypeId
                this[ReceiptLines.name] = line.name
                this[ReceiptLines.amount] = line.amount
                this[ReceiptLines.quantity] = line.quantity
            }
            newReceipt
        }
    }

    /** Merges deposit types and receipts into one sequence ordered by revision and returns its first page. */
    suspend fun changes(seller: Uuid, since: Long, limit: Int): Changes = database.query {
        val types = DepositTypes.selectAll()
            .where { (DepositTypes.sellerId eq seller) and (DepositTypes.revision greater since) }
            .orderBy(DepositTypes.revision)
            .limit(limit + 1)
            .toList()
        val receipts = Receipts.selectAll()
            .where { (Receipts.sellerId eq seller) and (Receipts.revision greater since) }
            .orderBy(Receipts.revision)
            .limit(limit + 1)
            .toList()
        val revisions = (types.map { it[DepositTypes.revision] } + receipts.map { it[Receipts.revision] }).sorted()
        val upTo = revisions.take(limit).lastOrNull() ?: since
        Changes(
            revision = upTo,
            depositTypes = types.filter { it[DepositTypes.revision] <= upTo }.map { it.toDepositType() },
            receipts = receipts.filter { it[Receipts.revision] <= upTo }.toReceipts(),
            hasMore = revisions.size > limit,
        )
    }

    suspend fun find(seller: Uuid, id: Uuid): Receipt = database.query {
        search(seller, Receipts.id eq id) ?: notFound(DOES_NOT_EXIST)
    }

    suspend fun find(seller: Uuid, code: ReceiptCode): Receipt = database.query {
        search(seller, Receipts.code eq code.value) ?: notFound(DOES_NOT_EXIST)
    }

    suspend fun refund(seller: Uuid, id: Uuid, data: RegisterRefund): Receipt {
        ensureValid(data.validate())
        val refund = Refund(
            data.id,
            data.refundedAt.truncatedToMillis(),
            data.items.sortedBy { it.line },
        )
        return database.query {
            // Locks the seller: the receipt read below cannot change until commit.
            val newRevision = nextRevision(seller)
            val current = search(seller, Receipts.id eq id) ?: notFound(DOES_NOT_EXIST)
            if (refund in current.refunds) return@query current

            if (refund.refundedAt !in current.createdAt..clock.now() + Limits.CLOCK_TOLERANCE) {
                invalidData(FieldError("refundedAt", "Fecha fuera de rango; revisa la hora del teléfono"))
            }
            if (!current.canRefund(refund.items)) {
                conflict(ErrorCode.ALREADY_REFUNDED, "Esos envases ya se devolvieron", current)
            }
            if (current.isExpiredAt(refund.refundedAt) && !data.acceptExpired) {
                conflict(ErrorCode.EXPIRED, "El comprobante ya venció", current)
            }
            val inserted = Refunds.insertIgnore {
                it[Refunds.id] = refund.id
                it[receiptId] = id
                it[refundedAt] = refund.refundedAt
            }.insertedCount
            if (inserted == 0) conflict(ErrorCode.ID_IN_USE, "Ese identificador ya está en uso")
            RefundedItems.batchInsert(refund.items) { item ->
                this[RefundedItems.refundId] = refund.id
                this[RefundedItems.position] = item.line
                this[RefundedItems.quantity] = item.quantity
            }
            Receipts.update({ Receipts.id eq id }) { it[revision] = newRevision }
            checkNotNull(search(seller, Receipts.id eq id))
        }
    }

    /** The INSERT hit an existing row: a retry, a duplicate id or a duplicate code. */
    private fun resolveDuplicate(seller: Uuid, newReceipt: Receipt): Receipt {
        val existing = search(seller, Receipts.id eq newReceipt.id)
        if (existing?.copy(refunds = emptyList()) == newReceipt) return existing
        val idTaken = Receipts.select(Receipts.id).where { Receipts.id eq newReceipt.id }.any()
        if (idTaken) conflict(ErrorCode.ID_IN_USE, "Ese identificador ya está en uso")
        conflict(ErrorCode.CODE_IN_USE, "Ese código ya está en uso; genera otro")
    }

    private fun ensureOwnTypes(seller: Uuid, lines: List<ReceiptLine>) {
        val requested = lines.map { it.depositTypeId }.toSet()
        val owned = DepositTypes.select(DepositTypes.id)
            .where { (DepositTypes.sellerId eq seller) and (DepositTypes.id inList requested) }
            .map { it[DepositTypes.id] }
            .toSet()
        ensureValid(
            lines.withIndex()
                .filter { (_, line) -> line.depositTypeId !in owned }
                .map { (i, _) -> FieldError("lines[$i].depositTypeId", "No está en tu catálogo") },
        )
    }

    private fun search(seller: Uuid, condition: Op<Boolean>): Receipt? =
        Receipts.selectAll()
            .where { (Receipts.sellerId eq seller) and condition }
            .toList()
            .toReceipts()
            .singleOrNull()

    private fun List<ResultRow>.toReceipts(): List<Receipt> {
        if (isEmpty()) return emptyList()
        val ids = map { it[Receipts.id] }
        val lines = ReceiptLines.selectAll()
            .where { ReceiptLines.receiptId inList ids }
            .orderBy(ReceiptLines.position)
            .groupBy({ it[ReceiptLines.receiptId] }) {
                ReceiptLine(
                    depositTypeId = it[ReceiptLines.depositTypeId],
                    name = it[ReceiptLines.name],
                    amount = it[ReceiptLines.amount],
                    quantity = it[ReceiptLines.quantity],
                )
            }
        val refunds = (Refunds innerJoin RefundedItems).selectAll()
            .where { Refunds.receiptId inList ids }
            .orderBy(Refunds.refundedAt to SortOrder.ASC, RefundedItems.position to SortOrder.ASC)
            .groupBy { it[Refunds.id] }
            .values
            .groupBy({ it.first()[Refunds.receiptId] }) { rows ->
                Refund(
                    rows.first()[Refunds.id],
                    rows.first()[Refunds.refundedAt],
                    rows.map { RefundedItem(it[RefundedItems.position], it[RefundedItems.quantity]) },
                )
            }
        return map { row ->
            Receipt(
                id = row[Receipts.id],
                code = ReceiptCode(row[Receipts.code]),
                lines = lines.getValue(row[Receipts.id]),
                createdAt = row[Receipts.createdAt],
                expiresAt = row[Receipts.expiresAt],
                refunds = refunds[row[Receipts.id]].orEmpty(),
            )
        }
    }

    private companion object {
        const val DOES_NOT_EXIST = "No existe ningún comprobante tuyo con esos datos"
    }
}
