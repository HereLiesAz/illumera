package com.hereliesaz.illumera.data.recommend

import com.hereliesaz.illumera.data.taste.TasteStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import javax.inject.Inject
import javax.inject.Singleton

/** Builds [TasteProfile]s from the live signal and verdict stores. */
@Singleton
class TasteProfileProvider @Inject constructor(
    private val signalStore: TraktSignalStore,
    private val tasteStore: TasteStore
) {
    fun current(nowMs: Long = System.currentTimeMillis()): TasteProfile =
        TasteProfile(signalStore.snapshot(), tasteStore.entries.value, nowMs)

    /** Emits a new value whenever anything that changes scoring changes. */
    val version: Flow<Long> = combine(signalStore.signals, tasteStore.entries) { signals, tastes ->
        TasteProfile(signals, tastes, 0L).fingerprint
    }.distinctUntilChanged()
}
