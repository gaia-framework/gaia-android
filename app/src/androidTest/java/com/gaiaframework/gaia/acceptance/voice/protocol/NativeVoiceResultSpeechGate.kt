package com.gaiaframework.gaia

/** Test-only observation. Quiet PCM is a heuristic, never evidence of silence or audibility. */
internal class NativeVoiceResultAudioActivity {
    data class Snapshot(
        val frames: Long,
        val nonzeroFrames: Long,
        val voicedFrames: Long,
        val lastVoicedMs: Long,
        val invalid: Boolean,
        val lastFrameMs: Long = 0,
    )

    private var frames = 0L
    private var nonzeroFrames = 0L
    private var voicedFrames = 0L
    private var lastVoicedMs = 0L
    private var invalid = false
    private var lastFrameMs = 0L

    @Synchronized
    fun observe(
        bytes: ByteArray,
        rate: Int,
        channels: Int,
        nowMs: Long,
    ) {
        if (rate !in RATES || channels !in 1..2 || bytes.isEmpty() || bytes.size % (channels * 2) != 0) {
            invalid = true
            return
        }

        var energy = 0.0
        var nonzero = false

        for (index in bytes.indices step 2) {
            val sample = ((bytes[index].toInt() and 255) or (bytes[index + 1].toInt() shl 8)).toShort().toInt()
            energy += sample.toDouble() * sample
            nonzero = nonzero || sample != 0
        }
        frames++
        lastFrameMs = nowMs

        if (nonzero) nonzeroFrames++
        // A fixed low noise floor only bounds this observer; it does not classify source gaps.
        if (energy >= 32.0 * 32 * (bytes.size / 2)) {
            voicedFrames++
            lastVoicedMs = nowMs
        }
    }

    @Synchronized
    fun invalidate() {
        invalid = true
    }

    @Synchronized
    fun snapshot() = Snapshot(frames, nonzeroFrames, voicedFrames, lastVoicedMs, invalid, lastFrameMs)

    companion object {
        private val RATES = setOf(8_000, 16_000, 24_000, 32_000, 44_100, 48_000)
    }
}

internal class NativeVoiceResultSpeechGate(
    private val epoch: Int,
    private val clears: Long,
    private val discarded: Long,
    private val generation: Long,
    private val baselineVoiced: Long,
    private val startedMs: Long,
) {
    data class Observation(
        val nowMs: Long,
        val active: Boolean,
        val epoch: Int,
        val clears: Long,
        val discarded: Long,
        val generation: Long,
        val captionIdentity: String?,
        val played: Long,
        val queued: Long,
        val activity: NativeVoiceResultAudioActivity.Snapshot,
    )

    private var identity: String? = null
    private var voiceSequence = -1L
    private var stableSince = 0L
    private var drainTarget = Long.MAX_VALUE
    private var firstStableFrame = 0L

    fun observe(value: Observation): Boolean {
        check(value.active) { "Result speech observation ended before quiescence" }
        check(value.epoch == epoch && value.generation == generation) { "Result speech observation owner changed" }
        check(value.clears == clears && value.discarded == discarded) { "Result speech observation audio cleared or discarded" }
        check(!value.activity.invalid) { "Result speech observation PCM format invalid" }
        check(value.nowMs - startedMs <= 45_000) { "Result caption/playback quiescence not observed within 45 seconds" }

        if (value.captionIdentity == null || value.activity.voicedFrames <= baselineVoiced) {
            identity = null
            return false
        }

        if (identity != value.captionIdentity || voiceSequence != value.activity.voicedFrames) {
            identity = value.captionIdentity
            voiceSequence = value.activity.voicedFrames
            stableSince = value.nowMs
            firstStableFrame = value.activity.frames
            // Continuous quiet frames may follow speech. Fence the observed boundary rather than await an empty queue.
            drainTarget = value.played + value.queued
            return false
        }

        return value.nowMs - maxOf(stableSince, value.activity.lastVoicedMs) >= 2_000 &&
            value.played >= drainTarget &&
            value.activity.frames > firstStableFrame &&
            value.nowMs - value.activity.lastFrameMs <= 500
    }
}

/** Exact test-result matching, not intent routing. Old text must be removed by the caller. */
internal object NativeVoiceResultCaptionMatcher {
    private val small =
        listOf(
            "zero",
            "one",
            "two",
            "three",
            "four",
            "five",
            "six",
            "seven",
            "eight",
            "nine",
            "ten",
            "eleven",
            "twelve",
            "thirteen",
            "fourteen",
            "fifteen",
            "sixteen",
            "seventeen",
            "eighteen",
            "nineteen",
        )
    private val tens = listOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")

    fun matches(
        text: String,
        expected: String,
    ): Boolean {
        val tokens = Regex("[a-z]+|[0-9]+").findAll(text.lowercase()).map { it.value }.toList()
        val parts = Regex("[A-Za-z]+|[0-9]+").findAll(expected).map { it.value.lowercase() }.toList()

        if (parts.isEmpty()) return false

        var variants = setOf("")

        for (part in parts) {
            val forms = if (part.all(Char::isDigit)) numberForms(part) else setOf(part)
            variants = variants.flatMap { prefix -> forms.map { "$prefix $it".trim() } }.toSet()
        }

        val numericWords = (small + tens + listOf("hundred", "thousand")).filter { it.isNotEmpty() }.toSet()

        return variants.any { variant ->
            val words = variant.split(" ")
            tokens.indices.any { start ->
                tokens.drop(start).take(words.size) == words &&
                    tokens.getOrNull(start + words.size)?.let { it !in numericWords && !it.all(Char::isDigit) } != false &&
                    (
                        parts.first().any(Char::isLetter) ||
                            tokens.getOrNull(start - 1)?.let { it !in numericWords && !it.all(Char::isDigit) } != false
                    )
            }
        }
    }

    private fun numberForms(digits: String): Set<String> {
        val forms = mutableSetOf(digits, digits.map { small[it.digitToInt()] }.joinToString(" "), digits.toList().joinToString(" "))

        if (digits.length <= 3 && !digits.startsWith("0")) forms += words(digits.toInt())
        for (split in 1 until digits.length) {
            val first = digits.take(split)
            val rest = digits.drop(split)

            if (first.length <= 3 &&
                rest.length <= 3 &&
                !first.startsWith("0") &&
                !rest.startsWith("0")
            ) {
                forms += "${words(first.toInt())} ${words(rest.toInt())}"
            }
        }
        forms += forms.filter { "hundred " in it }.map { it.replace("hundred ", "hundred and ") }

        return forms
    }

    private fun words(number: Int): String =
        when {
            number < 20 -> small[number]
            number < 100 -> tens[number / 10] + if (number % 10 == 0) "" else " ${small[number % 10]}"
            else -> "${small[number / 100]} hundred" + if (number % 100 == 0) "" else " ${words(number % 100)}"
        }
}

/** Half-open provider sample coverage for only the matched timed caption, not padded clip completion. */
internal object NativeVoiceResultIntervalCoverage {
    fun validTimes(
        startMs: Double,
        endMs: Double,
    ): Boolean = startMs.isFinite() && endMs.isFinite() && startMs >= 0 && endMs > startMs && endMs < Long.MAX_VALUE / 24.0

    fun covers(
        startMs: Double,
        endMs: Double,
        startSample: Long,
        endSample: Long,
        rate: Int,
        gaps: List<Pair<Long, Long>>,
    ): Boolean {
        if (!validTimes(startMs, endMs) || rate != 24_000) return false
        if (startSample < 0 ||
            endSample <= startSample ||
            gaps.any { (first, last) -> first < startSample || last > endSample || last <= first }
        ) {
            return false
        }

        val start = kotlin.math.floor(startMs * 24).toLong()
        val end = kotlin.math.ceil(endMs * 24).toLong()

        return startSample <= start && endSample >= end && gaps.none { (first, last) -> first < end && last > start }
    }
}

/** Authoritative timed-caption proof is invalidated whenever playback/caption observation restarts. */
internal class NativeVoiceResultSpeechProof {
    private var identity: String? = null
    private var voiceSequence = -1L

    fun current(
        quiet: Boolean,
        currentIdentity: String?,
        currentVoiceSequence: Long,
    ): Boolean {
        if (!quiet || currentIdentity != identity || currentVoiceSequence != voiceSequence) {
            identity = null
            return false
        }

        return identity != null
    }

    fun save(
        currentIdentity: String,
        currentVoiceSequence: Long,
    ) {
        identity = currentIdentity
        voiceSequence = currentVoiceSequence
    }
}
