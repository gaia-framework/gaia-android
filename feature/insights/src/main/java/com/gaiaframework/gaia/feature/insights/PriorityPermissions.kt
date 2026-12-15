package com.gaiaframework.gaia.feature.insights

import com.gaiaframework.gaia.core.model.insights.InsightPreferences
import com.gaiaframework.gaia.core.model.insights.InsightReliability

internal fun InsightReliability.validFor(prefs: InsightPreferences) =
    validPriorities() &&
        reserve in 0..minOf(10, prefs.dailyLimit) &&
        retryLimit in 0..3 &&
        (retryLimit == 0 || retryMinutes in 5..120) &&
        validTiming()

private fun InsightReliability.validTiming() = leadMinutes in 0..1440 && effortMinutes in 1..480 && travelMinutes in 0..240

internal fun InsightReliability.validPriorities() =
    priorities.size <= 10 &&
        priorities.all { it.length in 1..140 && it.none(Char::isISOControl) } &&
        priorities.distinctBy { it.lowercase() }.size == priorities.size

internal val InsightPreferences.canDiscover: Boolean
    get() = investigate && "dependency" in categories && sources.any { it.startsWith("github:") }

internal val InsightPreferences.canAutomateReminders: Boolean
    get() = "learned" in sources && "activity" in sources && "commitment" in categories

/** Omit unsupported switches when talking to an older server. */
private fun Boolean?.allowedWhen(permitted: Boolean) = this?.let { it && permitted }

/** Revoking a source or lowering a limit also narrows any dependent grants in this same revision. */
internal fun InsightPreferences.withAllowedPriorities(): InsightPreferences {
    val policy = reliability ?: return this
    val active =
        policy.copy(
            reserve = policy.reserve.coerceAtMost(dailyLimit),
            criticalCategories = policy.criticalCategories.filter { it in categories },
            criticalSources =
                policy.criticalSources.filter { it in sources && !it.startsWith("project:") && !it.startsWith("assistant:") },
            alertProjects = policy.alertProjects.filter { "project:$it" in sources },
            learnOutcomes = policy.learnOutcomes && personalize,
            learnBehavior = policy.learnBehavior.allowedWhen(personalize),
            predictiveAlerts = policy.predictiveAlerts.allowedWhen(policy.planning),
            discoverDependencies = policy.discoverDependencies && canDiscover,
            autoReminders = policy.autoReminders && canAutomateReminders,
        )
    return copy(reliability = active)
}
