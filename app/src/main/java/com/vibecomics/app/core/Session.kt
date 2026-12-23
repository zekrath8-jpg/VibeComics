package com.vibecomics.app.core

/** Tracks app-lock state across activities. */
object Session {
    @Volatile
    var lastUnlockAt: Long = 0L

    fun needsLock(): Boolean {
        if (!Prefs.lockEnabled || Prefs.pinHash.isEmpty()) return false
        val timeoutMs = Prefs.lockTimeoutSec * 1000L
        return System.currentTimeMillis() - lastUnlockAt > timeoutMs
    }

    fun unlock() {
        lastUnlockAt = System.currentTimeMillis()
    }
}
