package com.jaime.addtracksspotifynowplaying.data.spotify

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import retrofit2.HttpException
import java.io.IOException

sealed interface ApiResult<out T> {
    data class Success<T>(val value: T) : ApiResult<T>

    sealed interface Failure : ApiResult<Nothing> {
        /** 401 that could not be fixed by refreshing the token: the user must log in again. */
        data object Unauthorized : Failure

        /** 429 whose Retry-After was too long to wait for in the background. */
        data class RateLimited(val retryAfterSeconds: Long?) : Failure

        data class Http(val code: Int, val body: String?) : Failure
        data class Network(val cause: IOException) : Failure
        data class Parse(val cause: SerializationException) : Failure
    }
}

inline fun <T, R> ApiResult<T>.map(transform: (T) -> R): ApiResult<R> = when (this) {
    is ApiResult.Success -> ApiResult.Success(transform(value))
    is ApiResult.Failure -> this
}

fun <T> ApiResult<T>.getOrNull(): T? = (this as? ApiResult.Success)?.value

/** Runs one API call and maps every expected failure to [ApiResult.Failure]. */
suspend fun <T> apiCall(block: suspend () -> T): ApiResult<T> = try {
    ApiResult.Success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: HttpException) {
    when (e.code()) {
        401 -> ApiResult.Failure.Unauthorized
        429 -> ApiResult.Failure.RateLimited(e.response()?.headers()?.get("Retry-After")?.toLongOrNull())
        else -> ApiResult.Failure.Http(e.code(), e.response()?.errorBody()?.string())
    }
} catch (e: IOException) {
    ApiResult.Failure.Network(e)
} catch (e: SerializationException) {
    ApiResult.Failure.Parse(e)
}
