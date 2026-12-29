package com.gaiaframework.gaia

import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.NativeExternalFlow
import com.gaiaframework.gaia.core.model.NativeExternalReturn
import com.gaiaframework.gaia.core.model.NativeExternalStatus
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

internal class NativeCallbackParser(
    private val configuration: EnvironmentConfiguration,
    private val consumeHosted: (String?, String?) -> Long? = { _, _ -> null },
) {
    fun parse(
        rawValue: String,
        generation: Long,
    ): NativeExternalReturn? {
        val callback = runCatching { URI(rawValue) }.getOrNull() ?: return null
        return when {
            callback.matches(configuration.accountAccessCallbackUrl) ->
                callback.accountAccessReturn(generation)
            callback.matches(configuration.integrationCallbackUrl) ->
                callback.integrationReturn(generation)
            else -> null
        }
    }

    private fun URI.accountAccessReturn(generation: Long): NativeExternalReturn? {
        val hosted = configuration.confirmedIssuer != null
        val parameters = strictQuery(if (hosted) HOSTED_ACCOUNT_PARAMETERS else ACCOUNT_ACCESS_PARAMETERS) ?: return null
        if (hosted && parameters["native_mode"] != "self_hosted") return null
        val fields = parameters.accountFields() ?: return null
        val result = createReturn(generation, NativeExternalFlow.ACCOUNT_ACCESS, fields)
        return if (hosted) result?.correlateHosted(parameters) else result
    }

    private fun NativeExternalReturn.correlateHosted(parameters: Map<String, String>): NativeExternalReturn? {
        val outcome = parameters["linkOutcome"]
        val successfulLink = provider == "msentra" && status == NativeExternalStatus.SUCCESS
        if (outcome != null && (!successfulLink || outcome !in LINK_OUTCOMES)) return null
        val attempt = consumeHosted(provider, parameters["client_state"]) ?: return null
        return copy(hostedAttemptId = attempt, alreadyLinked = outcome == "already_linked")
    }

    private fun Map<String, String>.accountFields(): CallbackFields? {
        val action = get("passkeyAction")
        if (action != null && ("linkProvider" in this || "linkStatus" in this)) return null
        return CallbackFields(
            provider = if (action == null) get("linkProvider") else "passkey_$action",
            status = if (action == null) get("linkStatus") else get("passkeyStatus"),
            error = get("error"),
            errorCode = get("errorCode"),
        )
    }

    private fun URI.integrationReturn(generation: Long): NativeExternalReturn? {
        val parameters = strictQuery(INTEGRATION_PARAMETERS) ?: return null
        return createReturn(
            generation = generation,
            flow = NativeExternalFlow.INTEGRATION,
            fields =
                CallbackFields(
                    provider = parameters["integrationProvider"],
                    status = parameters["integrationStatus"],
                    error = parameters["error"],
                    errorCode = parameters["errorCode"],
                    transactionId = parameters["integrationTxnId"],
                ),
        )
    }

    private fun createReturn(
        generation: Long,
        flow: NativeExternalFlow,
        fields: CallbackFields,
    ): NativeExternalReturn? {
        val normalizedProvider = fields.provider?.takeIf(PROVIDER::matches)
        val statuses =
            if (flow == NativeExternalFlow.INTEGRATION && normalizedProvider in setOf("google", "microsoft")) {
                GOOGLE_STATUSES
            } else {
                STATUSES
            }
        val status = fields.status ?: return null
        val normalizedStatus = statuses.getOrElse(status) { return null }
        val valid =
            normalizedProvider != null &&
                fields.error.isValidOptionalError() &&
                fields.errorCode.isValidOptionalErrorCode() &&
                (fields.transactionId == null || TRANSACTION_ID.matches(fields.transactionId))
        if (!valid) return null
        return NativeExternalReturn(
            generation = generation,
            flow = flow,
            provider = requireNotNull(normalizedProvider),
            status = normalizedStatus,
            errorMessage = fields.error,
            errorCode = fields.errorCode,
            integrationTxnId = fields.transactionId,
        )
    }

    private fun URI.matches(expectedValue: String): Boolean {
        val expected = runCatching { URI(expectedValue) }.getOrNull() ?: return false
        return scheme == "https" &&
            scheme == expected.scheme &&
            rawAuthority == expected.rawAuthority &&
            host == expected.host &&
            port == -1 &&
            userInfo == null &&
            rawPath == expected.rawPath &&
            rawFragment == null
    }

    private fun URI.strictQuery(allowedNames: Set<String>): Map<String, String>? {
        val query = rawQuery?.takeIf(String::isNotBlank) ?: return null
        val decoded = query.split('&').map { it.decodeQueryPair() }
        if (decoded.any { it == null }) return null
        val pairs = decoded.filterNotNull()
        val names = pairs.map { it.first }
        val isValid = names.all(allowedNames::contains) && names.distinct().size == names.size
        return pairs.takeIf { isValid }?.toMap(linkedMapOf())
    }

    private fun String.decodeQueryPair(): Pair<String, String>? {
        val parts = split('=', limit = 2)
        if (parts.size != 2) return null
        val name = parts[0].decodeQueryComponent() ?: return null
        val value = parts[1].decodeQueryComponent() ?: return null
        return name to value
    }

    private fun String.decodeQueryComponent(): String? = runCatching { URLDecoder.decode(this, StandardCharsets.UTF_8.name()) }.getOrNull()

    private companion object {
        val LINK_OUTCOMES = setOf("already_linked", "linked")
        val ACCOUNT_ACCESS_PARAMETERS = setOf("linkProvider", "linkStatus", "error", "errorCode")
        val HOSTED_ACCOUNT_PARAMETERS =
            ACCOUNT_ACCESS_PARAMETERS + setOf("client_state", "native_mode", "passkeyAction", "passkeyStatus", "linkOutcome")
        val INTEGRATION_PARAMETERS = setOf("integrationProvider", "integrationStatus", "integrationTxnId", "error", "errorCode")
        val TRANSACTION_ID = Regex("[A-Za-z0-9_-]{1,128}")
        val PROVIDER = Regex("[A-Za-z0-9_-]{1,40}")
        val STATUSES =
            mapOf(
                "success" to NativeExternalStatus.SUCCESS,
                "error" to NativeExternalStatus.ERROR,
            )
        val GOOGLE_STATUSES = STATUSES + mapOf("connected" to NativeExternalStatus.SUCCESS, "failed" to NativeExternalStatus.ERROR)
    }
}

private data class CallbackFields(
    val provider: String?,
    val status: String?,
    val error: String?,
    val errorCode: String?,
    val transactionId: String? = null,
)

private const val MAX_CALLBACK_ERROR_LENGTH = 180
private val CALLBACK_ERROR_CODE = Regex("[A-Za-z0-9._:-]{1,80}")

private fun String?.isValidOptionalError(): Boolean = this == null || (isNotBlank() && length <= MAX_CALLBACK_ERROR_LENGTH)

private fun String?.isValidOptionalErrorCode(): Boolean = this == null || CALLBACK_ERROR_CODE.matches(this)
