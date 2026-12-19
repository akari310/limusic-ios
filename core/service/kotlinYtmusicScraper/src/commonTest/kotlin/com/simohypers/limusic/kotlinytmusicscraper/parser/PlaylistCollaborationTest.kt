package com.simohypers.limusic.kotlinytmusicscraper.parser

import com.simohypers.limusic.kotlinytmusicscraper.models.MusicResponsiveListItemRenderer
import com.simohypers.limusic.kotlinytmusicscraper.models.SectionListRenderer
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaylistCollaborationTest {
    @OptIn(ExperimentalSerializationApi::class)
    private val wireJson =
        Json {
            ignoreUnknownKeys = true
            explicitNulls = false
            encodeDefaults = true
        }

    @Test
    fun collaborationUrlValidationAcceptsYoutubeHttpsAndRejectsUnsafeUrls() {
        assertTrue(isValidCollaborationInviteUrl("https://music.youtube.com/playlist?list=PL123&jct=abc"))
        assertTrue(isValidCollaborationInviteUrl("https://www.youtube.com/playlist?list=PL123&jct=abc"))
        assertTrue(isValidCollaborationInviteUrl("https://youtube.com/playlist?list=PL123"))
        assertTrue(isValidCollaborationInviteUrl("https://youtu.be/abc"))
        assertTrue(isValidCollaborationInviteUrl("https://music.youtube.com:443/playlist?list=PL123"))

        assertFalse(isValidCollaborationInviteUrl(""))
        assertFalse(isValidCollaborationInviteUrl("http://music.youtube.com/playlist?list=PL123"))
        assertFalse(isValidCollaborationInviteUrl("javascript:alert(1)"))
        assertFalse(isValidCollaborationInviteUrl("https://evil.com/youtube.com"))
        assertFalse(isValidCollaborationInviteUrl("https://notyoutube.com/playlist?list=PL123"))
        assertFalse(isValidCollaborationInviteUrl("https://evil.com@music.youtube.com/playlist?list=PL123"))
        assertFalse(isValidCollaborationInviteUrl("https://example.org\\.youtube.com/invite"))
        assertFalse(isValidCollaborationInviteUrl("https://music.youtube.com/playlist list=PL123"))
        assertFalse(isValidCollaborationInviteUrl("https://.youtube.com/playlist"))
        assertFalse(isValidCollaborationInviteUrl("https://music.youtube.com:65536/playlist?list=PL123"))
        assertFalse(isValidCollaborationInviteUrl("https://music.youtube.com:0/playlist?list=PL123"))
    }

    @Test
    fun parsesNestedCollaborationInviteLink() {
        val body =
            """
            {
              "status": "STATUS_SUCCEEDED",
              "actions": [
                {
                  "createCollaborationInviteLinkAction": {
                    "collaborationInviteLink": "https://music.youtube.com/playlist?list=PL123&jct=xyz"
                  }
                }
              ]
            }
            """.trimIndent()
        val result = parseCollaborationInviteResponse(body)
        val success = assertIs<CollaborationInviteResult.Success>(result)
        assertEquals("https://music.youtube.com/playlist?list=PL123&jct=xyz", success.url)
    }

    @Test
    fun rejectsFailedOrMissingOrUnsafeInviteResponses() {
        assertIs<CollaborationInviteResult.Failed>(
            parseCollaborationInviteResponse("""{"status":"STATUS_FAILED"}"""),
        )
        assertIs<CollaborationInviteResult.MissingOrInvalidLink>(
            parseCollaborationInviteResponse("""{"status":"STATUS_SUCCEEDED"}"""),
        )
        assertIs<CollaborationInviteResult.MissingOrInvalidLink>(
            parseCollaborationInviteResponse(
                """{"status":"STATUS_SUCCEEDED","collaborationInviteLink":"https://evil.example/steal"}""",
            ),
        )
    }

    @Test
    fun serializesCollaborationEditActions() {
        val enable = wireJson.encodeToString(createCollaborationInviteLinkAction())
        assertTrue(enable.contains("\"action\":\"$ACTION_CREATE_COLLABORATION_INVITE_LINK\""))

        val disable = wireJson.encodeToString(closeToContributionsAction())
        assertTrue(disable.contains("\"action\":\"$ACTION_SET_CLOSED_TO_CONTRIBUTIONS\""))
        assertTrue(disable.contains("\"closedToContributions\":true"))
    }

    @Test
    fun detectsCollaborativeHeaderFromFacepileTag() {
        val collabJson =
            """
            {
              "description": null,
              "straplineTextOne": null,
              "straplineThumbnail": null,
              "subtitle": null,
              "thumbnail": null,
              "title": null,
              "secondSubtitle": null,
              "buttons": null,
              "facepile": {
                "avatarStackViewModel": {
                  "avatars": null,
                  "text": null,
                  "rendererContext": {
                    "commandContext": {
                      "onTap": {
                        "innertubeCommand": {
                          "showEngagementPanelEndpoint": {
                            "identifier": {
                              "tag": "PAplaylist_collaborate"
                            }
                          }
                        }
                      }
                    }
                  }
                }
              }
            }
            """.trimIndent()
        val nonCollabJson =
            """
            {
              "description": null,
              "straplineTextOne": null,
              "straplineThumbnail": null,
              "subtitle": null,
              "thumbnail": null,
              "title": null,
              "secondSubtitle": null,
              "buttons": null,
              "facepile": {
                "avatarStackViewModel": {
                  "avatars": null,
                  "rendererContext": null,
                  "text": { "content": "Owner" }
                }
              }
            }
            """.trimIndent()

        val collabHeader = wireJson.decodeFromString<SectionListRenderer.Content.MusicResponsiveHeaderRenderer>(collabJson)
        val nonCollabHeader = wireJson.decodeFromString<SectionListRenderer.Content.MusicResponsiveHeaderRenderer>(nonCollabJson)

        assertTrue(collabHeader.isCollaborative)
        assertFalse(nonCollabHeader.isCollaborative)
    }

    @Test
    fun extractsContributorNamesAndAvatars() {
        val multiJson =
            wireJson.parseToJsonElement(
                """
                {
                  "avatarStackViewModel": {
                    "avatars": [
                      {
                        "avatarViewModel": {
                          "accessibilityText": "Alice",
                          "image": { "sources": [{ "url": "https://img/alice.jpg" }] }
                        }
                      },
                      {
                        "avatarViewModel": {
                          "accessibilityText": "Bob",
                          "image": { "sources": [{ "url": "https://img/bob.jpg" }] }
                        }
                      }
                    ]
                  }
                }
                """.trimIndent(),
            )
        val (label, urls) = extractContributors(multiJson)
        assertEquals("Alice, Bob", label)
        assertEquals(listOf("https://img/alice.jpg", "https://img/bob.jpg"), urls)

        val fallbackLabelJson =
            wireJson.parseToJsonElement(
                """
                {
                  "avatarStackViewModel": {
                    "avatars": [
                      { "avatarViewModel": { "image": { "sources": [{ "url": "https://img/u.jpg" }] } } }
                    ],
                    "text": { "content": "Carla" }
                  }
                }
                """.trimIndent(),
            )
        val (fallbackLabel, fallbackUrls) = extractContributors(fallbackLabelJson)
        assertEquals("Carla", fallbackLabel)
        assertEquals(listOf("https://img/u.jpg"), fallbackUrls)

        val (emptyLabel, emptyUrls) = extractContributors(null)
        assertNull(emptyLabel)
        assertTrue(emptyUrls.isEmpty())
    }

    @Test
    fun detectsPerRowRemovePermissionFromMenu() {
        val removableJson =
            """
            {
              "badges": null,
              "fixedColumns": null,
              "flexColumns": [],
              "thumbnail": null,
              "playlistItemData": null,
              "overlay": null,
              "navigationEndpoint": null,
              "menu": {
                "menuRenderer": {
                  "topLevelButtons": null,
                  "items": [
                    {
                      "menuNavigationItemRenderer": null,
                      "menuServiceItemRenderer": {
                        "text": { "runs": null },
                        "icon": { "iconType": "REMOVE_FROM_PLAYLIST" },
                        "serviceEndpoint": {
                          "clickTrackingParams": null,
                          "watchEndpoint": null,
                          "watchPlaylistEndpoint": null,
                          "browseEndpoint": null,
                          "searchEndpoint": null,
                          "queueAddEndpoint": null,
                          "shareEntityEndpoint": null,
                          "playlistEditEndpoint": null
                        }
                      }
                    }
                  ]
                }
              }
            }
            """.trimIndent()
        val nonRemovableJson =
            """
            {
              "badges": null,
              "fixedColumns": null,
              "flexColumns": [],
              "thumbnail": null,
              "playlistItemData": null,
              "overlay": null,
              "navigationEndpoint": null,
              "menu": null
            }
            """.trimIndent()

        assertTrue(wireJson.decodeFromString<MusicResponsiveListItemRenderer>(removableJson).hasRemoveFromPlaylistAction)
        assertFalse(wireJson.decodeFromString<MusicResponsiveListItemRenderer>(nonRemovableJson).hasRemoveFromPlaylistAction)
    }
}
