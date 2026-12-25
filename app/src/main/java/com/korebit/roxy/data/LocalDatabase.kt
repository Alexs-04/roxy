package com.korebit.roxy.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import com.korebit.roxy.shared.Category
import kotlinx.coroutines.flow.Flow

/** `needsUpload` marks what the server does not know about yet. */
@Entity(tableName = "deposit_type")
data class LocalDepositType(
    @PrimaryKey val id: String,
    val name: String,
    val category: Category,
    @ColumnInfo("amount_cents") val amountCents: Long,
    val active: Boolean,
    /** File name inside the photos folder. */
    @ColumnInfo("photo_file") val photoFile: String? = null,
    /** Version of the photo held by the server. */
    @ColumnInfo("photo_updated_at") val photoUpdatedAt: Long? = null,
    @ColumnInfo("photo_to_upload") val photoToUpload: Boolean = false,
    @ColumnInfo("photo_to_download") val photoToDownload: Boolean = false,
    @ColumnInfo("needs_upload") val needsUpload: Boolean = false,
    /** Grows with every edit, so a change made during an upload is not marked as uploaded. */
    val version: Int = 0,
)

@Entity(tableName = "receipt", indices = [Index("code", unique = true), Index("created_at")])
data class LocalReceipt(
    @PrimaryKey val id: String,
    val code: String,
    @ColumnInfo("created_at") val createdAt: Long,
    @ColumnInfo("expires_at") val expiresAt: Long?,
    /** Money still owed to the customer. Stored precomputed so SQL can filter and add it up. */
    @ColumnInfo("owed_cents") val owedCents: Long,
    @ColumnInfo("needs_upload") val needsUpload: Boolean,
)

@Entity(
    tableName = "receipt_line",
    primaryKeys = ["receipt_id", "position"],
    foreignKeys = [
        ForeignKey(LocalReceipt::class, ["id"], ["receipt_id"], onDelete = ForeignKey.CASCADE),
    ],
)
data class LocalReceiptLine(
    @ColumnInfo("receipt_id") val receiptId: String,
    val position: Int,
    @ColumnInfo("deposit_type_id") val depositTypeId: String,
    val name: String,
    @ColumnInfo("amount_cents") val amountCents: Long,
    val quantity: Int,
)

@Entity(
    tableName = "refund",
    foreignKeys = [
        ForeignKey(LocalReceipt::class, ["id"], ["receipt_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("receipt_id")],
)
data class LocalRefund(
    @PrimaryKey val id: String,
    @ColumnInfo("receipt_id") val receiptId: String,
    @ColumnInfo("refunded_at") val refundedAt: Long,
    @ColumnInfo("accept_expired") val acceptExpired: Boolean = false,
    @ColumnInfo("needs_upload") val needsUpload: Boolean = false,
    /** Another phone had already refunded these items. It does not count, but is kept so the seller can see it. */
    val rejected: Boolean = false,
)

@Entity(
    tableName = "refunded_item",
    primaryKeys = ["refund_id", "line"],
    foreignKeys = [
        ForeignKey(LocalRefund::class, ["id"], ["refund_id"], onDelete = ForeignKey.CASCADE),
    ],
)
data class LocalRefundedItem(
    @ColumnInfo("refund_id") val refundId: String,
    val line: Int,
    val quantity: Int,
)

/** The account that owns the data on this phone; there is at most one. */
@Entity(tableName = "account")
data class LocalAccount(
    @ColumnInfo("seller_id") val sellerId: String,
    val businessName: String,
    val email: String,
    /** Last revision received from the server. */
    val revision: Long = 0,
    @PrimaryKey val id: Int = 0,
)

data class FullRefund(
    @Embedded val refund: LocalRefund,
    @Relation(parentColumn = "id", entityColumn = "refund_id") val items: List<LocalRefundedItem>,
)

data class FullReceipt(
    @Embedded val receipt: LocalReceipt,
    @Relation(parentColumn = "id", entityColumn = "receipt_id") val lines: List<LocalReceiptLine>,
    @Relation(entity = LocalRefund::class, parentColumn = "id", entityColumn = "receipt_id")
    val refunds: List<FullRefund>,
)

data class Summary(val cents: Long, val receipts: Int)

@Dao
interface RoxyDao {
    // Catalog
    @Query("SELECT * FROM deposit_type ORDER BY name COLLATE NOCASE")
    fun catalog(): Flow<List<LocalDepositType>>

    @Query("SELECT * FROM deposit_type WHERE id = :id")
    suspend fun type(id: String): LocalDepositType?

    @Query("SELECT * FROM deposit_type WHERE needs_upload")
    suspend fun typesToUpload(): List<LocalDepositType>

    @Query("SELECT * FROM deposit_type WHERE photo_to_upload")
    suspend fun photosToUpload(): List<LocalDepositType>

    @Query("SELECT * FROM deposit_type WHERE photo_to_download")
    suspend fun photosToDownload(): List<LocalDepositType>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun seed(types: List<LocalDepositType>)

    @Upsert
    suspend fun save(type: LocalDepositType)

    @Query("UPDATE deposit_type SET needs_upload = 0 WHERE id = :id AND version = :version")
    suspend fun markTypeUploaded(id: String, version: Int)

    @Query(
        "UPDATE deposit_type SET photo_to_upload = 0, photo_updated_at = :updatedAt " +
            "WHERE id = :id AND photo_file = :file",
    )
    suspend fun markPhotoUploaded(id: String, file: String, updatedAt: Long?)

    @Query(
        "UPDATE deposit_type SET photo_to_download = 0, photo_file = :file " +
            "WHERE id = :id AND NOT photo_to_upload",
    )
    suspend fun markPhotoDownloaded(id: String, file: String): Int

    // Receipts
    @Query("SELECT COALESCE(SUM(owed_cents), 0) AS cents, COUNT(*) AS receipts FROM receipt WHERE owed_cents > 0")
    fun summary(): Flow<Summary>

    @Transaction
    @Query(
        "SELECT * FROM receipt WHERE (owed_cents > 0) = :pending AND code LIKE '%' || :code || '%' " +
            "ORDER BY created_at DESC LIMIT :limit",
    )
    fun receipts(pending: Boolean, code: String, limit: Int): Flow<List<FullReceipt>>

    @Transaction
    @Query("SELECT * FROM receipt WHERE id = :id")
    fun observeReceipt(id: String): Flow<FullReceipt?>

    @Transaction
    @Query("SELECT * FROM receipt WHERE id = :id")
    suspend fun receipt(id: String): FullReceipt?

    @Query("SELECT id FROM receipt WHERE code = :code")
    suspend fun idByCode(code: String): String?

    @Transaction
    @Query("SELECT * FROM receipt WHERE needs_upload ORDER BY created_at")
    suspend fun receiptsToUpload(): List<FullReceipt>

    @Upsert
    suspend fun save(receipt: LocalReceipt)

    @Upsert
    suspend fun saveLines(lines: List<LocalReceiptLine>)

    @Query("UPDATE receipt SET needs_upload = 0 WHERE id = :id")
    suspend fun markReceiptUploaded(id: String)

    @Query("UPDATE receipt SET owed_cents = :cents WHERE id = :id")
    suspend fun updateOwed(id: String, cents: Long)

    // Refunds
    @Transaction
    @Query("SELECT * FROM refund WHERE needs_upload ORDER BY refunded_at")
    suspend fun refundsToUpload(): List<FullRefund>

    @Upsert
    suspend fun save(refund: LocalRefund)

    @Upsert
    suspend fun saveItems(items: List<LocalRefundedItem>)

    @Query("UPDATE refund SET needs_upload = 0, rejected = :rejected WHERE id = :id")
    suspend fun resolveRefund(id: String, rejected: Boolean)

    // Account
    @Query("SELECT * FROM account")
    fun observeAccount(): Flow<LocalAccount?>

    @Query("SELECT * FROM account")
    suspend fun account(): LocalAccount?

    @Upsert
    suspend fun save(account: LocalAccount)

    @Query("UPDATE account SET revision = :revision")
    suspend fun advanceRevision(revision: Long)

    @Query("DELETE FROM receipt")
    suspend fun deleteReceipts()

    @Query("DELETE FROM deposit_type")
    suspend fun deleteCatalog()

    @Query("DELETE FROM account")
    suspend fun deleteAccount()

    @Query(
        "SELECT (SELECT COUNT(*) FROM deposit_type WHERE needs_upload OR photo_to_upload) + " +
            "(SELECT COUNT(*) FROM receipt WHERE needs_upload) + (SELECT COUNT(*) FROM refund WHERE needs_upload)",
    )
    fun pendingUploads(): Flow<Int>
}

@Database(
    entities = [
        LocalDepositType::class,
        LocalReceipt::class,
        LocalReceiptLine::class,
        LocalRefund::class,
        LocalRefundedItem::class,
        LocalAccount::class,
    ],
    version = 1,
)
abstract class LocalDatabase : RoomDatabase() {
    abstract fun dao(): RoxyDao
}
