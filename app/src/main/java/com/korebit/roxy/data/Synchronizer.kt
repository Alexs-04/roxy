package com.korebit.roxy.data

import androidx.room.withTransaction
import com.korebit.roxy.shared.Changes
import com.korebit.roxy.shared.CreateReceipt
import com.korebit.roxy.shared.DepositType
import com.korebit.roxy.shared.ErrorCode
import com.korebit.roxy.shared.Receipt
import com.korebit.roxy.shared.RegisterRefund
import com.korebit.roxy.shared.RegisterSeller
import com.korebit.roxy.shared.SaveDepositType
import com.korebit.roxy.shared.Session
import com.korebit.roxy.shared.SignIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

sealed interface SyncState {
    data object Idle : SyncState
    data object Syncing : SyncState
    data object UpToDate : SyncState
    data object Offline : SyncState
    data class Error(val message: String) : SyncState
}

data class ActiveAccount(val businessName: String, val email: String, val sessionExpired: Boolean)

class OtherAccountException : Exception("Este teléfono tiene los datos de otra cuenta. Ciérrala antes de entrar con esta.")

/** Uploads what was done on this phone and downloads what changed on the others. */
class Synchronizer(
    private val database: LocalDatabase,
    private val api: RoxyApi,
    private val preferences: UserPreferences,
    private val photos: Photos,
    private val onSignedIn: () -> Unit,
) {
    private val dao = database.dao()
    private val mutex = Mutex()
    private val _state = MutableStateFlow<SyncState>(SyncState.Idle)

    val state: StateFlow<SyncState> = _state.asStateFlow()
    val pendingUploads: Flow<Int> = dao.pendingUploads()
    val account: Flow<ActiveAccount?> = combine(dao.observeAccount(), preferences.token) { account, token ->
        account?.let { ActiveAccount(it.businessName, it.email, sessionExpired = token == null) }
    }

    suspend fun register(data: RegisterSeller) = enter(api.register(data))

    suspend fun signIn(data: SignIn) = enter(api.signIn(data))

    /** Anything recorded before signing in is kept and uploaded to the account. */
    private suspend fun enter(session: Session) = mutex.withLock {
        val current = dao.account()
        val seller = session.seller
        if (current != null && current.sellerId != seller.id.toString()) {
            ignoringFailures { api.signOut(session.token) }
            throw OtherAccountException()
        }
        if (current == null) dao.save(LocalAccount(seller.id.toString(), seller.businessName, seller.email))
        preferences.setToken(session.token)
        onSignedIn()
    }

    /** Deletes the data on this phone; whatever was uploaded stays in the account. */
    suspend fun signOut() = mutex.withLock {
        preferences.token()?.let { token -> ignoringFailures { api.signOut(token) } }
        preferences.setToken(null)
        database.withTransaction {
            dao.deleteReceipts()
            dao.deleteCatalog()
            dao.deleteAccount()
        }
        photos.deleteAll()
        _state.value = SyncState.Idle
    }

    suspend fun sync(): SyncState = mutex.withLock {
        val token = preferences.token() ?: return SyncState.Idle
        if (dao.account() == null) return SyncState.Idle
        _state.value = SyncState.Syncing
        val result = try {
            val rejection = push(token)
            pull(token)
            if (rejection == null) SyncState.UpToDate else SyncState.Error(rejection)
        } catch (_: IOException) {
            SyncState.Offline
        } catch (e: ServerException) {
            if (e.sessionExpired) preferences.setToken(null)
            SyncState.Error(if (e.sessionExpired) "Tu sesión terminó. Vuelve a entrar." else e.message.orEmpty())
        } catch (e: CancellationException) {
            _state.value = SyncState.Idle
            throw e
        }
        _state.value = result
        result
    }

    /** Returns the reason if the server rejected something; the rest is uploaded anyway. */
    private suspend fun push(token: String): String? {
        var rejection: String? = null

        suspend fun attempt(what: String, block: suspend () -> Unit) {
            try {
                block()
            } catch (e: ServerException) {
                if (e.error == null || e.code == ErrorCode.INTERNAL) throw e
                rejection = "No se pudo subir $what: ${e.message}"
            }
        }

        for (type in dao.typesToUpload()) attempt(type.name) {
            api.saveType(token, type.id, SaveDepositType(type.name, type.category, type.amount, type.active))
            dao.markTypeUploaded(type.id, type.version)
        }
        for (type in dao.photosToUpload()) attempt("la foto de ${type.name}") {
            val file = checkNotNull(type.photoFile)
            val stored = api.uploadPhoto(token, type.id, photos.file(file).readBytes())
            dao.markPhotoUploaded(type.id, file, stored.photoUpdatedAt?.toEpochMilliseconds())
        }
        for (full in dao.receiptsToUpload()) {
            val newReceipt = full.toStored().receipt
            attempt("el cobro ${newReceipt.code}") {
                val data = CreateReceipt(newReceipt.code, newReceipt.lines, newReceipt.createdAt, newReceipt.expiresAt)
                api.createReceipt(token, full.receipt.id, data)
                dao.markReceiptUploaded(full.receipt.id)
            }
        }
        for (full in dao.refundsToUpload()) {
            val local = full.refund
            if (dao.receipt(local.receiptId)?.receipt?.needsUpload != false) continue
            val refund = full.toRefund()
            attempt("una devolución") {
                val data = RegisterRefund(
                    refund.id, refund.refundedAt, refund.items, local.acceptExpired,
                )
                val rejected = try {
                    api.refund(token, local.receiptId, data)
                    false
                } catch (e: ServerException) {
                    if (e.code != ErrorCode.ALREADY_REFUNDED) throw e
                    true
                }
                database.withTransaction {
                    dao.resolveRefund(local.id, rejected)
                    dao.recalculateOwed(local.receiptId)
                }
            }
        }
        return rejection
    }

    private suspend fun pull(token: String) {
        do {
            val changes = api.changes(token, since = checkNotNull(dao.account()).revision)
            merge(changes)
        } while (changes.hasMore)
        for (type in dao.photosToDownload()) {
            val file = photos.save(type.id, api.downloadPhoto(token, type.id))
            // If the seller picked another photo in the meantime, theirs wins.
            val leftover = if (dao.markPhotoDownloaded(type.id, file) == 0) file else type.photoFile
            leftover?.let(photos::delete)
        }
    }

    /** Data and revision are saved together: if anything fails, the same page is requested again. */
    private suspend fun merge(changes: Changes) = database.withTransaction {
        changes.depositTypes.forEach { merge(it) }
        changes.receipts.forEach { merge(it) }
        dao.advanceRevision(changes.revision)
    }

    private suspend fun merge(remote: DepositType) {
        val id = remote.id.toString()
        val local = dao.type(id)
        val photoVersion = remote.photoUpdatedAt?.toEpochMilliseconds()
        val withPhoto = (local ?: LocalDepositType(id, remote.name, remote.category, remote.amount.value, remote.active))
            .let {
                val hasNew = photoVersion != null && photoVersion != it.photoUpdatedAt && !it.photoToUpload
                it.copy(photoUpdatedAt = photoVersion, photoToDownload = it.photoToDownload || hasNew)
            }
        // Local edits not yet uploaded are newer than what the server has.
        dao.save(
            if (withPhoto.needsUpload) withPhoto
            else withPhoto.copy(
                name = remote.name,
                category = remote.category,
                amountCents = remote.amount.value,
                active = remote.active,
            ),
        )
    }

    private suspend fun merge(remote: Receipt) {
        val id = remote.id.toString()
        dao.save(remote.toLocal(needsUpload = false))
        dao.saveLines(remote.localLines())
        remote.refunds.forEach {
            dao.save(LocalRefund(it.id.toString(), id, it.refundedAt.toEpochMilliseconds()))
            dao.saveItems(it.localItems())
        }
        // There may be local refunds not uploaded yet that the server's total does not include.
        dao.recalculateOwed(id)
    }

    private suspend fun ignoringFailures(block: suspend () -> Unit) {
        try {
            block()
        } catch (_: IOException) {
        } catch (_: ServerException) {
        }
    }
}
