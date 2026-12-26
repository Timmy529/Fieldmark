package com.fieldmark.app.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.fieldmark.app.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runInterruptible
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit

/**
 * The one way Fieldmark goes online. It only ever downloads: photos (Wikimedia), nearby sightings
 * for Explore (iNaturalist) and updates (GitHub). Nothing about your lists is sent.
 *
 * Some phones let you deny an app network access. Then [permitted] is false and everything that
 * needs a connection is switched off, while the rest of the app works as usual.
 */
class Online(private val context: Context, prefs: Prefs, scope: CoroutineScope) {
    private val _permitted = MutableStateFlow(checkPermitted())
    val permitted: StateFlow<Boolean> = _permitted.asStateFlow()

    /** Whether to show photos and look up sightings: allowed by Android and switched on in Settings. */
    val enabled: StateFlow<Boolean> = combine(prefs.onlineFeatures, _permitted) { on, allowed -> on && allowed }
        .stateIn(scope, SharingStarted.Eagerly, prefs.onlineFeatures.value && _permitted.value)

    fun refresh() {
        _permitted.value = checkPermitted()
    }

    private fun checkPermitted() =
        ContextCompat.checkSelfPermission(context, Manifest.permission.INTERNET) == PackageManager.PERMISSION_GRANTED

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .dispatcher(Dispatcher().apply { maxRequestsPerHost = 4 }) // scrolling asks for many photos at once
            .addInterceptor { chain ->
                val request = chain.request().newBuilder()
                    .header("User-Agent", "Fieldmark/${BuildConfig.VERSION_NAME} (Android bird-listing app)")
                    .build()
                try {
                    var response = chain.proceed(request)
                    // Wikimedia turns requests away when they come too fast; wait a moment and ask again.
                    var tries = 1
                    while (response.code == 429 && request.url.host == PHOTO_HOST && tries <= 3) {
                        response.close()
                        Thread.sleep(tries * 1_500L)
                        response = chain.proceed(request)
                        tries++
                    }
                    response
                } catch (e: InterruptedException) {
                    throw InterruptedIOException("Cancelled").apply { initCause(e) }
                } catch (e: SecurityException) {
                    // Thrown when network access is denied; OkHttp would crash the app on anything but IOException.
                    throw IOException("Network access is blocked for Fieldmark", e)
                }
            }
            .build()
    }

    private companion object {
        const val PHOTO_HOST = "upload.wikimedia.org"
    }

    class HttpError(val code: Int) : IOException("The server answered with an error ($code)")

    /** Fetches a page as text, throwing [HttpError] or another IOException if it can't. */
    suspend fun text(url: String): String = runInterruptible(Dispatchers.IO) {
        client.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) throw HttpError(r.code)
            r.body?.string() ?: throw IOException("Empty answer")
        }
    }
}
