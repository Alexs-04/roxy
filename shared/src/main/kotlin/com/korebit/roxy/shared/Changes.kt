package com.korebit.roxy.shared

import kotlinx.serialization.Serializable

/** What changed in the seller's account since the last revision known to the app. */
@Serializable
data class Changes(
    /** Sent in the next request to receive only what came later. */
    val revision: Long,
    val depositTypes: List<DepositType>,
    val receipts: List<Receipt>,
    /** `true` if not everything fit and more must be requested from [revision]. */
    val hasMore: Boolean,
)
