package com.recall.app.core.model

/**
 * Typed domain failure hierarchy. Domain and data layers return [AppResult]
 * rather than throwing raw exceptions across module boundaries.
 */
sealed interface AppError {
    val message: String

    data class StorageIo(override val message: String) : AppError

    data class MediaUnavailable(override val message: String, val screenshotId: String? = null) :
        AppError

    data class DecodeFailed(override val message: String) : AppError

    data class ModelError(override val message: String) : AppError

    data class SecurityLocked(override val message: String) : AppError

    data class Validation(override val message: String) : AppError

    data class Unexpected(override val message: String) : AppError
}

/**
 * Typed domain result wrapper for use cases and repositories.
 */
sealed interface AppResult<out T> {
    data class Success<T>(val value: T) : AppResult<T>

    data class Failure(val error: AppError) : AppResult<Nothing>
}

inline fun <T, R> AppResult<T>.map(transform: (T) -> R): AppResult<R> = when (this) {
    is AppResult.Success -> AppResult.Success(transform(value))
    is AppResult.Failure -> this
}

inline fun <T> AppResult<T>.getOrNull(): T? = when (this) {
    is AppResult.Success -> value
    is AppResult.Failure -> null
}
