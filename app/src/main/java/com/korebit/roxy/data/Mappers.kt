package com.korebit.roxy.data

import com.korebit.roxy.shared.Cents
import com.korebit.roxy.shared.Receipt
import com.korebit.roxy.shared.ReceiptCode
import com.korebit.roxy.shared.ReceiptLine
import com.korebit.roxy.shared.Refund
import com.korebit.roxy.shared.RefundedItem
import kotlin.time.Instant
import kotlin.uuid.Uuid

val LocalDepositType.amount get() = Cents(amountCents)

/** A receipt plus the details that only matter on this phone. */
data class StoredReceipt(
    val receipt: Receipt,
    val needsUpload: Boolean,
    /** Refunds made here that did not count because another phone got there first. */
    val rejected: List<Refund>,
)

fun FullReceipt.toStored(): StoredReceipt {
    val (rejected, valid) = refunds.sortedBy { it.refund.refundedAt }.partition { it.refund.rejected }
    return StoredReceipt(
        receipt = Receipt(
            id = Uuid.parse(receipt.id),
            code = ReceiptCode(receipt.code),
            lines = lines.sortedBy { it.position }.map {
                ReceiptLine(Uuid.parse(it.depositTypeId), it.name, Cents(it.amountCents), it.quantity)
            },
            createdAt = Instant.fromEpochMilliseconds(receipt.createdAt),
            expiresAt = receipt.expiresAt?.let(Instant::fromEpochMilliseconds),
            refunds = valid.map { it.toRefund() },
        ),
        needsUpload = receipt.needsUpload || valid.any { it.refund.needsUpload },
        rejected = rejected.map { it.toRefund() },
    )
}

fun FullRefund.toRefund() = Refund(
    Uuid.parse(refund.id),
    Instant.fromEpochMilliseconds(refund.refundedAt),
    items.sortedBy { it.line }.map { RefundedItem(it.line, it.quantity) },
)

fun Receipt.toLocal(needsUpload: Boolean) = LocalReceipt(
    id = id.toString(),
    code = code.value,
    createdAt = createdAt.toEpochMilliseconds(),
    expiresAt = expiresAt?.toEpochMilliseconds(),
    owedCents = totalPending.value,
    needsUpload = needsUpload,
)

fun Receipt.localLines() = lines.mapIndexed { i, line ->
    LocalReceiptLine(
        receiptId = id.toString(),
        position = i,
        depositTypeId = line.depositTypeId.toString(),
        name = line.name,
        amountCents = line.amount.value,
        quantity = line.quantity,
    )
}

fun Refund.localItems() = items.map { LocalRefundedItem(id.toString(), it.line, it.quantity) }
