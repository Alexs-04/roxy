package com.korebit.roxy.server

import com.korebit.roxy.shared.Category
import com.korebit.roxy.shared.Cents
import com.korebit.roxy.shared.Changes
import com.korebit.roxy.shared.CreateReceipt
import com.korebit.roxy.shared.DepositType
import com.korebit.roxy.shared.ErrorApi
import com.korebit.roxy.shared.ErrorCode
import com.korebit.roxy.shared.INITIAL_CATALOG
import com.korebit.roxy.shared.Receipt
import com.korebit.roxy.shared.ReceiptCode
import com.korebit.roxy.shared.ReceiptLine
import com.korebit.roxy.shared.ReceiptStatus
import com.korebit.roxy.shared.RefundedItem
import com.korebit.roxy.shared.RegisterRefund
import com.korebit.roxy.shared.RegisterSeller
import com.korebit.roxy.shared.SaveDepositType
import com.korebit.roxy.shared.Session
import com.korebit.roxy.shared.SignIn
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlin.uuid.Uuid

/** Real, temporary PostgreSQL owned by the tests; no installed database is touched. */
private val dataSource by lazy { EmbeddedPostgres.start().postgresDatabase }

private class FixedClock(var now: Instant = Instant.parse("2026-12-24T12:00:00Z")) : Clock {
    override fun now() = now
}

class ServerTest {
    private val clock = FixedClock()
    private val password = "secret123"

    private fun testServer(attemptsPerMinute: Int = 1_000, block: suspend ApplicationTestBuilder.() -> Unit) =
        testApplication {
            application { roxy(ServerDatabase.connect(dataSource), PasswordHasher(1_000), clock, attemptsPerMinute) }
            block()
        }

    private fun ApplicationTestBuilder.client(token: String? = null) = createClient {
        install(ContentNegotiation) { json() }
        defaultRequest {
            contentType(ContentType.Application.Json)
            token?.let { bearerAuth(it) }
        }
    }

    private suspend fun ApplicationTestBuilder.register(email: String = "${Uuid.random()}@store.mx"): Session {
        val response = client().post("/v1/sellers") {
            setBody(RegisterSeller("Abarrotes Lupita", email, password))
        }
        assertEquals(HttpStatusCode.Created, response.status)
        return response.body()
    }

    private suspend fun ApplicationTestBuilder.seller() = client(register().token)

    private suspend fun HttpClient.changes(since: Long = 0, limit: Int = 200): Changes =
        get("/v1/changes?since=$since&limit=$limit").body()

    private suspend fun HttpClient.catalog() = changes().depositTypes

    private suspend fun HttpClient.receipts() = changes().receipts

    private fun refund(quantity: Int = 3, line: Int = 0) =
        RegisterRefund(Uuid.random(), clock.now, listOf(RefundedItem(line, quantity)))

    private suspend fun HttpClient.newCharge(expiresAt: Instant? = null): CreateReceipt {
        val type = catalog().first()
        return CreateReceipt(
            ReceiptCode.generate(),
            listOf(ReceiptLine(type.id, type.name, type.amount, 3)),
            clock.now,
            expiresAt,
        )
    }

    private suspend fun HttpClient.create(data: CreateReceipt, id: Uuid = Uuid.random()) =
        put("/v1/receipts/$id") { setBody(data) }

    private suspend fun HttpClient.refund(id: Uuid, data: RegisterRefund) =
        post("/v1/receipts/$id/refunds") { setBody(data) }

    private suspend fun assertError(status: HttpStatusCode, code: ErrorCode, response: HttpResponse): ErrorApi {
        assertEquals(status, response.status)
        return response.body<ErrorApi>().also { assertEquals(code, it.code) }
    }

    @Test
    fun `a new seller receives the initial catalog`() = testServer {
        val catalog = seller().catalog()
        assertEquals(INITIAL_CATALOG, catalog)
    }

    @Test
    fun `full session lifecycle`() = testServer {
        val email = "Lupita.${Uuid.random()}@Store.mx"
        register(email)
        val anonymous = client()
        assertError(
            HttpStatusCode.Conflict,
            ErrorCode.EMAIL_IN_USE,
            anonymous.post("/v1/sellers") { setBody(RegisterSeller("Other store", email.uppercase(), password)) },
        )
        for (bad in listOf(SignIn(email, "wrong"), SignIn("nobody@store.mx", password))) {
            assertError(
                HttpStatusCode.Unauthorized,
                ErrorCode.INVALID_CREDENTIALS,
                anonymous.post("/v1/session") { setBody(bad) },
            )
        }
        val session: Session = anonymous.post("/v1/session") { setBody(SignIn(" $email ", password)) }.body()
        val client = client(session.token)
        assertEquals(HttpStatusCode.OK, client.get("/v1/changes").status)
        assertEquals(HttpStatusCode.NoContent, client.delete("/v1/session").status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/v1/changes").status)
    }

    @Test
    fun `no access without a token or with an expired session`() = testServer {
        assertEquals(HttpStatusCode.Unauthorized, client().get("/v1/changes").status)
        assertEquals(HttpStatusCode.Unauthorized, client("made-up").get("/v1/changes").status)
        val client = seller()
        clock.now += 91.days
        assertEquals(HttpStatusCode.Unauthorized, client.get("/v1/changes").status)
    }

    @Test
    fun `limits sign in attempts`() = testServer(attemptsPerMinute = 2) {
        val statuses = List(3) { client().post("/v1/session") { setBody(SignIn("a@b.mx", "x")) }.status }
        assertEquals(
            listOf(HttpStatusCode.Unauthorized, HttpStatusCode.Unauthorized, HttpStatusCode.TooManyRequests),
            statuses,
        )
    }

    @Test
    fun `creates and edits custom deposit types`() = testServer {
        val client = seller()
        val id = Uuid.random()
        val crate = SaveDepositType("Caja de madera", Category.OTHER, Cents(4_550))
        repeat(2) { client.put("/v1/deposit-types/$id") { setBody(crate) } }
        client.put("/v1/deposit-types/$id") { setBody(crate.copy(amount = Cents.ofPesos(60), active = false)) }
        assertEquals(
            listOf(DepositType(id, "Caja de madera", Category.OTHER, Cents.ofPesos(60), active = false)),
            client.catalog().filter { it.id == id },
        )
        val error = assertError(
            HttpStatusCode.UnprocessableEntity,
            ErrorCode.INVALID_DATA,
            client.put("/v1/deposit-types/$id") { setBody(crate.copy(name = "", amount = Cents(-1))) },
        )
        assertEquals(listOf("name", "amount"), error.fields.map { it.field })
    }

    @Test
    fun `stores the product photo`() = testServer {
        val client = seller()
        val id = client.catalog().first().id
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3)
        suspend fun push(bytes: ByteArray) = client.put("/v1/deposit-types/$id/photo") {
            contentType(ContentType.Application.OctetStream)
            setBody(bytes)
        }
        assertError(HttpStatusCode.NotFound, ErrorCode.NOT_FOUND, client.get("/v1/deposit-types/$id/photo"))
        val stored: DepositType = push(png).body()
        assertNotNull(stored.photoUpdatedAt)
        val photo = client.get("/v1/deposit-types/$id/photo")
        assertEquals(ContentType.Image.PNG, photo.contentType())
        assertContentEquals(png, photo.bodyAsBytes())

        assertError(
            HttpStatusCode.UnprocessableEntity,
            ErrorCode.INVALID_DATA,
            push("<script>".toByteArray()),
        )
        assertError(
            HttpStatusCode.PayloadTooLarge,
            ErrorCode.INVALID_DATA,
            push(png + ByteArray(2 * 1024 * 1024)),
        )
    }

    @Test
    fun `charges, looks up and refunds`() = testServer {
        val client = seller()
        val id = Uuid.random()
        val created: Receipt = client.create(client.newCharge(expiresAt = clock.now + 30.days), id).body()
        assertTrue(created.refunds.isEmpty())
        assertEquals(created, client.get("/v1/receipts/$id").body())
        val dictated = created.code.value.lowercase().removePrefix("rx-")
        assertEquals(created, client.get("/v1/receipts/code/$dictated").body())

        clock.now += 1.days
        client.refund(id, refund(quantity = 1))
        val partial: Receipt = client.get("/v1/receipts/$id").body()
        assertEquals(listOf(2), partial.pending)
        assertEquals(ReceiptStatus.ACTIVE, partial.status(clock.now))
        assertError(HttpStatusCode.Conflict, ErrorCode.ALREADY_REFUNDED, client.refund(id, refund(quantity = 3)))

        val refunded: Receipt = client.refund(id, refund(quantity = 2)).body()
        assertEquals(ReceiptStatus.REFUNDED, refunded.status(clock.now))
        assertEquals(listOf(refunded), client.receipts())
    }

    @Test
    fun `changes arrive in pages without gaps`() = testServer {
        val client = seller()
        val ids = List(5) { Uuid.random() }
        ids.forEach { client.create(client.newCharge(), it) }
        client.refund(ids[0], refund())

        val received = mutableListOf<Uuid>()
        var page = client.changes(limit = 3)
        assertEquals(3, page.depositTypes.size)
        while (true) {
            received += page.receipts.map { it.id }
            if (!page.hasMore) break
            page = client.changes(page.revision, limit = 3)
        }
        // The refunded one changed last, so it arrives last and only once.
        assertEquals(ids.drop(1) + ids[0], received)

        val upToDate = client.changes(page.revision)
        assertEquals(Changes(page.revision, emptyList(), emptyList(), hasMore = false), upToDate)
        client.refund(ids[1], refund(quantity = 1))
        assertEquals(listOf(ids[1]), client.changes(page.revision).receipts.map { it.id })
    }

    @Test
    fun `cannot refund twice, but can retry`() = testServer {
        val client = seller()
        val id = Uuid.random()
        client.create(client.newCharge(), id)
        val refund = refund()
        val first: Receipt = client.refund(id, refund).body()
        assertEquals(first, client.refund(id, refund).body())
        val error = assertError(
            HttpStatusCode.Conflict,
            ErrorCode.ALREADY_REFUNDED,
            client.refund(id, refund.copy(id = Uuid.random())),
        )
        assertEquals(first, error.receipt)
    }

    @Test
    fun `only one of several simultaneous refunds wins`() = testServer {
        val client = seller()
        val id = Uuid.random()
        client.create(client.newCharge(), id)
        val statuses = coroutineScope {
            List(8) { async { client.refund(id, refund(quantity = 2)).status } }.awaitAll()
        }
        assertEquals(1, statuses.count { it == HttpStatusCode.OK }, "$statuses")
        assertEquals(7, statuses.count { it == HttpStatusCode.Conflict }, "$statuses")
    }

    @Test
    fun `an expired receipt requires confirmation`() = testServer {
        val client = seller()
        val id = Uuid.random()
        client.create(client.newCharge(expiresAt = clock.now + 1.days), id)
        clock.now += 2.days
        val refund = refund()
        assertError(HttpStatusCode.Conflict, ErrorCode.EXPIRED, client.refund(id, refund))
        assertEquals(HttpStatusCode.OK, client.refund(id, refund.copy(acceptExpired = true)).status)
    }

    @Test
    fun `resending a charge neither duplicates nor alters it`() = testServer {
        val client = seller()
        val id = Uuid.random()
        val charge = client.newCharge()
        val responses = coroutineScope { List(4) { async { client.create(charge, id) } }.awaitAll() }
        assertTrue(responses.all { it.status == HttpStatusCode.OK })
        assertEquals(1, client.receipts().size)

        val foreign = charge.copy(lines = charge.lines.map { it.copy(depositTypeId = Uuid.random()) })
        assertError(HttpStatusCode.UnprocessableEntity, ErrorCode.INVALID_DATA, client.create(foreign))
        val altered = charge.copy(lines = charge.lines.map { it.copy(quantity = 99) })
        assertError(HttpStatusCode.Conflict, ErrorCode.ID_IN_USE, client.create(altered, id))
        assertError(HttpStatusCode.Conflict, ErrorCode.CODE_IN_USE, client.create(charge))
    }

    @Test
    fun `changing the price does not alter past charges`() = testServer {
        val client = seller()
        val id = Uuid.random()
        val created: Receipt = client.create(client.newCharge(), id).body()
        val type = client.catalog().first()
        client.put("/v1/deposit-types/${type.id}") {
            setBody(SaveDepositType("Another name", type.category, type.amount + Cents.ofPesos(5)))
        }
        assertNotEquals(type, client.catalog().first { it.id == type.id })
        assertEquals(created, client.get("/v1/receipts/$id").body())
    }

    @Test
    fun `a seller cannot see or touch data from another`() = testServer {
        val owner = seller()
        val intruder = seller()
        val id = Uuid.random()
        val charge = owner.newCharge()
        owner.create(charge, id)
        val type = owner.catalog().first()

        val foreign = HttpStatusCode.NotFound to ErrorCode.NOT_FOUND
        val refund = refund()
        assertError(foreign.first, foreign.second, intruder.get("/v1/receipts/$id"))
        assertError(foreign.first, foreign.second, intruder.get("/v1/receipts/code/${charge.code}"))
        assertError(foreign.first, foreign.second, intruder.refund(id, refund))
        assertEquals(emptyList(), intruder.receipts())
                assertError(HttpStatusCode.Conflict, ErrorCode.ID_IN_USE, intruder.create(intruder.newCharge(), id))
        intruder.put("/v1/deposit-types/${type.id}") {
            setBody(SaveDepositType("Stolen", Category.OTHER, Cents(1)))
        }
        assertEquals(type, owner.catalog().first { it.id == type.id })
    }

    @Test
    fun `gives clear answers to malformed requests`() = testServer {
        val client = seller()
        val bad = client.put("/v1/receipts/${Uuid.random()}") { setBody("""{"code":"XX"}""") }
        assertError(HttpStatusCode.BadRequest, ErrorCode.INVALID_DATA, bad)
        val plainText = client.put("/v1/receipts/${Uuid.random()}") {
            contentType(ContentType.Text.Plain)
            setBody("hello")
        }
        assertError(HttpStatusCode.UnsupportedMediaType, ErrorCode.INVALID_DATA, plainText)
        assertError(HttpStatusCode.NotFound, ErrorCode.NOT_FOUND, client.get("/v1/receipts/not-a-uuid"))
        assertError(
            HttpStatusCode.UnprocessableEntity,
            ErrorCode.INVALID_DATA,
            client.get("/v1/changes?limit=0"),
        )
    }
}
