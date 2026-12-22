package com.matazonic.tv

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/** The rows on the home screen: their order and whether each is shown. Saved per profile. */
object HomeRows {
    /** Bumped on every save so the home screen redraws with the new layout. */
    var version by androidx.compose.runtime.mutableStateOf(0)
    data class Row(val id: String, val label: String, val shown: Boolean)

    /** Every row the home screen can show, in the default order. */
    val all = listOf(
        "top" to "Continue listening & shortcuts",
        "books" to "Audiobooks & podcasts",
        "mixes" to "Your mixes",
        "decades" to "Decades",
        "christmas" to "Christmas (December)",
        "because" to "Because you played…",
        "recent" to "Recently played",
        "newest" to "Recently added",
        "favourites" to "Favourite albums",
        "rediscover" to "Rediscover",
        "mostPlayed" to "Most played",
        "onThisDay" to "On this day",
        "radio" to "Radio",
        "discover" to "Discover",
        "tops" to "Top tracks & albums",
    )
    private val labels = all.toMap()
    /** Rows that start hidden on a new profile (they're also tiles under Continue listening). */
    private val hiddenByDefault = setOf("rediscover", "onThisDay")

    fun load(prefs: Prefs): List<Row> = parse(prefs.homeRows)

    fun parse(saved: String): List<Row> {
        val list = saved.split(",").mapNotNull { e ->
            val (id, on) = e.split(":").let { it.getOrNull(0) to it.getOrNull(1) }
            if (id == null || id !in labels) null else Row(id, labels.getValue(id), on != "0")
        }.distinctBy { it.id }.toMutableList()
        // Rows added in a newer version go in their default place, so older saved layouts keep working.
        all.forEachIndexed { i, (id, label) ->
            if (list.none { it.id == id }) list.add(i.coerceAtMost(list.size), Row(id, label, id !in hiddenByDefault))
        }
        return list
    }

    fun encode(rows: List<Row>) = rows.joinToString(",") { "${it.id}:${if (it.shown) 1 else 0}" }
    fun save(prefs: Prefs, rows: List<Row>) { prefs.homeRows = encode(rows); version++ }

    fun move(rows: List<Row>, index: Int, by: Int): List<Row> {
        val to = index + by
        if (index !in rows.indices || to !in rows.indices) return rows
        return rows.toMutableList().apply { add(to, removeAt(index)) }
    }

    fun toggle(rows: List<Row>, index: Int) = rows.mapIndexed { i, r -> if (i == index) r.copy(shown = !r.shown) else r }
}
