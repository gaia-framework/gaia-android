package com.gaiaframework.gaia.core.domain.features

import com.gaiaframework.gaia.core.model.AccountRemovalMode
import com.gaiaframework.gaia.core.model.AccountRemovalProof
import com.gaiaframework.gaia.core.model.AccountVerification
import com.gaiaframework.gaia.core.model.DuplicateAccountSummary
import com.gaiaframework.gaia.core.model.FederatedAccountChallenge

interface AccountRemovalRepository {
    fun sessionGeneration(): Long

    suspend fun summary(owner: Long): DuplicateAccountSummary

    suspend fun verifyTotp(
        owner: Long,
        mode: AccountRemovalMode,
        code: String,
    ): AccountVerification

    suspend fun startFederated(
        owner: Long,
        provider: String,
    ): FederatedAccountChallenge

    suspend fun completeFederated(
        owner: Long,
        challenge: FederatedAccountChallenge,
        credential: String,
    ): AccountVerification

    suspend fun remove(
        owner: Long,
        mode: AccountRemovalMode,
        confirmation: String,
        proof: AccountRemovalProof,
    ): String?

    suspend fun clearDeletedSession(owner: Long)
}
