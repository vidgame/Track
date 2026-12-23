package com.example.gymtracker

/** Declaration order is startup priority; a visible prompt keeps its turn until dismissed. */
internal enum class StartupPrompt { WhatsNew, RecommendedUpdate, YearRewind, Rewind, DriveRecovery }

internal fun startupChecksComplete(sessionReady: Boolean, checkingUpdate: Boolean, checkingLoginSync: Boolean): Boolean =
    sessionReady && !checkingUpdate && !checkingLoginSync

internal fun nextStartupPrompt(
    active: StartupPrompt?, pending: Set<StartupPrompt>, initialized: Boolean
): StartupPrompt? = when {
    active != null && active in pending -> active
    !initialized -> null
    else -> StartupPrompt.entries.firstOrNull { it in pending }
}
