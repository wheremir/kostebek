package com.kostebek.dpi.model

import kotlinx.serialization.Serializable

@Serializable
data class BypassEvent(
    val domain: String,
    val strategy: StrategyMode,
    val networkType: Int = 0,
    val timestampMs: Long = 0L
)

@Serializable
data class DpiStats(
    val activeTcp: Int = 0,
    val activeUdp: Int = 0,
    val bypassedTotal: Long = 0L,
    val autoEscalations: Long = 0L,
    val dnsQueries: Long = 0L,
    val dnsCacheHits: Long = 0L,
    val quicBlocked: Long = 0L,
    val bytesTx: Long = 0L,
    val bytesRx: Long = 0L,
    val networkType: Int = 0,
    val recentEvents: List<BypassEvent> = emptyList()
)
