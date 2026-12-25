package com.korebit.roxy.shared

import kotlinx.serialization.Serializable
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val EMAIL_FORMAT = Regex("""[^\s@]+@[^\s@]+\.[^\s@]+""")

@Serializable
data class Seller(val id: Uuid, val businessName: String, val email: String)

@Serializable
data class RegisterSeller(val businessName: String, val email: String, val password: String) {
    fun validate(): List<FieldError> = validation {
        text("businessName", businessName, Limits.NAME)
        text("email", email, Limits.EMAIL)
        ensure(EMAIL_FORMAT.matches(email.trim()), "email") { "No parece un correo válido" }
        ensure(password.length in Limits.PASSWORD, "password") {
            "Debe tener entre ${Limits.PASSWORD.first} y ${Limits.PASSWORD.last} caracteres"
        }
    }

    // Otherwise the generated toString() would write the password to any log.
    override fun toString() = "RegisterSeller(businessName=$businessName)"
}

@Serializable
data class SignIn(val email: String, val password: String) {
    override fun toString() = "SignIn"
}

@Serializable
data class Session(val token: String, val expiresAt: Instant, val seller: Seller) {
    override fun toString() = "Session(seller=${seller.id})"
}
