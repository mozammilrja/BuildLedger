package com.buildledger.core.common

/** Result of a user-initiated operation: either success or a list of human-readable validation errors. */
sealed interface Outcome<out T> {
    data class Success<T>(val value: T) : Outcome<T>
    data class Invalid(val errors: Map<String, String>) : Outcome<Nothing> {
        constructor(field: String, message: String) : this(mapOf(field to message))
    }
    data class Failure(val message: String, val cause: Throwable? = null) : Outcome<Nothing>
}

inline fun <T> Outcome<T>.onSuccess(block: (T) -> Unit): Outcome<T> { if (this is Outcome.Success) block(value); return this }
