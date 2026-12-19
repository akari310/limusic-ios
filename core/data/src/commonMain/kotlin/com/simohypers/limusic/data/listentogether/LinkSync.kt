package com.simohypers.limusic.data.listentogether

import com.simohypers.limusic.data.db.datasource.LocalDataSource
import com.simohypers.limusic.domain.data.entities.SearchHistory
import com.simohypers.limusic.domain.manager.DataStoreManager
import com.simohypers.limusic.listentogether.DeviceLinkSession
import com.simohypers.limusic.listentogether.LinkConnection
import com.simohypers.limusic.listentogether.LinkEvent
import com.simohypers.limusic.logger.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * What linked devices share besides playback: listening history both ways, recent searches, and the
 * look for devices that match it. It rides the link's `remote` messages addressed to one device
 * (`sync_*` actions); the server passes them on unread and keeps nothing, so two devices share while
 * both are connected.
 *
 * A device that sees another come online sends it `sync_hello` (with `reply`), and the other answers
 * with its own; each hello says what its sender shares with the recipient and the newest play it
 * already has from it. History and searches move only when both devices said yes to each other,
 * the look only when both have Match switched on. Each device sends only its own plays.
 */
@OptIn(ExperimentalTime::class, FlowPreview::class)
internal class LinkSync(
    private val session: DeviceLinkSession,
    private val dataStore: DataStoreManager,
    private val local: LocalDataSource,
    private val scope: CoroutineScope,
) {
    @Serializable
    private data class Peer(
        /** Null until the user answered "share with this device?". */
        val share: Boolean? = null,
        /** The newest play (unix secs) received from this device. */
        @SerialName("plays_since") val playsSince: Long = 0,
    )

    /** What an online device said in its last hello. */
    private data class Heard(
        val history: Boolean,
        val searches: Boolean,
        val theme: Boolean,
    )

    private val peers: StateFlow<Map<String, Peer>> =
        dataStore
            .getString(KEY_PEERS)
            .map(::parsePeers)
            .stateIn(scope, SharingStarted.Eagerly, emptyMap())
    private val peersLock = Mutex()

    /** Answered devices: true shares history and searches with them. */
    val shares: StateFlow<Map<String, Boolean>> =
        peers
            .map { all -> all.mapNotNull { (id, p) -> p.share?.let { id to it } }.toMap() }
            .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    private val _prompt = MutableStateFlow<String?>(null)

    /** A device that speaks sync and hasn't been answered yet, by id. */
    val prompt: StateFlow<String?> = _prompt.asStateFlow()

    val matchTheme: StateFlow<Boolean> =
        dataStore.getString(KEY_MATCH_THEME).map { it == TRUE }.stateIn(scope, SharingStarted.Eagerly, false)

    private val heard = MutableStateFlow<Map<String, Heard>>(emptyMap())

    /** Each device's own answer, from its last hello: true when it shares with this phone. */
    val theirShares: StateFlow<Map<String, Boolean>> =
        heard.map { all -> all.mapValues { it.value.history } }.stateIn(scope, SharingStarted.Eagerly, emptyMap())

    /** Per device, the newest own play sent to it; the next push starts there. */
    private val sentUpTo = mutableMapOf<String, Long>()

    /** The look this class wrote last, so its own write isn't taken for a change by the user. */
    private var appliedTheme: String? = null

    fun start() {
        scope.launch {
            session.events.collect { e ->
                when (e) {
                    is LinkEvent.PeerOnline -> hello(e.id, reply = true)
                    is LinkEvent.Sync -> runCatching { onSync(e.from, e.action) }.onFailure { Logger.e(TAG, "sync from ${e.from}: ${it.message}") }
                    // Back in the room: the others say hello again and say what they share.
                    LinkEvent.Joined, LinkEvent.Kicked -> {
                        heard.value = emptyMap()
                        sentUpTo.clear()
                    }
                    else -> Unit
                }
            }
        }
        // A new play of ours was counted: the one before it is final now, so both go out.
        scope.launch { local.ownListenCount().distinctUntilChanged().drop(1).collect { pushPlays() } }
        scope.launch {
            combine(local.searchHistoryFlow(), dataStore.getString(KEY_SEARCHES)) { rows, tombs -> rows to tombs }
                .distinctUntilChanged()
                .drop(1)
                .debounce(500)
                .collect { forEachSharing({ it.searches }) { sendSearches(it) } }
        }
        scope.launch {
            dataStore.getString(KEY_APPEARANCE).distinctUntilChanged().drop(1).collect { raw ->
                if (raw == appliedTheme) {
                    // Only that one write: the user picking the same look again later is a change.
                    appliedTheme = null
                    return@collect
                }
                dataStore.putString(KEY_THEME_AT, nowMs().toString())
                // To every device that follows this one's look, whatever this one's own switch says.
                forEachOnline({ it.theme }) { sendTheme(it) }
            }
        }
        scope.launch {
            // The stored value, not the StateFlow: its placeholder false would read as a switch.
            dataStore.getString(KEY_MATCH_THEME).map { it == TRUE }.distinctUntilChanged().drop(1).collect { on ->
                // Switched on: the other device's look wins, even one never changed there (stamp 0).
                if (on) dataStore.putString(KEY_THEME_AT, "-1")
                online().forEach { hello(it, reply = on) }
            }
        }
    }

    /** The answer to "share with this device?", from the prompt or its switch on Devices. */
    fun setSharing(
        deviceId: String,
        on: Boolean,
    ) {
        if (_prompt.value == deviceId) _prompt.value = null
        scope.launch {
            update(deviceId) { it.copy(share = on) }
            // Another device may have said hello while this one was being asked about.
            if (_prompt.value == null) {
                val all = peersNow()
                _prompt.value = heard.value.keys.firstOrNull { it in online() && all[it]?.share == null }
            }
            if (deviceId in online()) hello(deviceId, reply = on)
        }
    }

    fun setMatchTheme(on: Boolean) {
        scope.launch { dataStore.putString(KEY_MATCH_THEME, if (on) TRUE else FALSE) }
    }

    private suspend fun hello(
        to: String,
        reply: Boolean,
    ) {
        val p = peersNow()[to]
        session.sync(
            to,
            buildJsonObject {
                put("kind", "sync_hello")
                put("v", 1)
                put("reply", reply)
                put("history", p?.share == true)
                put("searches", p?.share == true)
                put("theme", matchNow())
                put("plays_since", p?.playsSince ?: 0L)
            },
        )
    }

    private suspend fun onSync(
        from: String,
        a: JsonObject,
    ) {
        val known = peersNow()[from]
        val sharing = known?.share == true
        when (a.str("kind")) {
            "sync_hello" -> {
                val h = Heard(a.bool("history"), a.bool("searches"), a.bool("theme"))
                heard.value += from to h
                if (known?.share == null && _prompt.value == null) _prompt.value = from
                if (a.bool("reply")) hello(from, reply = false)
                if (sharing && h.history) sendPlays(from, a.long("plays_since"))
                if (sharing && h.searches) sendSearches(from)
                if (h.theme) sendTheme(from)
            }
            "sync_pull" -> if (sharing && heard.value[from]?.history == true) sendPlays(from, a.long("plays_since"))
            "sync_plays" -> if (sharing) receivePlays(from, a)
            "sync_searches" -> if (sharing) receiveSearches(a)
            "sync_theme" -> if (matchNow()) receiveTheme(a)
        }
    }

    // ---- Plays ----

    private suspend fun sendPlays(
        to: String,
        since: Long,
    ) {
        val rows = local.getOwnListensSince(since, PAGE)
        sentUpTo[to] = rows.lastOrNull()?.playedAt ?: since
        if (rows.isEmpty()) return
        session.sync(
            to,
            buildJsonObject {
                put("kind", "sync_plays")
                put("more", rows.size == PAGE)
                put("plays", JsonArray(rows.map { it.toWire() }))
            },
        )
    }

    private suspend fun pushPlays() {
        forEachSharing({ it.history }) { id -> sentUpTo[id]?.let { sendPlays(id, it) } }
    }

    private suspend fun receivePlays(
        from: String,
        a: JsonObject,
    ) {
        val plays = (a["plays"] as? JsonArray).orEmpty().mapNotNull { it.toPlay() }
        if (plays.isEmpty()) return
        // IGNORE plus the usual repair: a song this phone knows keeps its row.
        local.insertSongs(plays.map { it.second })
        local.saveListens(from, plays.map { it.first })
        val newest = plays.maxOf { it.first.playedAt }
        val before = update(from) { it.copy(playsSince = maxOf(it.playsSince, newest)) }
        // Only a page that moved the cursor asks for the next, so a repeat page (two hellos
        // crossing, a switch flipped twice) ends its chain instead of paging the history again.
        if (a.bool("more") && newest > before.playsSince) {
            session.sync(
                from,
                buildJsonObject {
                    put("kind", "sync_pull")
                    put("plays_since", newest)
                },
            )
        }
    }

    // ---- Searches ----

    private suspend fun searchState(): SearchState {
        val tombs = dataStore.getString(KEY_SEARCHES).first().let(::parseTombs)
        val items = local.getSearchHistory().map { SearchMark(it.query, it.at) }.sortedByDescending { it.at }.take(MAX_SEARCHES)
        return tombs.copy(items = items)
    }

    private suspend fun sendSearches(to: String) {
        val s = searchState()
        val body = json.encodeToJsonElement(SearchState.serializer(), s) as JsonObject
        session.sync(to, JsonObject(mapOf("kind" to JsonPrimitive("sync_searches")) + body))
    }

    private suspend fun receiveSearches(a: JsonObject) {
        val theirs = runCatching { json.decodeFromJsonElement(SearchState.serializer(), a) }.getOrNull() ?: return
        val mine = searchState()
        val merged = mine.merge(theirs)
        // Written only where something changed, so the echo back to the sender stops there.
        val keep = merged.items.toSet()
        mine.items.filter { it !in keep }.forEach { local.deleteSearchQuery(it.q) }
        (merged.items - mine.items.toSet()).forEach { local.insertSearchHistory(SearchHistory(query = it.q, at = it.at)) }
        val tombs = merged.copy(items = emptyList())
        if (tombs != mine.copy(items = emptyList())) {
            // Merged into what is stored now, not the snapshot above: a removal made meanwhile stays.
            val now = parseTombs(dataStore.getString(KEY_SEARCHES).first()).merge(tombs)
            dataStore.putString(KEY_SEARCHES, json.encodeToString(SearchState.serializer(), now))
        }
    }

    // ---- Theme ----

    private suspend fun sendTheme(to: String) {
        val at = dataStore.getString(KEY_THEME_AT).first()?.toLongOrNull() ?: 0L
        session.sync(to, parseObject(dataStore.getString(KEY_APPEARANCE).first()).toThemeWire(at))
    }

    private suspend fun receiveTheme(a: JsonObject) {
        val at = a.long("at_ms")
        val mine = dataStore.getString(KEY_THEME_AT).first()?.toLongOrNull() ?: 0L
        if (at <= mine) return
        val raw = a.withTheme(parseObject(dataStore.getString(KEY_APPEARANCE).first())).toString()
        appliedTheme = raw
        dataStore.putString(KEY_APPEARANCE, raw)
        dataStore.putString(KEY_THEME_AT, at.toString())
    }

    // ---- Helpers ----

    private fun online(): List<String> {
        val s = session.state.value
        if (s.connection != LinkConnection.CONNECTED) return emptyList()
        return s.users.filter { it.isConnected && it.userId != s.selfId }.map { it.userId }
    }

    /** Online devices that said hello with [wants], and that this phone shares with. */
    private suspend fun forEachSharing(
        wants: (Heard) -> Boolean,
        send: suspend (String) -> Unit,
    ) {
        val all = peersNow()
        forEachOnline({ h -> wants(h) }) { id -> if (all[id]?.share == true) send(id) }
    }

    private suspend fun forEachOnline(
        wants: (Heard) -> Boolean,
        send: suspend (String) -> Unit,
    ) {
        online().forEach { id -> if (heard.value[id]?.let(wants) == true) send(id) }
    }

    /** Changes one device's entry and returns it as it was. */
    private suspend fun update(
        id: String,
        change: (Peer) -> Peer,
    ): Peer =
        peersLock.withLock {
            val all = peersNow().toMutableMap()
            val before = all[id] ?: Peer()
            all[id] = change(before)
            dataStore.putString(KEY_PEERS, json.encodeToString(all))
            before
        }

    // Read from the store each time, never from [peers] or [matchTheme]: those follow it a moment
    // late, and a write built on them could undo the one just before it.
    private suspend fun peersNow(): Map<String, Peer> = parsePeers(dataStore.getString(KEY_PEERS).first())

    private suspend fun matchNow(): Boolean = dataStore.getString(KEY_MATCH_THEME).first() == TRUE

    private fun parsePeers(raw: String?): Map<String, Peer> =
        raw?.let { runCatching { json.decodeFromString<Map<String, Peer>>(it) }.getOrNull() }.orEmpty()

    private fun nowMs() = Clock.System.now().toEpochMilliseconds()

    companion object {
        private const val TAG = "LinkSync"
        private const val PAGE = 200
        private const val TRUE = "TRUE"
        private const val FALSE = "FALSE"
        private const val KEY_PEERS = "link_sync_peers"
        const val KEY_MATCH_THEME = "link_match_theme"
        private const val KEY_THEME_AT = "appearance_at"

        /** Appearance.KEY in the app module. */
        private const val KEY_APPEARANCE = "appearance"

        /** Search removals and the last clear, written by the search repository. */
        internal const val KEY_SEARCHES = "search_sync"

        private val json =
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = true
            }

        internal fun parseTombs(raw: String?): SearchState =
            raw?.let { runCatching { json.decodeFromString(SearchState.serializer(), it) }.getOrNull() } ?: SearchState()

        internal fun encodeTombs(s: SearchState): String = json.encodeToString(SearchState.serializer(), s.copy(items = emptyList()))
    }
}
