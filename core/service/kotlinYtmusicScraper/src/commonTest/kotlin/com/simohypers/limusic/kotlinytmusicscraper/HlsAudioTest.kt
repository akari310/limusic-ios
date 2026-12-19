package com.simohypers.limusic.kotlinytmusicscraper

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Fixtures copied from desktop Limusic's crates/innertube/tests/fixtures. */
class HlsAudioTest {
    private val vod =
        """
#EXTM3U
#EXT-X-INDEPENDENT-SEGMENTS
#EXT-X-MEDIA:URI="https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/SCRUBBED/id/SCRUBBED/itag/233/source/youtube/sig/SCRUBBED/playlist/index.m3u8",TYPE=AUDIO,GROUP-ID="233",NAME="Default",YT-EXT-ABSOLUTE-LOUDNESS=-7.170,DEFAULT=YES,AUTOSELECT=YES
#EXT-X-MEDIA:URI="https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/SCRUBBED/id/SCRUBBED/itag/234/source/youtube/sig/SCRUBBED/playlist/index.m3u8",TYPE=AUDIO,GROUP-ID="234",NAME="Default",YT-EXT-ABSOLUTE-LOUDNESS=-7.170,DEFAULT=YES,AUTOSELECT=YES
#EXT-X-STREAM-INF:BANDWIDTH=72380,CODECS="avc1.4D400C,mp4a.40.5",RESOLUTION=240x240,FRAME-RATE=25,VIDEO-RANGE=SDR,YT-EXT-ABSOLUTE-LOUDNESS=-7.170,AUDIO="233",CLOSED-CAPTIONS=NONE
https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/SCRUBBED/id/SCRUBBED/itag/229/source/youtube/sig/SCRUBBED/playlist/index.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=157010,CODECS="avc1.4D400C,mp4a.40.2",RESOLUTION=240x240,FRAME-RATE=25,VIDEO-RANGE=SDR,YT-EXT-ABSOLUTE-LOUDNESS=-7.170,AUDIO="234",CLOSED-CAPTIONS=NONE
https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/SCRUBBED/id/SCRUBBED/itag/229/source/youtube/sig/SCRUBBED/playlist/index.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=171363,CODECS="avc1.4D4015,mp4a.40.2",RESOLUTION=360x360,FRAME-RATE=25,VIDEO-RANGE=SDR,YT-EXT-ABSOLUTE-LOUDNESS=-7.170,AUDIO="234",CLOSED-CAPTIONS=NONE
https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/SCRUBBED/id/SCRUBBED/itag/230/source/youtube/sig/SCRUBBED/playlist/index.m3u8
""".trimIndent()

    private val live =
        """
#EXTM3U
#EXT-X-INDEPENDENT-SEGMENTS
#EXT-X-STREAM-INF:BANDWIDTH=269034,CODECS="mp4a.40.5,avc1.42C00B",RESOLUTION=256x144,FRAME-RATE=15,VIDEO-RANGE=SDR,CLOSED-CAPTIONS=NONE
https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/SCRUBBED/id/SCRUBBED/itag/91/source/yt_live_broadcast/playlist_type/DVR/sig/SCRUBBED/playlist/index.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=507418,CODECS="mp4a.40.5,avc1.4D4015",RESOLUTION=426x240,FRAME-RATE=30,VIDEO-RANGE=SDR,CLOSED-CAPTIONS=NONE
https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/SCRUBBED/id/SCRUBBED/itag/92/source/yt_live_broadcast/playlist_type/DVR/sig/SCRUBBED/playlist/index.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=962461,CODECS="mp4a.40.2,avc1.4D401E",RESOLUTION=640x360,FRAME-RATE=30,VIDEO-RANGE=SDR,CLOSED-CAPTIONS=NONE
https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/SCRUBBED/id/SCRUBBED/itag/93/source/yt_live_broadcast/playlist_type/DVR/sig/SCRUBBED/playlist/index.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=1282517,CODECS="mp4a.40.2,avc1.4D401F",RESOLUTION=854x480,FRAME-RATE=30,VIDEO-RANGE=SDR,CLOSED-CAPTIONS=NONE
https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/SCRUBBED/id/SCRUBBED/itag/94/source/yt_live_broadcast/playlist_type/DVR/sig/SCRUBBED/playlist/index.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=2447970,CODECS="mp4a.40.2,avc1.4D401F",RESOLUTION=1280x720,FRAME-RATE=30,VIDEO-RANGE=SDR,CLOSED-CAPTIONS=NONE
https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/SCRUBBED/id/SCRUBBED/itag/95/source/yt_live_broadcast/playlist_type/DVR/sig/SCRUBBED/playlist/index.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=4561186,CODECS="mp4a.40.2,avc1.640028",RESOLUTION=1920x1080,FRAME-RATE=30,VIDEO-RANGE=SDR,CLOSED-CAPTIONS=NONE
https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/SCRUBBED/id/SCRUBBED/itag/96/source/yt_live_broadcast/playlist_type/DVR/sig/SCRUBBED/playlist/index.m3u8
""".trimIndent()

    @Test
    fun normalQualityTakesItag234AndLowTakes233() {
        val normal = hlsAudioRendition(vod, low = false)
        assertEquals(234, normal?.first)
        assertTrue(normal!!.second.contains("/itag/234/") && normal.second.endsWith(".m3u8"), normal.second)
        val low = hlsAudioRendition(vod, low = true)
        assertEquals(233, low?.first)
        assertTrue(low!!.second.contains("/itag/233/"), low.second)
    }

    @Test
    fun defaultRenditionGoesFirstWithinAGroup() {
        val dub =
            "#EXT-X-MEDIA:URI=\"https://x/dub.m3u8\",TYPE=AUDIO,GROUP-ID=\"234\"\n" +
                "#EXT-X-MEDIA:URI=\"https://x/orig.m3u8\",TYPE=AUDIO,GROUP-ID=\"234\",DEFAULT=YES\n"
        assertEquals(234 to "https://x/orig.m3u8", hlsAudioRendition(dub, low = false))
    }

    @Test
    fun fallbackOrderIsWantedItagThenTheOtherThenAnyAudio() {
        val only234 = "#EXT-X-MEDIA:URI=\"https://x/234.m3u8\",TYPE=AUDIO,GROUP-ID=\"234\"\n"
        assertEquals(234 to "https://x/234.m3u8", hlsAudioRendition(only234, low = true))
        val odd = "#EXT-X-MEDIA:URI=\"https://x/a.m3u8\",TYPE=AUDIO,GROUP-ID=\"aac\"\n"
        assertEquals(0 to "https://x/a.m3u8", hlsAudioRendition(odd, low = false))
        val subs = "#EXT-X-MEDIA:URI=\"https://x/s.m3u8\",TYPE=SUBTITLES,GROUP-ID=\"234\"\n"
        assertNull(hlsAudioRendition(subs, low = false))
        assertNull(hlsAudioRendition(live, low = false))
    }

    @Test
    fun lastSegmentSkipsTagsAndBlankLines() {
        val media = "#EXTM3U\n#EXTINF:5.0,\nhttps://x/seg/1\n#EXTINF:5.0,\nhttps://x/seg/2\n#EXT-X-ENDLIST\n\n"
        assertEquals("https://x/seg/2", lastHlsSegment(media))
        assertNull(lastHlsSegment("#EXTM3U\n#EXT-X-ENDLIST\n"))
    }
}
