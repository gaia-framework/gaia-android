package com.gaiaframework.gaia.core.ui.companion

import com.gaiaframework.gaia.core.domain.companion.CompanionService
import com.gaiaframework.gaia.core.model.CompanionPreferences
import com.gaiaframework.gaia.core.model.VoiceCaption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Never forward arbitrary API data into the offline renderer. */
internal object CompanionMotion {
    private val gestures =
        setOf(
            "rest",
            "nod",
            "comfort",
            "consider",
            "wonder",
            "wave",
            "jump",
            "laugh",
            "shrug",
            "bow",
            "dance",
            "look",
            "shake",
            "stretch",
            "typing",
            "workflow",
            "reassure",
            "welcome",
            "listen",
            "present",
            "cheer",
            "breathe",
            "salute",
            "thanks",
            "offer",
            "point",
            "ponder",
            "shy",
            "chuckle",
            "flinch",
            "steady",
            "groove",
            "peek",
            "farewell",
            "count",
            "compare",
            "recall",
            "devices",
            "time",
            "tiny",
            "wide",
            "pause",
            "approve",
            "invite",
            "highFive",
            "trace",
            "leanIn",
            "acknowledge",
            "lookUp",
            "glance",
            "shift",
            "shoulderLift",
            "bounce",
            "gather",
            "straighten",
            "softShake",
            "release",
            "underline",
            "realization",
            "reconsider",
            "apologeticDip",
            "hesitantReach",
            "quietCelebration",
            "doubleTake",
            "listeningAdjustment",
            "thoughtfulPacing",
            "friendlyBob",
            "returnAttention",
            "suppressedLaugh",
            "encouragingPush",
        )

    private val faces =
        setOf(
            "Neutral",
            "Happy",
            "Curious",
            "Surprised",
            "Excited",
            "Thinking",
            "Focused",
            "Soft",
            "Grateful",
            "Pensive",
            "Skeptical",
            "Sleep",
            "Wink",
            "Concerned",
            "Sad",
            "Determined",
            "Amazed",
            "Adoring",
            "Puzzled",
            "Deadpan",
            "Delighted",
            "Bashful",
            "Relieved",
            "Playful",
            "Startled",
            "Scanning",
            "Attentive",
            "Hopeful",
            "Serious",
            "Assured",
            "Drowsy",
            "Spark",
            "Proud",
            "Fascinated",
            "Amused",
            "Sheepish",
            "Reassured",
            "Sympathetic",
            "PleasantSurprise",
            "Anticipating",
            "Engaged",
            "Uncertain",
            "Realization",
            "Apologetic",
            "SuppressedAmusement",
            "Disappointed",
            "Intrigued",
            "Hesitant",
            "KnowingSmile",
            "Admiration",
            "CompassionateConcern",
        )

    private val moods =
        setOf(
            "steady",
            "warm",
            "bright",
            "tender",
            "curious",
            "focused",
            "playful",
            "reflective",
            "serene",
            "proud",
            "earnest",
            "cautious",
            "patient",
            "inspired",
            "solemn",
            "confident",
            "relieved",
            "fascinated",
            "amused",
            "compassionate",
            "anticipatory",
            "engaged",
            "optimistic",
            "protective",
            "reassuring",
            "nostalgic",
            "motivated",
            "contemplative",
            "affectionate",
            "encouraging",
            "content",
        )

    private val deliveries =
        setOf(
            "still",
            "light",
            "natural",
            "emphatic",
        )

    private val styles =
        setOf(
            "calm",
            "balanced",
            "lively",
        )

    private val phases = listOf("lead", "bridge", "settle")
    private val allowed = mapOf("gesture" to gestures, "face" to faces, "mood" to moods, "style" to styles, "delivery" to deliveries)

    fun sanitize(raw: JsonObject): JsonObject? {
        val main = pose(raw) ?: return null
        val sequence = raw["sequence"] ?: return main
        if (sequence !is JsonArray || sequence.size > 3) return null
        val steps = sequence.mapNotNull { step(it as? JsonObject, main) }
        val order = steps.map { phases.indexOf((it["phase"] as JsonPrimitive).content) }
        val valid = steps.size == sequence.size && order.zipWithNext().all { (a, b) -> a < b }
        return JsonObject(main + ("sequence" to JsonArray(steps))).takeIf { valid }
    }

    private fun step(
        value: JsonObject?,
        main: JsonObject,
    ): JsonObject? {
        val step = value?.let(::pose) ?: return null
        val phase = (value["phase"] as? JsonPrimitive)?.content
        val complete = "delivery" in step && "style" in step && step["style"] == main["style"]
        return JsonObject(step + ("phase" to JsonPrimitive(phase))).takeIf { complete && phase in phases }
    }

    private fun pose(value: JsonObject): JsonObject? {
        val result = value.filterKeys { it in allowed }
        if (!result.keys.containsAll(listOf("gesture", "face", "mood"))) return null
        return JsonObject(result).takeIf {
            result.all { (key, field) -> field is JsonPrimitive && field.isString && field.content in allowed.getValue(key) }
        }
    }
}

internal suspend fun <T> optional(block: suspend () -> T): T? =
    try {
        withTimeoutOrNull(3200L) { block() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        // An unavailable companion must never interrupt a call or a Run.
        null
    }

/** One performance history per surface, scoped to a conversation or call. */
internal class CompanionDirector(
    private val service: CompanionService,
) {
    private var context: String? = null
    private var previous: JsonObject? = null
    private var recent = emptyList<JsonObject>()
    private val sent = linkedSetOf<String>()

    fun reset() {
        context = null
        previous = null
        recent = emptyList()
    }

    fun used(key: String) = key in sent

    suspend fun direct(
        event: MotionEvent,
        preferences: CompanionPreferences,
    ): JsonObject? {
        if (!preferences.enabled || preferences.still || !sent.add(event.key)) return null
        if (sent.size > 256) sent.remove(sent.first())
        if (context != event.context) {
            reset()
            context = event.context
        }
        val request = directionRequest(event, preferences)
        val result = optional { service.decide(event.voice, event.id, request) } ?: return null
        currentCoroutineContext().ensureActive()
        val clean = CompanionMotion.sanitize(result) ?: return null
        previous = JsonObject(clean - "sequence")
        recent = (recent + JsonObject(clean.filterKeys { it == "gesture" || it == "face" })).takeLast(4)
        return clean
    }

    private fun directionRequest(
        event: MotionEvent,
        preferences: CompanionPreferences,
    ) = buildJsonObject {
        put("style", preferences.style.name.lowercase())
        previous?.let {
            put("previous", it)
            put("recent", JsonArray(recent))
        }
        if (event.voice) put("lines", JsonArray(event.lines.takeLast(4).map { it.line() }))
        if (event.activity != null) {
            put("activity", event.activity)
        } else {
            if (!event.voice) put("dialogue", true)
            put("personalize", preferences.personalize)
        }
    }

    private fun VoiceCaption.line() =
        buildJsonObject {
            put("speaker", speaker)
            put("text", text.trimEnd().takeLast(480).dropWhile { it.isLowSurrogate() })
        }
}

internal data class MotionEvent(
    val key: String,
    val id: String,
    val context: String,
    val voice: Boolean = false,
    val activity: String? = null,
    val lines: List<VoiceCaption> = emptyList(),
)
