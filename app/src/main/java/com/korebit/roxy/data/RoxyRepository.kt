package com.korebit.roxy.data

import androidx.room.withTransaction
import com.korebit.roxy.shared.INITIAL_CATALOG
import com.korebit.roxy.shared.QrContent
import com.korebit.roxy.shared.Receipt
import com.korebit.roxy.shared.ReceiptCode
import com.korebit.roxy.shared.ReceiptLine
import com.korebit.roxy.shared.Refund
import com.korebit.roxy.shared.RefundedItem
import com.korebit.roxy.shared.SaveDepositType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Instant
import kotlin.uuid.Uuid

sealed interface RefundResult {
    data object Done : RefundResult
    data object Expired : RefundResult
    data object AlreadyRefunded : RefundResult
}

/**
 * Everything is read from and written to the phone, online or not. [onChange] signals that there is something new to
 * upload.
 */
class RoxyRepository(
    private val database: LocalDatabase,
    private val photos: Photos,
    private val clock: Clock = Clock.System,
    private val onChange: () -> Unit,
) {
    private val dao = database.dao()

    val catalog: Flow<List<LocalDepositType>> = dao.catalog()
    val summary: Flow<Summary> = dao.summary()

    /** Initial catalog ids are fixed, so seeding again never overwrites edits. */
    suspend fun seedCatalog() = dao.seed(
        INITIAL_CATALOG.map {
            LocalDepositType(it.id.toString(), it.name, it.category, it.amount.value, it.active)
        },
    )

    suspend fun type(id: String): LocalDepositType? = dao.type(id)

    /**
     * Creates the deposit type if [id] is `null`. [photo] is an already shrunk JPEG; `null` keeps the current one.
     */
    suspend fun saveType(id: String?, data: SaveDepositType, photo: ByteArray?) {
        val finalId = id ?: Uuid.random().toString()
        val file = photo?.let { photos.save(finalId, it) }
        val previous = database.withTransaction {
            val previous = dao.type(finalId)
            dao.save(
                LocalDepositType(
                    id = finalId,
                    name = data.name.trim(),
                    category = data.category,
                    amountCents = data.amount.value,
                    active = data.active,
                    photoFile = file ?: previous?.photoFile,
                    photoUpdatedAt = previous?.photoUpdatedAt,
                    photoToUpload = file != null || previous?.photoToUpload == true,
                    photoToDownload = file == null && previous?.photoToDownload == true,
                    needsUpload = true,
                    version = (previous?.version ?: 0) + 1,
                ),
            )
            previous
        }
        if (file != null) previous?.photoFile?.let(photos::delete)
        onChange()
    }

    fun receipts(pending: Boolean, query: String): Flow<List<StoredReceipt>> {
        val code = query.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }.removePrefix("RX")
        return dao.receipts(pending, code, limit = 300).map { list -> list.map { it.toStored() } }
    }

    fun receipt(id: String): Flow<StoredReceipt?> = dao.observeReceipt(id).map { it?.toStored() }

    /** Records the charge and returns the receipt id. */
    suspend fun charge(quantities: Map<LocalDepositType, Int>, validity: Duration?): String {
        val now = Instant.fromEpochMilliseconds(clock.now().toEpochMilliseconds())
        val receipt = database.withTransaction {
            var code = ReceiptCode.generate()
            while (dao.idByCode(code.value) != null) code = ReceiptCode.generate()
            Receipt(
                id = Uuid.random(),
                code = code,
                lines = quantities.map { (type, quantity) ->
                    ReceiptLine(Uuid.parse(type.id), type.name, type.amount, quantity)
                },
                createdAt = now,
                expiresAt = validity?.let { now + it },
            ).also {
                dao.save(it.toLocal(needsUpload = true))
                dao.saveLines(it.localLines())
            }
        }
        onChange()
        return receipt.id.toString()
    }

    suspend fun refund(
        receiptId: String,
        items: List<RefundedItem>,
        acceptExpired: Boolean,
    ): RefundResult {
        val result = database.withTransaction {
            val receipt = checkNotNull(dao.receipt(receiptId)).toStored().receipt
            // If the phone clock moved back, the server would reject a refund dated before the charge.
            val now = maxOf(clock.now(), receipt.createdAt)
            if (!receipt.canRefund(items)) return@withTransaction RefundResult.AlreadyRefunded
            if (receipt.isExpiredAt(now) && !acceptExpired) return@withTransaction RefundResult.Expired
            val refund = Refund(Uuid.random(), now, items)
            dao.save(
                LocalRefund(
                    id = refund.id.toString(),
                    receiptId = receiptId,
                    refundedAt = now.toEpochMilliseconds(),
                    acceptExpired = acceptExpired,
                    needsUpload = true,
                ),
            )
            dao.saveItems(refund.localItems())
            dao.recalculateOwed(receiptId)
            RefundResult.Done
        }
        if (result == RefundResult.Done) onChange()
        return result
    }

    /** Looks a receipt up by QR content or by the code the customer read out. */
    suspend fun search(text: String): String? {
        QrContent.parse(text)?.let { return dao.receipt(it.toString())?.receipt?.id }
        return ReceiptCode.parse(text)?.let { dao.idByCode(it.value) }
    }
}

internal suspend fun RoxyDao.recalculateOwed(receiptId: String) {
    val current = checkNotNull(receipt(receiptId)).toStored().receipt
    updateOwed(receiptId, current.totalPending.value)
}
