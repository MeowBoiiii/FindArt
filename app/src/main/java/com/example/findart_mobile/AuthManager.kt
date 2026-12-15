package com.example.findart_mobile

import android.content.Context
import java.security.MessageDigest

data class UserProfile(
    val email: String,
    val name: String,
    val preferredTypes: Set<String>
)

class AuthManager(context: Context) {

    private val prefs = context.getSharedPreferences("findart_auth", Context.MODE_PRIVATE)

    fun getCurrentUser(): UserProfile? {
        val email = prefs.getString("current_email", null) ?: return null
        val name = prefs.getString("user_name_$email", null) ?: return null
        val types = prefs.getStringSet("user_types_$email", emptySet()) ?: emptySet()
        return UserProfile(email = email, name = name, preferredTypes = types)
    }

    fun register(name: String, email: String, password: String): Result<UserProfile> {
        val cleanName = name.trim()
        val cleanEmail = email.trim().lowercase()

        if (cleanName.length < 2) {
            return Result.failure(IllegalArgumentException("Podaj imię (min. 2 znaki)."))
        }
        if (!cleanEmail.contains("@") || !cleanEmail.contains(".")) {
            return Result.failure(IllegalArgumentException("Podaj poprawny adres e-mail."))
        }
        if (password.length < 6) {
            return Result.failure(IllegalArgumentException("Hasło musi mieć min. 6 znaków."))
        }
        if (prefs.contains("user_pass_$cleanEmail")) {
            return Result.failure(IllegalArgumentException("Konto z tym adresem już istnieje."))
        }

        prefs.edit()
            .putString("user_name_$cleanEmail", cleanName)
            .putString("user_pass_$cleanEmail", hashPassword(password, cleanEmail))
            .putStringSet("user_types_$cleanEmail", emptySet())
            .putString("current_email", cleanEmail)
            .apply()

        return Result.success(UserProfile(cleanEmail, cleanName, emptySet()))
    }

    fun login(email: String, password: String): Result<UserProfile> {
        val cleanEmail = email.trim().lowercase()
        val savedHash = prefs.getString("user_pass_$cleanEmail", null)
            ?: return Result.failure(IllegalArgumentException("Nie znaleziono konta o tym adresie."))

        if (savedHash != hashPassword(password, cleanEmail)) {
            return Result.failure(IllegalArgumentException("Nieprawidłowe hasło."))
        }

        prefs.edit().putString("current_email", cleanEmail).apply()
        val user = getCurrentUser()
            ?: return Result.failure(IllegalStateException("Błąd odczytu profilu."))
        return Result.success(user)
    }

    fun updatePreferredTypes(types: Set<String>): UserProfile? {
        val email = prefs.getString("current_email", null) ?: return null
        prefs.edit().putStringSet("user_types_$email", types).apply()
        return getCurrentUser()
    }

    fun logout() {
        prefs.edit().remove("current_email").apply()
    }

    private fun hashPassword(password: String, salt: String): String {
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest("$salt::$password".toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}