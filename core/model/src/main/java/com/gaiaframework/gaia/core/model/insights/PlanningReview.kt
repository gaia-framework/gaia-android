package com.gaiaframework.gaia.core.model.insights

import java.time.Instant

sealed interface PlanningQuery {
    data class Available(
        val minutes: Int? = null,
        val until: Instant? = null,
        val goalId: String? = null,
    ) : PlanningQuery {
        init {
            require(minutes == null || (minutes in 1..1440 && until == null))
        }
    }

    data class Compare(
        val goalId: String,
        val assumption: Assumption,
    ) : PlanningQuery
}

sealed interface Assumption {
    data class Delay(
        val start: Instant,
    ) : Assumption

    data class Target(
        val target: Instant,
    ) : Assumption

    data class Busy(
        val start: Instant,
        val end: Instant,
    ) : Assumption {
        init {
            require(end > start)
        }
    }

    data class Effort(
        val step: Int,
        val minutes: Int,
    ) : Assumption {
        init {
            require(step > 0 && minutes in 1..1440)
        }
    }

    data class Dependency(
        val available: Instant,
    ) : Assumption

    data class Prioritize(
        val beforeGoalId: String,
    ) : Assumption
}

enum class FitStatus { Recommended, NoFit, Uncertain }

enum class EstimateSource { Owner, History, Default }

data class NextAction(
    val goalId: String?,
    val itemId: String?,
    val title: String,
    val step: String?,
    val estimatedMinutes: Int,
    val estimateSource: EstimateSource,
    val reason: String,
)

data class AffectedGoal(
    val goalId: String,
    val title: String,
    val before: String,
    val after: String,
)

sealed interface PlanningReview {
    val revision: Long
    val asOf: String
    val limitations: List<String>

    data class Next(
        override val revision: Long,
        override val asOf: String,
        override val limitations: List<String>,
        val availableMinutes: Int,
        val status: FitStatus,
        val recommendation: NextAction?,
    ) : PlanningReview

    data class Comparison(
        override val revision: Long,
        override val asOf: String,
        override val limitations: List<String>,
        val assumption: String,
        val current: GoalOutlook?,
        val proposed: GoalOutlook?,
        val affected: List<AffectedGoal>,
    ) : PlanningReview
}
