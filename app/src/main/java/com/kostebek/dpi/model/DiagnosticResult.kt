package com.kostebek.dpi.model

import kotlinx.serialization.Serializable

@Serializable
data class AutoTuneResult(
    val strategy: StrategyMode = StrategyMode.SmartAuto,
    val latencyMs: Long = 0L,
    val passed: Int = 0,
    val total: Int = 0,
    val probedDomain: String = ""
)

@Serializable
data class DiagnosticTargetResult(
    val domain: String,
    val strategy: StrategyMode,
    val success: Boolean,
    val latencyMs: Long = 0L,
    val error: String? = null
)

@Serializable
data class StrategyTestResult(
    val strategy: StrategyMode,
    val passed: Int,
    val total: Int,
    val avgLatencyMs: Long = 0L,
    val results: List<DiagnosticTargetResult> = emptyList()
)

@Serializable
data class DiagnosticsReport(
    val testedDomains: List<String> = emptyList(),
    val strategies: List<StrategyTestResult> = emptyList(),
    val recommendedStrategy: StrategyMode = StrategyMode.DisorderTlsRecSplit
)
