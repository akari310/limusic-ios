package com.simohypers.limusic.domain.extension

import kotlin.test.Test
import kotlin.test.assertEquals

class DecodeHtmlEntitiesTest {
    @Test
    fun basicEntitiesDecode() {
        assertEquals("I'm R&B ’’", decodeHtmlEntities("I&apos;m R&amp;B &#8217;&#x2019;"))
    }

    // #71: U+25683 (CJK Extension B) is above U+FFFF and crashed the app on launch.
    @Test
    fun codePointsAboveBmpBecomeSurrogatePairs() {
        assertEquals("a𥚃b", decodeHtmlEntities("a&#153219;b"))
        assertEquals("𥚃", decodeHtmlEntities("&#x25683;"))
        assertEquals("😀", decodeHtmlEntities("&#128512;"))
    }

    @Test
    fun invalidCodePointsStayAsText() {
        assertEquals("&#1114112;", decodeHtmlEntities("&#1114112;"))
        assertEquals("&#xD800;", decodeHtmlEntities("&#xD800;"))
        assertEquals("&#99999999999;", decodeHtmlEntities("&#99999999999;"))
    }
}
