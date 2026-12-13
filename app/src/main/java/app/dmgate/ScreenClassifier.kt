package app.dmgate

/** One visible view on screen: short view ID and its text (or content description). */
data class Seen(val id: String, val text: String?)

/** Answers questions about the current screen. IDs are short; a trailing `*` matches by prefix. */
interface ScreenProbe {
    fun has(pattern: String): Boolean
    fun text(pattern: String): String?
}

/** A probe over an already collected list of views (used by tests and the learn build). */
class SeenProbe(private val seen: List<Seen>) : ScreenProbe {
    override fun has(pattern: String) = seen.any { ScreenClassifier.matches(pattern, it.id) }
    override fun text(pattern: String) = seen.firstOrNull { ScreenClassifier.matches(pattern, it.id) }?.text
}

data class Verdict(
    val decision: Decision,
    val rule: ScreenRule? = null,
    val reelKey: String? = null,
)

/** Pure screen matching, no Android APIs, so it runs in plain JVM unit tests. */
object ScreenClassifier {

    fun matches(pattern: String, id: String): Boolean =
        if (pattern.endsWith("*")) id.startsWith(pattern.dropLast(1)) else id == pattern

    /**
     * First matching rule wins. No match gets the rules' default decision.
     * Conditions are checked cheapest-first (required, then forbidden, then any-of) so a rule that
     * can't match stops after one lookup.
     */
    fun classify(probe: ScreenProbe, rules: Rules): Verdict {
        for (rule in rules.screens) {
            if (!rule.requiredIds.all(probe::has)) continue
            if (rule.forbiddenIds.any(probe::has)) continue
            if (rule.anyOfIds.isNotEmpty() && rule.anyOfIds.none(probe::has)) continue

            if (rule.decision != Decision.ONE_REEL) return Verdict(rule.decision, rule)
            val key = rule.identityIds.joinToString("|") { probe.text(it).orEmpty() }
            // Without identifying text the next-reel swipe can't be caught, so fail closed,
            // unless swiping is allowed anyway.
            return if (key.replace("|", "").isBlank() && !rule.allowSwipe) Verdict(Decision.BLOCK, rule)
            else Verdict(Decision.ONE_REEL, rule, reelKey = key)
        }
        return Verdict(rules.defaultDecision)
    }

    fun classify(seen: List<Seen>, rules: Rules): Verdict = classify(SeenProbe(seen), rules)

    /**
     * A video whose rule needs a certain screen right before it (TikTok: the chat) is blocked when
     * it wasn't opened from there. Once a video is being watched ([reelKey] set) this no longer applies.
     */
    fun applyOnlyAfter(verdict: Verdict, reelKey: String?, lastScreenRule: String?): Verdict {
        val after = verdict.rule?.onlyAfter ?: return verdict
        val opened = verdict.decision == Decision.ONE_REEL && reelKey == null
        return if (opened && lastScreenRule != after) verdict.copy(decision = Decision.BLOCK) else verdict
    }
}
