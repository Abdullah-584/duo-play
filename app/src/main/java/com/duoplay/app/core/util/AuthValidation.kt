package com.duoplay.app.core.util

/**
 * Pure-Kotlin validation for the auth forms. Shared by the auth view
 * models (UI) and LocalAuthRepository (offline sign-in / sign-up), so
 * the rules are the same everywhere and are covered by standalone unit
 * tests (no Android imports here).
 *
 * The rules deliberately match what Supabase enforces server-side:
 * Supabase Auth requires a password of at least 6 characters, so a
 * shorter password is rejected locally with the same message instead of
 * a round-trip that fails.
 */
object AuthValidation {

    /** Minimum password length enforced by Supabase Auth. */
    const val MIN_PASSWORD_LENGTH = 6

    fun isValidEmail(email: String): Boolean {
        val trimmed = email.trim()
        if (trimmed.isEmpty()) return false
        val at = trimmed.indexOf("@")
        if (at <= 0) return false
        val domain = trimmed.substring(at + 1)
        return domain.contains(".") && domain.indexOf(".") > 0 &&
            domain.indexOf(".") < domain.length - 1
    }

    /**
     * Returns the error message for [password], or null when it is
     * acceptable. Null is also returned for a blank password only when
     * [allowBlank] is true (never used by the submit path: the form
     * always requires a password).
     */
    fun passwordError(password: String): String? =
        if (password.length < MIN_PASSWORD_LENGTH) {
            "Password must be at least $MIN_PASSWORD_LENGTH characters."
        } else {
            null
        }

    /** Returns the error message for a sign-up display name, or null. */
    fun displayNameError(displayName: String): String? =
        if (displayName.isBlank()) "Enter a display name." else null

    /** Returns the error message for [email], or null when it is valid. */
    fun emailError(email: String): String? =
        if (!isValidEmail(email)) "Enter a valid email address." else null
}
