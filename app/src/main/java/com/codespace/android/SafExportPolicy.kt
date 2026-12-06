package com.codespace.android

/** Pure decision logic for restart-safe SAF export reconciliation. */
internal enum class SafExportDecision {
    WRITE_NEW,
    WRITE_EXISTING,
    ALREADY_APPLIED,
    CONFLICT
}

internal object SafExportPolicy {
    fun decide(
        baselineHash: String?,
        safExists: Boolean,
        safIsFile: Boolean,
        safHash: String?,
        localHash: String
    ): SafExportDecision {
        if (baselineHash == null) {
            if (!safExists) return SafExportDecision.WRITE_NEW
            return if (safIsFile && safHash == localHash) {
                SafExportDecision.ALREADY_APPLIED
            } else {
                SafExportDecision.CONFLICT
            }
        }

        if (!safExists || !safIsFile || safHash == null) return SafExportDecision.CONFLICT
        return when (safHash) {
            baselineHash -> SafExportDecision.WRITE_EXISTING
            localHash -> SafExportDecision.ALREADY_APPLIED
            else -> SafExportDecision.CONFLICT
        }
    }
}
