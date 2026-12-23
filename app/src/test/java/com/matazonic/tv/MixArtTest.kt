package com.matazonic.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class MixArtTest {
    @Test fun genresMatchTheirPictures() {
        assertEquals(R.drawable.mix_nownum, MixArt.forGenre("NowNum"))
        assertEquals(R.drawable.mix_rock, MixArt.forGenre("Classic Rock"))
        assertEquals(R.drawable.mix_metal, MixArt.forGenre("Heavy Metal"))
        assertEquals(R.drawable.mix_hiphop, MixArt.forGenre("Hip-Hop"))
        assertEquals(R.drawable.mix_electronic, MixArt.forGenre("Drum & Bass"))
        assertEquals(R.drawable.mix_soul, MixArt.forGenre("R&B"))
        assertEquals(R.drawable.mix_christmas, MixArt.forGenre("Xmas"))
        assertEquals(R.drawable.mix_soundtrack, MixArt.forGenre("Soundtrack"))
    }

    @Test fun unknownGenresGetTheRecordPicture() {
        assertEquals(R.drawable.mix_generic, MixArt.forGenre("Zydeco Polka"))
    }
}
