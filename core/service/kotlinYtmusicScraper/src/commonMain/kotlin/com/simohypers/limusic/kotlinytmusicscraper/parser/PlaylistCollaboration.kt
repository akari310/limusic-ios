package com.simohypers.limusic.kotlinytmusicscraper.parser

import com.simohypers.limusic.kotlinytmusicscraper.models.body.EditPlaylistBody
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

internal const val ACTION_CREATE_COLLABORATION_INVITE_LINK = "ACTION_CREATE_COLLABORATION_INVITE_LINK"
internal const val ACTION_SET_CLOSED_TO_CONTRIBUTIONS = "ACTION_SET_CLOSED_TO_CONTRIBUTIONS"

internal fun createCollaborationInviteLinkAction(): EditPlaylistBody.Action =
    EditPlaylistBody.Action(action = ACTION_CREATE_COLLABORATION_INVITE_LINK)

internal fun closeToContributionsAction(): EditPlaylistBody.Action =
    EditPlaylistBody.Action(
        action = ACTION_SET_CLOSED_TO_CONTRIBUTIONS,
        closedToContributions = true,
    )

/**
 * Validates that [url] is an HTTPS YouTube link with no embedded credentials or control characters.
 */
internal fun isValidCollaborationInviteUrl(url: String): Boolean {
    if (url.isEmpty() || url.any { it.isWhitespace() || it.isISOControl() }) return false
    if (!url.startsWith("https://", ignoreCase = true)) return false
    val rest = url.substring("https://".length)
    val authorityEnd = rest.indexOfAny(charArrayOf('/', '?', '#', '\\')).let { if (it == -1) rest.length else it }
    val authority = rest.substring(0, authorityEnd)
    if (authority.isEmpty() || '@' in authority) return false
    val colonIndex = authority.indexOf(':')
    val host = (if (colonIndex == -1) authority else authority.substring(0, colonIndex)).lowercase()
    if (colonIndex != -1) {
        val port = authority.substring(colonIndex + 1)
        if (port.isEmpty() || !port.all { it in '0'..'9' }) return false
        val portNum = port.toIntOrNull() ?: return false
        if (portNum !in 1..65535) return false
    }
    return host == "youtube.com" ||
        host == "youtu.be" ||
        (host.endsWith(".youtube.com") && host.length > ".youtube.com".length)
}

/** YouTube said no to a collaboration request, or sent no usable invite link. */
class CollaborationRefusedException : IllegalStateException("YouTube refused the collaboration request")

internal sealed interface CollaborationInviteResult {
    data class Success(
        val url: String,
    ) : CollaborationInviteResult

    data class Failed(
        val message: String,
    ) : CollaborationInviteResult

    data object MissingOrInvalidLink : CollaborationInviteResult
}

private val collaborationJson = Json { ignoreUnknownKeys = true }

internal fun parseCollaborationInviteResponse(responseBody: String): CollaborationInviteResult {
    val root =
        runCatching { collaborationJson.parseToJsonElement(responseBody) }.getOrNull()
            ?: return CollaborationInviteResult.MissingOrInvalidLink
    val status = ((root as? JsonObject)?.get("status") as? JsonPrimitive)?.contentOrNull
    if (status == "STATUS_FAILED") {
        return CollaborationInviteResult.Failed("YouTube refused the collaboration request")
    }
    val link = findCollaborationInviteLink(root)
    return if (link != null && isValidCollaborationInviteUrl(link)) {
        CollaborationInviteResult.Success(link)
    } else {
        CollaborationInviteResult.MissingOrInvalidLink
    }
}

private fun findCollaborationInviteLink(element: JsonElement): String? =
    when (element) {
        is JsonObject -> {
            val direct = element["collaborationInviteLink"] as? JsonPrimitive
            if (direct != null && direct.isString && !direct.contentOrNull.isNullOrEmpty()) {
                direct.content
            } else {
                element.values.firstNotNullOfOrNull(::findCollaborationInviteLink)
            }
        }

        is JsonArray -> {
            element.firstNotNullOfOrNull(::findCollaborationInviteLink)
        }

        is JsonPrimitive -> null
    }

/**
 * Extracts collaborator attribution (`label to avatarUrls`) from a playlist track row's
 * `contributorsAvatars` JSON node.
 */
fun extractContributors(contributorsAvatars: JsonElement?): Pair<String?, List<String>> {
    if (contributorsAvatars == null) return null to emptyList()
    val avatars = findAllObjectsNamed(contributorsAvatars, "avatarViewModel")
    val urls =
        avatars.mapNotNull { avatar ->
            val image = avatar["image"] as? JsonObject ?: return@mapNotNull null
            val sources = image["sources"] as? JsonArray ?: return@mapNotNull null
            val first = sources.firstOrNull() as? JsonObject ?: return@mapNotNull null
            (first["url"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotEmpty() }
        }
    if (urls.isEmpty()) return null to emptyList()
    val names =
        avatars.mapNotNull { avatar ->
            (avatar["accessibilityText"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotEmpty() }
        }
    val label =
        if (names.isNotEmpty()) {
            names.joinToString(", ")
        } else {
            findFirstStringNamed(contributorsAvatars, "label")
                ?: findFirstStringNamed(contributorsAvatars, "content")
        }
    return label to urls
}

private fun findAllObjectsNamed(
    element: JsonElement,
    key: String,
    out: MutableList<JsonObject> = mutableListOf(),
): List<JsonObject> {
    when (element) {
        is JsonObject -> {
            for ((k, v) in element) {
                if (k == key && v is JsonObject) {
                    out.add(v)
                }
                findAllObjectsNamed(v, key, out)
            }
        }

        is JsonArray -> {
            for (item in element) {
                findAllObjectsNamed(item, key, out)
            }
        }

        is JsonPrimitive -> {}
    }
    return out
}

private fun findFirstStringNamed(
    element: JsonElement,
    key: String,
): String? =
    when (element) {
        is JsonObject -> {
            val direct = element[key] as? JsonPrimitive
            if (direct != null && direct.isString && !direct.contentOrNull.isNullOrEmpty()) {
                direct.content
            } else {
                element.values.firstNotNullOfOrNull { findFirstStringNamed(it, key) }
            }
        }

        is JsonArray -> {
            element.firstNotNullOfOrNull { findFirstStringNamed(it, key) }
        }

        is JsonPrimitive -> null
    }
