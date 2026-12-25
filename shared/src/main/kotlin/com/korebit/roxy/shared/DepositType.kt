package com.korebit.roxy.shared

import kotlinx.serialization.Serializable
import kotlin.time.Instant
import kotlin.uuid.Uuid

/** Groups deposit types and picks the illustration shown when there is no photo. */
@Serializable
enum class Category { SODA, BEER, WATER, OTHER }

/** A deposit type in the seller's catalog, for example "Envase Coca-Cola 2 L" at $10. */
@Serializable
data class DepositType(
    val id: Uuid,
    val name: String,
    val category: Category,
    val amount: Cents,
    /** Inactive types are no longer offered when charging, but remain on existing receipts. */
    val active: Boolean = true,
    /** `null` if there is no photo. Changes with every new photo, so it can invalidate caches. */
    val photoUpdatedAt: Instant? = null,
)

@Serializable
data class SaveDepositType(
    val name: String,
    val category: Category,
    val amount: Cents,
    val active: Boolean = true,
) {
    fun validate(): List<FieldError> = validation {
        text("name", name, Limits.NAME)
        ensure(amount in Limits.AMOUNT, "amount") {
            "Debe estar entre ${Limits.AMOUNT.start.format()} y ${Limits.AMOUNT.endInclusive.format()}"
        }
    }
}

/**
 * Deposit types every seller starts with. They can be edited like any other. Ids are fixed so app and server refer to
 * the same type and syncing creates no duplicates; they must never change.
 */
val INITIAL_CATALOG: List<DepositType> = listOf(
    initial("5b1f0c1e-6d0a-4c57-9a53-2f7a4f0c0001", "Envase Coca-Cola 2 L", Category.SODA, 10),
    initial("5b1f0c1e-6d0a-4c57-9a53-2f7a4f0c0002", "Envase Mega Corona 1.6 L", Category.BEER, 15),
    initial("5b1f0c1e-6d0a-4c57-9a53-2f7a4f0c0003", "Garrafón Epura 20 L", Category.WATER, 120),
)

private fun initial(id: String, name: String, category: Category, pesos: Int) =
    DepositType(Uuid.parse(id), name, category, Cents.ofPesos(pesos))
