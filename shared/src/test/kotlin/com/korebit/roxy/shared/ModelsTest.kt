package com.korebit.roxy.shared

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant
import kotlin.uuid.Uuid

class ModelsTest {
    private val now = Instant.parse("2026-12-24T12:00:00Z")

    private fun line(pesos: Int, quantity: Int) =
        ReceiptLine(Uuid.random(), "Envase", Cents.ofPesos(pesos), quantity)

    private fun receipt(expiresAt: Instant? = null) =
        Receipt(Uuid.random(), ReceiptCode.generate(), listOf(line(10, 3), line(120, 1)), now, expiresAt)

    @Test
    fun `formats Mexican pesos`() {
        assertEquals("$0.05 MXN", Cents(5).format())
        assertEquals("$10.00 MXN", Cents.ofPesos(10).format())
        assertEquals("$1,234,567.89 MXN", Cents(123_456_789).format())
        assertEquals("-$100.00 MXN", Cents(-10_000).format())
    }

    @Test
    fun `adds up the total of all lines`() = assertEquals(Cents.ofPesos(150), receipt().total)

    @Test
    fun `status depends on expiration and refunds`() {
        val expiring = receipt(expiresAt = now + 30.days)
        assertEquals(ReceiptStatus.ACTIVE, expiring.status(now + 30.days - 1.milliseconds))
        assertEquals(ReceiptStatus.EXPIRED, expiring.status(now + 30.days))
        assertEquals(ReceiptStatus.ACTIVE, receipt().status(now + 3650.days))
        val refunded = expiring.copy(
            refunds = listOf(refund(0 to 3), refund(1 to 1)),
        )
        assertEquals(ReceiptStatus.REFUNDED, refunded.status(now + 60.days))
    }

    private fun refund(vararg items: Pair<Int, Int>) =
        Refund(Uuid.random(), now + 1.days, items.map { (line, quantity) -> RefundedItem(line, quantity) })

    @Test
    fun `a partial refund leaves the rest pending`() {
        val partial = receipt().copy(refunds = listOf(refund(0 to 1), refund(0 to 1, 1 to 1)))
        assertEquals(listOf(1, 0), partial.pending)
        assertEquals(Cents.ofPesos(10), partial.totalPending)
        assertEquals(ReceiptStatus.ACTIVE, partial.status(now))
        assertTrue(partial.canRefund(listOf(RefundedItem(0, 1))))
        for (excess in listOf(RefundedItem(0, 2), RefundedItem(1, 1), RefundedItem(2, 1), RefundedItem(-1, 1))) {
            assertTrue(!partial.canRefund(listOf(excess)), "$excess")
        }
    }

    @Test
    fun `validates the items of a refund`() {
        fun errors(vararg items: RefundedItem) =
            RegisterRefund(Uuid.random(), now, items.toList()).validate().map { it.field }
        assertEquals(emptyList(), errors(RefundedItem(0, 1), RefundedItem(1, 1)))
        assertEquals(listOf("items"), errors())
        assertEquals(listOf("items"), errors(RefundedItem(0, 0)))
        assertEquals(listOf("items"), errors(RefundedItem(0, 1), RefundedItem(0, 1)))
    }

    @Test
    fun `parses the code however the seller types it`() {
        val code = ReceiptCode("RX-7K4M2P")
        for (text in listOf("RX-7K4M2P", "rx7k4m2p", " 7k4 m2p ", "7K4-M2P")) {
            assertEquals(code, ReceiptCode.parse(text), text)
        }
        // A body starting with RX must not be mistaken for the prefix.
        assertEquals(ReceiptCode("RX-RX4M2P"), ReceiptCode.parse("rx4m2p"))
        for (text in listOf("", "RX-", "7K4M2", "7K4M2PP", "7K4M20", "ñK4M2P")) {
            assertNull(ReceiptCode.parse(text), text)
        }
    }

    @Test
    fun `generated codes are readable`() = repeat(1_000) {
        val code = ReceiptCode.generate()
        assertEquals(code, ReceiptCode.parse(code.value))
    }

    @Test
    fun `rejects an invalid code when deserializing`() {
        assertEquals(ReceiptCode("RX-7K4M2P"), Json.decodeFromString("\"RX-7K4M2P\""))
        assertFails { Json.decodeFromString<ReceiptCode>("\"anything\"") }
    }

    @Test
    fun `the QR keeps the id and other QRs are rejected`() {
        val id = Uuid.random()
        assertEquals(id, QrContent.parse(QrContent.encode(id)))
        for (text in listOf("https://example.com", "roxy:receipt:123", id.toString())) {
            assertNull(QrContent.parse(text), text)
        }
    }

    @Test
    fun `a receipt survives a JSON round trip`() {
        val original = receipt(expiresAt = now + 1.days).copy(refunds = listOf(refund(0 to 2)))
        assertEquals(original, Json.decodeFromString(Json.encodeToString(original)))
    }

    @Test
    fun `validates input data`() {
        val valid = SaveDepositType("Caja", Category.OTHER, Cents.ofPesos(50))
        assertTrue(valid.validate().isEmpty())
        assertEquals(listOf("name"), valid.copy(name = " ").validate().map { it.field })
        assertEquals(listOf("name"), valid.copy(name = "a\u0000b").validate().map { it.field })
        assertEquals(listOf("amount"), valid.copy(amount = Cents(0)).validate().map { it.field })

        val charge = CreateReceipt(ReceiptCode.generate(), listOf(line(10, 1)), now)
        assertTrue(charge.validate(now).isEmpty())
        assertEquals(listOf("lines"), charge.copy(lines = emptyList()).validate(now).map { it.field })
        assertEquals(
            listOf("lines[0].quantity"),
            charge.copy(lines = listOf(line(10, 0))).validate(now).map { it.field },
        )
        assertEquals(listOf("createdAt"), charge.copy(createdAt = now + 2.days).validate(now).map { it.field })
        assertEquals(listOf("expiresAt"), charge.copy(expiresAt = now).validate(now).map { it.field })
    }

    @Test
    fun `the initial catalog is valid`() = assertTrue(INITIAL_CATALOG.all {
        SaveDepositType(it.name, it.category, it.amount).validate().isEmpty()
    })

    @Test
    fun `the password does not appear in toString`() {
        assertTrue("secret123" !in RegisterSeller("Store", "a@b.mx", "secret123").toString())
        assertTrue("secret123" !in SignIn("a@b.mx", "secret123").toString())
    }
}
