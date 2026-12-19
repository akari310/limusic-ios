package com.simohypers.limusic.viewModel

import androidx.lifecycle.viewModelScope
import com.eygraber.uri.Uri
import com.simohypers.limusic.data.spotify.ListPreview
import com.simohypers.limusic.data.spotify.Phase
import com.simohypers.limusic.data.spotify.Pick
import com.simohypers.limusic.data.spotify.ReviewRow
import com.simohypers.limusic.data.spotify.SpotifyError
import com.simohypers.limusic.data.spotify.SpotifyImport
import com.simohypers.limusic.data.spotify.Tier
import com.simohypers.limusic.viewModel.base.BaseViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The picked file's name ("Road Trip.csv"): a CSV is told apart by it and its playlist named after it. */
expect suspend fun pickedFileName(uri: Uri): String?

class SpotifyImportViewModel(
    private val import: SpotifyImport,
) : BaseViewModel() {
    val state = import.state

    private val _preview = MutableStateFlow<List<ListPreview>?>(null)

    /** The lists the last link or file held, before an import starts. */
    val preview: StateFlow<List<ListPreview>?> = _preview.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)

    /** A code the screen words (`private`, `cooldown:<until>`, ...) or a message as it came. */
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _rows = MutableStateFlow<Map<Tier, List<ReviewRow>>>(emptyMap())
    val rows: StateFlow<Map<Tier, List<ReviewRow>>> = _rows.asStateFlow()

    private var readLink: String? = null

    private fun codeOf(e: Throwable) = (e as? SpotifyError)?.code ?: e.message ?: e.toString()

    private fun run(block: suspend () -> Unit) {
        viewModelScope.launch {
            _busy.value = true
            _error.value = null
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = codeOf(e)
            } finally {
                _busy.value = false
            }
        }
    }

    fun clearError() {
        _error.value = null
    }

    fun readLink(link: String) =
        run {
            _preview.value = import.readLink(link)
            readLink = link
        }

    /**
     * A link shared to Limusic: read once, not again on every recomposition. It asks for a new
     * import, so a finished one is put away first; a review in progress is kept.
     */
    fun openLink(link: String) {
        if (link == readLink) return
        val s = state.value
        if (s?.running == true) return
        if (s != null && s.phase != Phase.REVIEW) import.cancel()
        readLink(link)
    }

    fun readFile(uri: String) =
        run {
            val u = Uri.parse(uri)
            val bytes = readPickedFile(u)
            _preview.value = import.readFile(bytes, pickedFileName(u) ?: "")
        }

    fun start(picked: List<Int>) =
        run {
            import.start(picked)
        }

    fun refreshRows() {
        _rows.value = Tier.entries.associateWith { import.rows(it) }
    }

    fun pick(
        key: String,
        song: Pick?,
    ) = run {
        import.pick(key, song)
        refreshRows()
    }

    /** The picker's search box: a YouTube link is that one song, anything else a song search. */
    suspend fun search(query: String): Result<List<Pick>> =
        runCatching {
            val id = YOUTUBE_ID.find(query)?.groupValues?.get(1)
            if (id != null) listOf(import.songById(id)) else import.searchSongs(query)
        }.onFailure { if (it is CancellationException) throw it }

    fun create(
        names: Map<Int, String>,
        local: Boolean,
        auto: Boolean,
    ) = run { import.create(names, local, auto) }

    fun stop() = import.cancel()

    /** Put a finished import away and go back to the start. */
    fun startOver() {
        if (state.value?.running != true) import.cancel()
        _preview.value = null
        _rows.value = emptyMap()
        _error.value = null
        readLink = null
    }

    fun tryAgain() = run { import.retry() }

    fun missingText(): Pair<Int, String> {
        val rows = import.rows(Tier.MISSING)
        return rows.size to rows.joinToString("\n") { "${it.artists} - ${it.title}" }
    }

    // Leaving the screen on a finished or stopped import puts it away, so the next visit starts
    // fresh instead of reopening "You're all set". A failed one stays for Try again.
    override fun onCleared() {
        val s = state.value
        if (s != null && s.update == null && (s.phase == Phase.DONE || s.phase == Phase.CANCELLED)) import.cancel()
        super.onCleared()
    }

    companion object {
        private val YOUTUBE_ID = Regex("""(?:[?&]v=|youtu\.be/|/shorts/)([A-Za-z0-9_-]{11})""")
    }
}
