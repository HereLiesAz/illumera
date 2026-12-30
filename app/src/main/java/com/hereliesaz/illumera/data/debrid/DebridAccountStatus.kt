package com.hereliesaz.illumera.data.debrid

import com.hereliesaz.illumera.data.model.debrid.DebridAccountInfo
import com.hereliesaz.illumera.data.model.debrid.DebridResult
import java.time.Instant
import java.time.OffsetDateTime

/** What a service's own account endpoint last said about a connection. */
sealed interface DebridAccountStatus {
    /** Not checked, or the check could not tell (network trouble, no expiry reported). */
    data object Unknown : DebridAccountStatus
    /** Premium runs until [untilMs]. */
    data class Active(val untilMs: Long) : DebridAccountStatus
    data object Expired : DebridAccountStatus
    /** The service refused the key. */
    data object Rejected : DebridAccountStatus

    /** Only definite bad news stops a service from being used. */
    val usable: Boolean get() = this !is Expired && this !is Rejected
}

/** Reads a status out of an account check. Expiry arrives as ISO-8601 or epoch seconds. */
internal fun accountStatus(
    result: DebridResult<DebridAccountInfo>,
    nowMs: Long = System.currentTimeMillis()
): DebridAccountStatus = when (result) {
    is DebridResult.Failure ->
        if (result.httpStatus == 401 || result.httpStatus == 403) DebridAccountStatus.Rejected
        else DebridAccountStatus.Unknown
    is DebridResult.Success -> {
        val raw = result.value.premiumUntil?.trim().orEmpty()
        val untilMs = raw.toLongOrNull()?.let { it * 1_000L }
            ?: runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(raw).toInstant().toEpochMilli() }.getOrNull()
        when {
            untilMs == null -> DebridAccountStatus.Unknown
            untilMs <= nowMs -> DebridAccountStatus.Expired
            else -> DebridAccountStatus.Active(untilMs)
        }
    }
}
