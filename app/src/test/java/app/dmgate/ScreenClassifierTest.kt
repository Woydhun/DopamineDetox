package app.dmgate

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** ID sets below are trimmed from real screens recorded with the learn build. */
class ScreenClassifierTest {

    // The real shipped rules, so a bad edit to the rules file fails here.
    private val rules = Rules.parse(File("src/main/assets/rules/instagram.json").readText())

    private val tabBar = listOf("tab_bar", "feed_tab", "clips_tab", "direct_tab", "search_tab", "profile_tab")

    private fun seen(vararg ids: String, text: String? = null) = ids.map { Seen(it, text) }

    private fun decide(vararg s: List<Seen>) = ScreenClassifier.classify(s.flatMap { it }, rules).decision

    // Allowed: everything that isn't a reel.

    @Test fun homeFeedPhotosAreAllowed() = assertEquals(
        Decision.ALLOW,
        decide(seen(*tabBar.toTypedArray()), seen("reels_tray_container", "row_feed_photo_profile_name", "row_feed_photo_imageview")),
    )

    @Test fun reelPlayingInFeedRefreshes() = assertEquals(
        Decision.REFRESH,
        decide(seen(*tabBar.toTypedArray()), seen("list", "media_group", "row_feed_photo_profile_name", "video_container")),
    )

    @Test fun refreshRuleNeedsMeasureId() {
        assertThrows(IllegalArgumentException::class.java) {
            Rules.parse("""{"package":"p","inboxUrl":"u","screens":[{"name":"r","decision":"REFRESH","anyOfIds":["v"]}]}""")
        }
    }

    @Test fun exploreGridIsAllowed() =
        assertEquals(Decision.ALLOW, decide(seen(*tabBar.toTypedArray()), seen("explore_action_bar", "grid_card_layout_container")))

    @Test fun searchAndProfilesAreAllowed() {
        assertEquals(Decision.ALLOW, decide(seen("action_bar_search_edit_text", "row_search_user_username")))
        assertEquals(Decision.ALLOW, decide(seen("profile_header_container", "profile_viewpager")))
    }

    @Test fun dmsStoriesViewOnceCameraAreAllowed() {
        assertEquals(Decision.ALLOW, decide(seen(*tabBar.toTypedArray()), seen("direct_inbox_action_bar")))
        assertEquals(Decision.ALLOW, decide(seen("thread_view_root", "direct_thread_header")))
        assertEquals(Decision.ALLOW, decide(seen("reel_viewer_root", "reel_viewer_media_container")))
        assertEquals(Decision.ALLOW, decide(seen("direct_visual_message_viewer_root_container")))
        assertEquals(Decision.ALLOW, decide(seen("quick_capture_root_container", "camera_shutter_button")))
    }

    @Test fun unknownScreenIsAllowed() =
        assertEquals(Decision.ALLOW, decide(seen("something_new")))

    // Blocked: every reel except one a friend sent.

    @Test fun reelsTabIsBlocked() = assertEquals(
        Decision.BLOCK,
        decide(seen(*tabBar.toTypedArray()), seen("clips_viewer_view_pager", "root_clips_layout", "clips_author_username")),
    )

    @Test fun reelFromPostProfileOrExploreIsBlocked() = assertEquals(
        Decision.BLOCK,
        decide(seen("clips_viewer_view_pager", "comment_composer_inner_layout"), seen("clips_author_username", text = "someone")),
    )

    @Test fun reelSentInDmIsAllowedOnce() {
        val v = ScreenClassifier.classify(
            seen("clips_viewer_view_pager", "emoji_reaction_container", "send_cta", "suggested_title") +
                seen("clips_author_username", text = "friend") +
                seen("clips_caption_component", text = "funny"),
            rules,
        )
        assertEquals(Decision.ONE_REEL, v.decision)
        assertEquals("friend|funny", v.reelKey)
    }

    @Test fun dmReelWithoutIdentityTextIsBlocked() =
        assertEquals(Decision.BLOCK, decide(seen("clips_viewer_view_pager", "emoji_reaction_container")))

    @Test fun escapeTabIsHome() = assertEquals("feed_tab", rules.escapeTabId)

    @Test fun ruleWithoutPositiveConditionIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            Rules.parse("""{"package":"p","inboxUrl":"u","screens":[{"name":"all","decision":"ALLOW","forbiddenIds":["x"]}]}""")
        }
    }

    @Test fun missingDefaultIsBlock() = assertEquals(
        Decision.BLOCK,
        ScreenClassifier.classify(seen("x"), Rules.parse("""{"package":"p","inboxUrl":"u","screens":[]}""")).decision,
    )

    @Test fun prefixWildcard() {
        assertEquals(true, ScreenClassifier.matches("row_feed_*", "row_feed_button_like"))
        assertEquals(false, ScreenClassifier.matches("row_feed_*", "row_thread_composer"))
        assertEquals(false, ScreenClassifier.matches("direct_tab", "direct_tab_2"))
    }
}
