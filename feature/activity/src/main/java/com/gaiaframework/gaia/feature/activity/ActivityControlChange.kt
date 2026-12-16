package com.gaiaframework.gaia.feature.activity

import com.gaiaframework.gaia.core.domain.features.ActivityFailure
import com.gaiaframework.gaia.core.domain.features.ActivityIssue
import com.gaiaframework.gaia.core.domain.features.ActivityRepository
import com.gaiaframework.gaia.core.model.activity.DelegationCapabilities

internal sealed class ActivityControlChange(
    val revision: Long,
) {
    abstract suspend fun apply(
        repository: ActivityRepository,
        policy: DelegationCapabilities,
    ): DelegationCapabilities

    class Freeze(
        revision: Long,
        private val frozen: Boolean,
    ) : ActivityControlChange(revision) {
        override suspend fun apply(
            repository: ActivityRepository,
            policy: DelegationCapabilities,
        ): DelegationCapabilities {
            if (policy.mode != "execute" || policy.frozen == frozen) throw ActivityFailure(ActivityIssue.Conflict)
            return repository.policy(frozen, revision)
        }
    }

    class Limits(
        revision: Long,
        private val limit: Int?,
        private val allow: Boolean?,
    ) : ActivityControlChange(revision) {
        override suspend fun apply(
            repository: ActivityRepository,
            policy: DelegationCapabilities,
        ): DelegationCapabilities {
            if (limit != null && limit !in 0..(policy.dailyChangeLimit ?: -1)) throw ActivityFailure(ActivityIssue.Rejected)
            return repository.limits(policy, limit, allow)
        }
    }
}
