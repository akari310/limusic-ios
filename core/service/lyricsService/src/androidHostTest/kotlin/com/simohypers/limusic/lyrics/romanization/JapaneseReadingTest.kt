package com.simohypers.limusic.lyrics.romanization

import com.atilika.kuromoji.ipadic.Tokenizer
import kotlin.test.Test
import kotlin.test.assertEquals

// The host classpath keeps kuromoji's bundled dictionary (only the APK drops it), so this runs offline.
class JapaneseReadingTest {
    private val tokenizer = Tokenizer()

    private fun read(line: String) = PlatformRomanizer.japaneseReading(tokenizer.tokenize(line))

    @Test
    fun breaksWordsAndReadsParticles() {
        listOf(
            // Desktop's cases (romanize.rs japanese_reads_particles_and_breaks_words).
            "夢ならばどれほどよかったでしょう" to "yume nara ba dorehodo yokatta deshou",
            "君の名は" to "kimi no na wa",
            "未だにあなたのことを夢にみる" to "imadani anata no koto o yume ni miru",
            "一人で歩いた道" to "hitori de aruita michi",
            "言えずに隠してた" to "iezu ni kakushiteta",
            "明日へ" to "ashita e",
            // Discussion #125's song.
            "風が吹いてひらり" to "kaze ga fuite hirari",
            "汗ばんでキラリ" to "asebande kirari",
            "悪戯に朝を遠ざける" to "itazura ni asa o toozakeru",
            // IPADIC has 想い出す as two words; desktop reads it the same.
            "想い出す度に" to "omoi dasu tabi ni",
            "何してる?" to "nani shiteru?",
            "足りない、足りない" to "tarinai, tarinai",
        ).forEach { (ja, want) -> assertEquals(want, read(ja), ja) }
    }

    @Test
    fun latinAndPunctuationStayReadable() {
        assertEquals("Baby aishiteru", read("Baby愛してる"))
        assertEquals("boku wa, kimi o", read("僕は、君を"))
    }

    @Test
    fun aLineStartsWithACapital() {
        assertEquals("Kaze ga fuite hirari", LyricsRomanizer.capitalizeFirstLetter("kaze ga fuite hirari"))
        assertEquals("「Kimi", LyricsRomanizer.capitalizeFirstLetter("「kimi"))
        assertEquals("Nǐ hǎo", LyricsRomanizer.capitalizeFirstLetter("nǐ hǎo"))
        assertEquals("...", LyricsRomanizer.capitalizeFirstLetter("..."))
    }
}
