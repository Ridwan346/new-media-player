package com.vaultreel.app.domain.model

enum class SortOption(val label: String) {
    DATE_DESC("Newest first"),
    DATE_ASC("Oldest first"),
    NAME_ASC("Name (A–Z)"),
    NAME_DESC("Name (Z–A)"),
    SIZE_DESC("Largest first"),
    SIZE_ASC("Smallest first"),
    DURATION_DESC("Longest first"),
    DURATION_ASC("Shortest first")
}

enum class AutoLockPolicy(val label: String, val timeoutMs: Long) {
    IMMEDIATE("Immediately when backgrounded", 0L),
    SECONDS_30("After 30 seconds", 30_000L),
    MINUTE_1("After 1 minute", 60_000L),
    MINUTES_5("After 5 minutes", 300_000L)
}

data class AppSettings(
    val darkMode: Boolean = true,
    val rememberPlaybackPosition: Boolean = true,
    val autoLockPolicy: AutoLockPolicy = AutoLockPolicy.IMMEDIATE,
    val lockOnExitPrivateSection: Boolean = true,
    val alwaysFlagSecure: Boolean = false,
    val defaultSortOption: SortOption = SortOption.DATE_DESC
)

data class Playlist(
    val id: Long,
    val name: String,
    val createdAtMs: Long,
    val videoCount: Int = 0
)

sealed interface VaultState {
    data object NotInitialized : VaultState
    data class Locked(
        val biometricEnabled: Boolean,
        val biometricAvailable: Boolean,
        val failedAttempts: Int,
        val lockoutRemainingMs: Long
    ) : VaultState
    data class Unlocked(
        val biometricEnabled: Boolean,
        val biometricAvailable: Boolean
    ) : VaultState
}
