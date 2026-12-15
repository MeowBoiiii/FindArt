package com.example.findart_mobile

import android.content.Context

class FavoritesManager(context: Context) {

    private val preferences = context.getSharedPreferences(
        "findart_favorites",
        Context.MODE_PRIVATE
    )

    private fun keyFor(userEmail: String?): String {
        return if (userEmail.isNullOrBlank()) "favorites" else "favorites_${userEmail.lowercase()}"
    }

    fun getFavorites(userEmail: String? = null): Set<Int> {
        return preferences.getStringSet(keyFor(userEmail), emptySet())
            ?.mapNotNull { it.toIntOrNull() }
            ?.toSet()
            ?: emptySet()
    }

    fun isFavorite(id: Int, userEmail: String? = null): Boolean {
        return id in getFavorites(userEmail)
    }

    fun toggleFavorite(id: Int, userEmail: String? = null): Set<Int> {
        val favorites = getFavorites(userEmail).toMutableSet()
        if (id in favorites) favorites.remove(id) else favorites.add(id)

        preferences.edit()
            .putStringSet(
                keyFor(userEmail),
                favorites.map { it.toString() }.toSet()
            )
            .apply()

        return favorites
    }
}