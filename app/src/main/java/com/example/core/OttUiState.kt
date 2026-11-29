package com.example.core

/**
 * Standard 4-state OTT screen contract: Loading, Content, Empty, Error.
 * Used by upgraded screens and repositories alongside backwards-compatible [com.example.model.UiState].
 */
sealed interface OttUiState<out T> {
    data object Loading : OttUiState<Nothing>
    data class Content<T>(val data: T) : OttUiState<T>
    data class Empty(val message: String) : OttUiState<Nothing>
    data class Error(
        val error: AppError,
        val message: String = error.toUserMessage()
    ) : OttUiState<Nothing>
}
