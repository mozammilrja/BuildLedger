package com.buildledger.core.ui

/**
 * Stores one entry at a time: a second tap while the first is still being written does nothing, so nothing is recorded twice. For use on the main thread, as the first
 * thing in a `viewModelScope.launch`. [once] is asked with what is stored: for photos and papers the file, because a second one is never a double tap. Payments, expenses, purchases and stock have a number of their own on top of that, which also holds after a crash.
 */
class Storing {
    @PublishedApi internal val running = HashSet<String>()
    suspend inline fun once(what: String, block: () -> Unit) { if (!running.add(what)) return; try { block() } finally { running.remove(what) } }
}
