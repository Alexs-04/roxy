package com.korebit.roxy.data

import android.app.Application
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.korebit.roxy.server.PasswordHasher
import com.korebit.roxy.server.ServerDatabase
import com.korebit.roxy.server.roxy
import com.korebit.roxy.shared.Category
import com.korebit.roxy.shared.Cents
import com.korebit.roxy.shared.RefundedItem
import com.korebit.roxy.shared.RegisterSeller
import com.korebit.roxy.shared.SaveDepositType
import com.korebit.roxy.shared.SignIn
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.uuid.Uuid

/** Several phones against the real server and its PostgreSQL. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class SyncTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val email = "${Uuid.random()}@store.mx"
    private val registration = RegisterSeller("Abarrotes Lupita", email, "secret123")
    private val credentials = SignIn(email, "secret123")

    private inner class Phone(clock: Clock = Clock.System) {
        private val folder: File = temporary.newFolder()
        private val context = ApplicationProvider.getApplicationContext<Application>()
        private val database = Room.inMemoryDatabaseBuilder(context, LocalDatabase::class.java).build()
        val preferences = UserPreferences(PreferenceDataStoreFactory.create { File(folder, "p.preferences_pb") })
        val photos = Photos(context, File(folder, "photos"))
        val repository = RoxyRepository(database, photos, clock, onChange = {})
        val synchronizer = Synchronizer(database, RoxyApi(serverUrl), preferences, photos, onSignedIn = {})
        val offline = Synchronizer(database, RoxyApi("http://127.0.0.1:1"), preferences, photos, onSignedIn = {})

        init {
            runBlocking { repository.seedCatalog() }
        }

        suspend fun sync() = assertEquals(SyncState.UpToDate, synchronizer.sync())
        suspend fun catalog() = repository.catalog.first()
        suspend fun storedReceipt(id: String) = assertNotNull(repository.receipt(id).first())
        suspend fun charge(items: Int) = repository.charge(mapOf(catalog().first() to items), validity = null)
        suspend fun refund(id: String, items: Int) =
            repository.refund(id, listOf(RefundedItem(0, items)), acceptExpired = false)
    }

    @Test
    fun `work done without an account is uploaded on sign up and shows up on another phone`() = runBlocking {
        val phoneA = Phone()
        val receiptId = phoneA.charge(3)
        assertEquals(RefundResult.Done, phoneA.refund(receiptId, 1))
        phoneA.repository.saveType(null, SaveDepositType("Caja", Category.OTHER, Cents(4_550)), photo = JPEG)
        phoneA.synchronizer.register(registration)
        phoneA.sync()
        assertEquals(0, phoneA.synchronizer.pendingUploads.first())

        val phoneB = Phone()
        phoneB.synchronizer.signIn(credentials)
        phoneB.sync()
        assertEquals(phoneA.storedReceipt(receiptId).receipt, phoneB.storedReceipt(receiptId).receipt)
        assertEquals(phoneA.repository.summary.first(), phoneB.repository.summary.first())
        // The three preloaded types are not duplicated when both phones are merged.
        assertEquals(phoneA.catalog().map { it.id to it.name }, phoneB.catalog().map { it.id to it.name })
        assertEquals(4, phoneB.catalog().size)
        val crate = phoneB.catalog().single { it.name == "Caja" }
        assertContentEquals(JPEG, phoneB.photos.file(assertNotNull(crate.photoFile)).readBytes())
    }

    @Test
    fun `two offline phones cannot refund the same containers`() = runBlocking {
        val phoneA = Phone().apply { synchronizer.register(registration) }
        val receiptId = phoneA.charge(3)
        phoneA.sync()
        val phoneB = Phone().apply { synchronizer.signIn(credentials) }
        phoneB.sync()

        phoneA.refund(receiptId, 2)
        phoneB.refund(receiptId, 2)
        phoneA.sync()
        phoneB.sync()
        phoneA.sync()

        assertEquals(listOf(1), phoneA.storedReceipt(receiptId).receipt.pending)
        assertEquals(phoneA.storedReceipt(receiptId).receipt, phoneB.storedReceipt(receiptId).receipt)
        assertTrue(phoneA.storedReceipt(receiptId).rejected.isEmpty())
        assertEquals(1, phoneB.storedReceipt(receiptId).rejected.size)
        assertEquals(0, phoneB.synchronizer.pendingUploads.first())
    }

    @Test
    fun `a pending local edit survives downloading changes`() = runBlocking {
        val phoneA = Phone().apply { synchronizer.register(registration) }
        phoneA.sync()
        val phoneB = Phone().apply { synchronizer.signIn(credentials) }
        phoneB.sync()
        val type = phoneA.catalog().first()
        suspend fun Phone.price(pesos: Int) =
            repository.saveType(type.id, SaveDepositType(type.name, type.category, Cents.ofPesos(pesos)), null)

        phoneA.price(20)
        phoneA.sync()
        phoneB.price(25)
        phoneB.sync()
        phoneA.sync()
        assertEquals(listOf(2_500L, 2_500L), listOf(phoneA, phoneB).map { it.catalog().first().amountCents })
    }

    @Test
    fun `work continues offline and nothing is lost`() = runBlocking {
        val isolated = Phone().apply { synchronizer.register(registration) }
        val receiptId = isolated.charge(2)
        assertEquals(SyncState.Offline, isolated.offline.sync())
        assertEquals(RefundResult.Done, isolated.refund(receiptId, 2))
        assertEquals(RefundResult.AlreadyRefunded, isolated.refund(receiptId, 1))
        assertEquals(2, isolated.synchronizer.pendingUploads.first())
        isolated.sync()
        assertEquals(0, isolated.synchronizer.pendingUploads.first())
    }

    @Test
    fun `an expired receipt is only refunded if the seller accepts it`() = runBlocking {
        var now = Clock.System.now() - 40.days
        val phoneA = Phone(clock = object : Clock { override fun now() = now }).apply { synchronizer.register(registration) }
        val receiptId = phoneA.repository.charge(mapOf(phoneA.catalog().first() to 1), validity = 30.days)
        now = Clock.System.now()
        assertEquals(RefundResult.Expired, phoneA.refund(receiptId, 1))
        val items = listOf(RefundedItem(0, 1))
        assertEquals(RefundResult.Done, phoneA.repository.refund(receiptId, items, acceptExpired = true))
        phoneA.sync()
        assertEquals(listOf(0), phoneA.storedReceipt(receiptId).receipt.pending)
    }

    @Test
    fun `an invalid session asks to sign in again without deleting receipts`() = runBlocking {
        val phoneA = Phone().apply { synchronizer.register(registration) }
        val receiptId = phoneA.charge(1)
        phoneA.preferences.setToken("expired")
        assertTrue(phoneA.synchronizer.sync() is SyncState.Error)
        assertEquals(true, phoneA.synchronizer.account.first()?.sessionExpired)

        val other = registration.copy(email = "other-$email")
        assertFailsWith<OtherAccountException> { phoneA.synchronizer.register(other) }
        phoneA.synchronizer.signIn(credentials)
        phoneA.sync()
        assertEquals(false, phoneA.storedReceipt(receiptId).needsUpload)
    }

    @Test
    fun `signing out clears the phone but not the account`() = runBlocking {
        val phoneA = Phone().apply { synchronizer.register(registration) }
        val receiptId = phoneA.charge(1)
        phoneA.sync()
        phoneA.synchronizer.signOut()
        assertEquals(null, phoneA.repository.receipt(receiptId).first())
        assertEquals(null, phoneA.synchronizer.account.first())
        phoneA.synchronizer.signIn(credentials)
        phoneA.sync()
        assertEquals(1, phoneA.storedReceipt(receiptId).receipt.pending.single())
    }

    private companion object {
        val JPEG = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1, 2, 3)

        // Robolectric exposes every resource twice, which the library finder treats as an error.
        val postgres: EmbeddedPostgres by lazy {
            EmbeddedPostgres.builder().setPgBinaryResolver { system, arch ->
                SyncTest::class.java.getResourceAsStream("/postgres-$system-$arch.txz".lowercase())
            }.start()
        }
        val server by lazy {
            embeddedServer(Netty, port = 0, host = "127.0.0.1") {
                roxy(ServerDatabase.connect(postgres.postgresDatabase), PasswordHasher(1_000), attemptsPerMinute = 1_000)
            }.start()
        }
        val serverUrl: String by lazy {
            "http://127.0.0.1:${runBlocking { server.engine.resolvedConnectors().first().port }}"
        }

        @JvmStatic
        @AfterClass
        fun shutDown() {
            server.stop(0, 0)
            postgres.close()
        }
    }
}
