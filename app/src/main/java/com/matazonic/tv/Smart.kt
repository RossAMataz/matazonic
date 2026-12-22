package com.matazonic.tv

/** Auto-updating lists built from ratings, favourites and play counts. */
object SmartLists {
    data class Def(val name: String, val blurb: String, val load: suspend (Subsonic) -> List<Song>)

    val all = listOf(
        Def("Top rated", "Songs rated 4★ and up") { api ->
            api.songStats("rating", "DESC", 600).filter { it.song.rating >= 4 }.map { it.song }.shuffled()
        },
        Def("Five stars", "Only your 5★ songs") { api ->
            api.songStats("rating", "DESC", 400).filter { it.song.rating >= 5 }.map { it.song }.shuffled()
        },
        Def("Favourite songs", "Every song you've hearted") { api -> api.starredSongs().shuffled() },
        Def("Never played", "Songs you haven't heard yet") { api ->
            api.songStats("playCount", "ASC", 3000).filter { it.playCount == 0 }.shuffled().take(100).map { it.song }
        },
        Def("Recently added", "The newest 100 songs") { api -> api.songStats("createdAt", "DESC", 100).map { it.song } },
        Def("Most played", "Your 100 most played songs") { api ->
            api.songStats("playCount", "DESC", 100).filter { it.playCount > 0 }.map { it.song }
        },
        Def("Forgotten favourites", "Loved, but not played in 6 months") { api ->
            val cutoff = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                .format(java.util.Date(System.currentTimeMillis() - 182L * 24 * 3600 * 1000))
            api.songStats("playCount", "DESC", 1500)
                .filter { (it.song.starred || it.song.rating >= 4) && it.playDate.isNotBlank() && it.playDate < cutoff }
                .shuffled().take(100).map { it.song }
        },
    )
}
