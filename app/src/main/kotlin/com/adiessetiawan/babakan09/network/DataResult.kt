package com.adiessetiawan.babakan09.network

sealed class DataResult<out T> {
    data object Loading : DataResult<Nothing>()
    data class Success<out T>(
        val data: T,
        val fromCache: Boolean = false
    ) : DataResult<T>()
    data class Error(
        val message: String,
        val cause: Throwable? = null,
        val cachedData: Nothing? = null
    ) : DataResult<Nothing>()
}
