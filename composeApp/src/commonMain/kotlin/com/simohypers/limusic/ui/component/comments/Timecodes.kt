package com.simohypers.limusic.ui.component.comments

/** A piece of a comment: plain [text], or a timecode ([secs] set) that jumps the track there. */
data class TimeSpan(
    val text: String,
    val secs: Int? = null,
)

// `m:ss` or `h:mm:ss` standing alone: not glued to a word, a digit, a colon or a decimal point, so
// "12:30pm", "v1:23abc", "1.5:30" and "10:20:30:40" are not timecodes.
private val CLOCK = Regex("""(?<![\w:.])(?:(\d{1,2}):)?(\d{1,3}):(\d{2})(?![\w:])""")

/**
 * Desktop's splitTimecodes (ui/src/lib/timecode.ts): cut [text] into plain text and timecodes. A match
 * that can't be a time (`1:75`, `1:2:03`) stays text, and so does one past [maxSecs] when the length is
 * known (> 0), which keeps a "12:30" that means lunch from becoming a link on a three-minute song.
 * The spans join back to [text].
 */
fun splitTimecodes(
    text: String,
    maxSecs: Int = 0,
): List<TimeSpan> {
    if (':' !in text) return listOf(TimeSpan(text))
    val out = mutableListOf<TimeSpan>()
    fun push(
        s: String,
        secs: Int? = null,
    ) {
        if (s.isEmpty()) return
        val last = out.lastOrNull()
        if (secs == null && last != null && last.secs == null) out[out.lastIndex] = TimeSpan(last.text + s) else out += TimeSpan(s, secs)
    }
    var at = 0
    for (m in CLOCK.findAll(text)) {
        val (h, mm, ss) = m.destructured
        if (ss.toInt() >= 60) continue
        if (h.isNotEmpty() && (mm.length != 2 || mm.toInt() >= 60)) continue
        val secs = (h.toIntOrNull() ?: 0) * 3600 + mm.toInt() * 60 + ss.toInt()
        if (maxSecs > 0 && secs > maxSecs) continue
        push(text.substring(at, m.range.first))
        push(m.value, secs)
        at = m.range.last + 1
    }
    push(text.substring(at))
    return out
}
