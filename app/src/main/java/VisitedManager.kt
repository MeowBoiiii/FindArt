package com.example.findart_mobile

import android.content.Context

class VisitedManager(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("findart_visited", Context.MODE_PRIVATE)

    fun getVisited(): Set<Int> =
        prefs.getStringSet("ids", emptySet())
            ?.mapNotNull { it.toIntOrNull() }
            ?.toSet() ?: emptySet()

    fun toggle(id: Int): Set<Int> {
        val current = getVisited().toMutableSet()
        if (id in current) current.remove(id) else current.add(id)
        prefs.edit()
            .putStringSet("ids", current.map { it.toString() }.toSet())
            .apply()
        return current
    }
}