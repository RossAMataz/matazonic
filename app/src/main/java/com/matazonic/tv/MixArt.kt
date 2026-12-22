package com.matazonic.tv

/** Picks a picture for a genre mix from the genre's name (original artwork bundled with the app). */
object MixArt {
    private val rules: List<Pair<List<String>, Int>> = listOf(
        listOf("nownum", "now that", "now 1", "now 2", "now 3", "now 4", "now 5", "now 6", "now 7", "now 8", "now 9", "chart", "hits") to R.drawable.mix_nownum,
        listOf("christmas", "xmas", "holiday", "festive") to R.drawable.mix_christmas,
        listOf("kid", "children", "nursery", "disney") to R.drawable.mix_kids,
        listOf("soundtrack", "score", "film", "movie", " ost ", "musical", "stage", "tv theme", "game") to R.drawable.mix_soundtrack,
        listOf("metal", "hardcore", "grindcore", "thrash", "doom") to R.drawable.mix_metal,
        listOf("punk", " emo ", "grunge") to R.drawable.mix_punk,
        listOf("hip hop", "hip-hop", "hiphop", "rap", "grime", "trap", "drill") to R.drawable.mix_hiphop,
        listOf("disco", "funk", "boogie") to R.drawable.mix_disco,
        listOf("electro", "edm", "techno", "house", "trance", "dance", "drum", "dnb", "dubstep", "synth", "garage", "rave", "club") to R.drawable.mix_electronic,
        listOf("reggae", "ska", "dub", "dancehall", "calypso") to R.drawable.mix_reggae,
        listOf("soul", "r&b", "rnb", "r and b", "motown", "gospel") to R.drawable.mix_soul,
        listOf("jazz", "swing", "bossa", "big band", "bebop") to R.drawable.mix_jazz,
        listOf("blues") to R.drawable.mix_blues,
        listOf("classical", "orchestr", "opera", "baroque", "symphon", "piano", "choral", "chamber") to R.drawable.mix_classical,
        listOf("country", "americana", "bluegrass", "western") to R.drawable.mix_country,
        listOf("celtic", "scottish", "irish", "trad", "gaelic", "bagpipe") to R.drawable.mix_celtic,
        listOf("folk", "acoustic", "singer", "songwriter") to R.drawable.mix_folk,
        listOf("ambient", "chill", "lounge", "new age", "relax", "lofi", "lo-fi", "sleep", "easy") to R.drawable.mix_ambient,
        listOf("latin", "salsa", "reggaeton", "samba", "tango", "flamenco", "mariachi", "cumbia") to R.drawable.mix_latin,
        listOf("indie", "alternative", "alt ", "shoegaze", "britpop") to R.drawable.mix_indie,
        listOf("rock", "classic rock", "hard rock", "prog") to R.drawable.mix_rock,
        listOf("pop", "k-pop", "kpop", "teen", "boy band", "girl group") to R.drawable.mix_pop,
    )

    /** The picture for this genre; a record-style picture when nothing matches. */
    fun forGenre(name: String): Int {
        val n = " " + name.lowercase().replace('_', ' ') + " "
        return rules.firstOrNull { (keys, _) -> keys.any { n.contains(it) } }?.second ?: R.drawable.mix_generic
    }
}
