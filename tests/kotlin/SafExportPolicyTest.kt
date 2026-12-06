package com.codespace.android

fun main() {
    val baseline = "a".repeat(64)
    val updated = "b".repeat(64)
    val other = "c".repeat(64)

    check(SafExportPolicy.decide(null, false, false, null, updated) == SafExportDecision.WRITE_NEW)
    check(SafExportPolicy.decide(null, true, true, updated, updated) == SafExportDecision.ALREADY_APPLIED)
    check(SafExportPolicy.decide(null, true, true, other, updated) == SafExportDecision.CONFLICT)
    check(SafExportPolicy.decide(null, true, false, null, updated) == SafExportDecision.CONFLICT)
    check(SafExportPolicy.decide(baseline, true, true, baseline, updated) == SafExportDecision.WRITE_EXISTING)
    check(SafExportPolicy.decide(baseline, true, true, updated, updated) == SafExportDecision.ALREADY_APPLIED)
    check(SafExportPolicy.decide(baseline, true, true, other, updated) == SafExportDecision.CONFLICT)
    check(SafExportPolicy.decide(baseline, false, false, null, updated) == SafExportDecision.CONFLICT)

    println("SAF export policy: 8/8 passed")
}
