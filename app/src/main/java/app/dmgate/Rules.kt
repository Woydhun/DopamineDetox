package app.dmgate

import org.json.JSONArray
import org.json.JSONObject

enum class Decision { ALLOW, ONE_REEL, REFRESH, BLOCK }

/**
 * One Instagram screen. It matches when every [requiredIds] is on screen, at least one of [anyOfIds]
 * is (if any are listed), and none of [forbiddenIds] is. IDs are short view IDs without the
 * "com.instagram.android:id/" part; a trailing `*` matches by prefix.
 */
data class ScreenRule(
    val name: String,
    val decision: Decision,
    val requiredIds: List<String> = emptyList(),
    val anyOfIds: List<String> = emptyList(),
    val forbiddenIds: List<String> = emptyList(),
    /** ONE_REEL: the texts of these views identify the reel, so a swipe to another one is caught. */
    val identityIds: List<String> = emptyList(),
    /** REFRESH: act only when this view (the playing video) covers enough of the screen. */
    val measureId: String? = null,
)

data class Rules(
    val packageName: String,
    val inboxUrl: String,
    val screens: List<ScreenRule>,
    /** On a blocked screen with this view (the Home tab in the bottom bar), tap it instead of Back. */
    val escapeTabId: String? = null,
    /** What a screen that matches no rule gets. */
    val defaultDecision: Decision = Decision.BLOCK,
) {
    companion object {
        fun parse(json: String): Rules {
            val root = JSONObject(json)
            val screens = root.getJSONArray("screens").let { arr ->
                (0 until arr.length()).map { parseScreen(arr.getJSONObject(it)) }
            }
            val default = Decision.valueOf(root.optString("defaultDecision", "BLOCK"))
            require(default == Decision.ALLOW || default == Decision.BLOCK) { "defaultDecision must be ALLOW or BLOCK" }
            return Rules(
                root.getString("package"),
                root.getString("inboxUrl"),
                screens,
                root.optString("escapeTabId").ifEmpty { null },
                default,
            )
        }

        private fun parseScreen(o: JSONObject): ScreenRule {
            val rule = ScreenRule(
                name = o.getString("name"),
                decision = Decision.valueOf(o.getString("decision")),
                requiredIds = o.strings("requiredIds"),
                anyOfIds = o.strings("anyOfIds"),
                forbiddenIds = o.strings("forbiddenIds"),
                identityIds = o.strings("identityIds"),
                measureId = o.optString("measureId").ifEmpty { null },
            )
            // A rule with no positive condition would match every screen.
            require(rule.requiredIds.isNotEmpty() || rule.anyOfIds.isNotEmpty()) {
                "screen '${rule.name}' needs requiredIds or anyOfIds"
            }
            if (rule.decision == Decision.ONE_REEL) {
                require(rule.identityIds.isNotEmpty()) { "screen '${rule.name}' needs identityIds" }
            }
            if (rule.decision == Decision.REFRESH) {
                require(rule.measureId != null) { "screen '${rule.name}' needs measureId" }
            }
            return rule
        }

        private fun JSONObject.strings(key: String): List<String> {
            val arr: JSONArray = optJSONArray(key) ?: return emptyList()
            return (0 until arr.length()).map { arr.getString(it) }
        }
    }
}
