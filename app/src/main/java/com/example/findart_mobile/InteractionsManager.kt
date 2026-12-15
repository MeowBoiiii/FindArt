package com.example.findart_mobile

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class ExhibitionComment(
    val id: String,
    val exhibitionId: Int,
    val authorName: String,
    val authorEmail: String?,
    val rating: Int,
    val text: String,
    val createdAt: String
)

class InteractionsManager(context: Context) {

    private val prefs = context.getSharedPreferences("findart_interactions", Context.MODE_PRIVATE)

    private fun visitedKey(userEmail: String?): String {
        return if (userEmail.isNullOrBlank()) "visited_guest" else "visited_${userEmail.lowercase()}"
    }

    fun getVisited(userEmail: String? = null): Set<Int> {
        return prefs.getStringSet(visitedKey(userEmail), emptySet())
            ?.mapNotNull { it.toIntOrNull() }
            ?.toSet()
            ?: emptySet()
    }

    fun toggleVisited(exhibitionId: Int, userEmail: String? = null): Set<Int> {
        val current = getVisited(userEmail).toMutableSet()
        if (exhibitionId in current) current.remove(exhibitionId) else current.add(exhibitionId)

        prefs.edit()
            .putStringSet(visitedKey(userEmail), current.map { it.toString() }.toSet())
            .apply()
        return current
    }

    fun getComments(exhibitionId: Int): List<ExhibitionComment> {
        val raw = prefs.getString("comments_$exhibitionId", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        ExhibitionComment(
                            id = obj.getString("id"),
                            exhibitionId = exhibitionId,
                            authorName = obj.getString("authorName"),
                            authorEmail = obj.optString("authorEmail").takeIf { it.isNotBlank() },
                            rating = obj.optInt("rating", 5).coerceIn(1, 5),
                            text = obj.getString("text"),
                            createdAt = obj.getString("createdAt")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addComment(
        exhibitionId: Int,
        authorName: String,
        authorEmail: String?,
        rating: Int,
        text: String
    ): List<ExhibitionComment> {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return getComments(exhibitionId)

        val dateStr = SimpleDateFormat("dd.MM.yyyy, HH:mm", Locale("pl", "PL")).format(Date())
        val newComment = ExhibitionComment(
            id = UUID.randomUUID().toString(),
            exhibitionId = exhibitionId,
            authorName = authorName.ifBlank { "Gość" },
            authorEmail = authorEmail,
            rating = rating.coerceIn(1, 5),
            text = cleanText,
            createdAt = dateStr
        )

        val updated = listOf(newComment) + getComments(exhibitionId)
        saveComments(exhibitionId, updated)
        return updated
    }

    fun deleteComment(exhibitionId: Int, commentId: String): List<ExhibitionComment> {
        val updated = getComments(exhibitionId).filterNot { it.id == commentId }
        saveComments(exhibitionId, updated)
        return updated
    }

    fun getRatingSummary(exhibitionId: Int): Pair<Double, Int>? {
        val list = getComments(exhibitionId)
        if (list.isEmpty()) return null
        val avg = list.map { it.rating }.average()
        return avg to list.size
    }

    private fun saveComments(exhibitionId: Int, comments: List<ExhibitionComment>) {
        val arr = JSONArray()
        comments.forEach { c ->
            arr.put(
                JSONObject().apply {
                    put("id", c.id)
                    put("authorName", c.authorName)
                    put("authorEmail", c.authorEmail.orEmpty())
                    put("rating", c.rating)
                    put("text", c.text)
                    put("createdAt", c.createdAt)
                }
            )
        }
        prefs.edit().putString("comments_$exhibitionId", arr.toString()).apply()
    }
}