package app.dmgate

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/** ID sets below are trimmed from real TikTok 48.1.4 screens recorded with the learn build. */
class TikTokRulesTest {

    private val rules = Rules.parse(File("src/main/assets/rules/tiktok.json").readText())

    private fun seen(vararg ids: String, text: String? = null) = ids.map { Seen(it, text) }

    private fun decide(vararg s: List<Seen>) = ScreenClassifier.classify(s.flatMap { it }, rules)

    private val player = seen("player_view", "viewpager", "viewpager_container", "video_container_area") +
        seen("title", text = "friend") + seen("tv_post_time", text = "2d")

    @Test fun everyRulesFileParses() {
        val files = File("src/main/assets/rules").listFiles()!!.filter { it.extension == "json" }
        assertEquals(true, files.size >= 2)
        files.forEach { Rules.parse(it.readText()) }
    }

    @Test fun inboxAndChatAreAllowed() {
        assertEquals(Decision.ALLOW, decide(seen("content", "title", "user_name", "v_status_bar", "viewpager")).decision)
        assertEquals(Decision.ALLOW, decide(seen("ui_slot_input_layout_redesign", "tux_icon_view", "im_video_stack_df_root")).decision)
    }

    @Test fun videoOpenedFromChatIsAllowedOnce() {
        val v = ScreenClassifier.applyOnlyAfter(decide(player), reelKey = null, lastScreenRule = "chat")
        assertEquals(Decision.ONE_REEL, v.decision)
        assertEquals("friend|2d|", v.reelKey)
    }

    @Test fun forYouFeedIsBlocked() {
        // Opened from anywhere but a chat: For You, Following, search results, profile grids.
        assertEquals(Decision.BLOCK, ScreenClassifier.applyOnlyAfter(decide(player), null, lastScreenRule = null).decision)
        assertEquals(Decision.BLOCK, ScreenClassifier.applyOnlyAfter(decide(player), null, lastScreenRule = "inbox").decision)
    }

    @Test fun swipingInChatVideosIsAllowed() {
        // reelKey set: the onlyAfter check no longer applies, and the rule allows a different video.
        val next = ScreenClassifier.applyOnlyAfter(decide(player), "friend|5d|", lastScreenRule = null)
        assertEquals(Decision.ONE_REEL, next.decision)
        assertEquals(true, next.rule?.allowSwipe)
    }

    @Test fun chatVideoWithoutTextIsStillAllowed() =
        assertEquals(Decision.ONE_REEL, decide(seen("player_view", "viewpager_container")).decision)

    @Test fun profilesSavedDraftsSearchCameraAreBlocked() {
        assertEquals(Decision.BLOCK, decide(seen("content", "upload_work", "viewpager")).decision) // own profile, drafts
        assertEquals(Decision.BLOCK, decide(seen("cover", "title", "tv_play_count", "video_locked", "viewpager")).decision) // private/saved grid
        assertEquals(Decision.BLOCK, decide(seen("tt_profile_full_screen", "view_profile")).decision) // friend's profile
        assertEquals(Decision.BLOCK, decide(seen("video_record_new_scene_root")).decision) // camera
        assertEquals(Decision.BLOCK, decide(seen("user_name", "v_status_bar", "tv_bar_search")).decision) // search
    }

    @Test fun playerLoadingWaitsLongerBeforeBlocking() {
        val v = decide(seen("content", "tux_status_view", "viewpager", "viewpager_container"))
        assertEquals(Decision.BLOCK, v.decision)
        assertEquals(25, v.rule?.confirmChecks)
    }

    @Test fun inboxTabFoundByLabel() = assertEquals(true, "Inbox" in rules.escapeTabTexts)
}
