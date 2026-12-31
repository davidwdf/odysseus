package hk.nextbus.data

import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response

/** The body of a 2xx answer. Cancelling the coroutine cancels the call. */
internal suspend fun Call.body(): ByteArray = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

        override fun onResponse(call: Call, response: Response) {
            val bytes = try {
                response.use {
                    if (!it.isSuccessful) throw IOException("HTTP ${it.code}")
                    it.body.bytes()
                }
            } catch (e: IOException) {
                return continuation.resumeWithException(e)
            }
            continuation.resume(bytes)
        }
    })
}
