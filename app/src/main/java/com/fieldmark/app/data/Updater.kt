package com.fieldmark.app.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.fieldmark.app.BuildConfig
import com.fieldmark.app.domain.isNewerVersion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Settings > Check for updates: finds the newest release on GitHub, downloads its APK and hands it
 * to Android's installer. Only runs when asked. Android itself refuses an APK that isn't signed
 * with the same key as the installed app.
 */
class Updater(private val context: Context, private val online: Online, private val scope: CoroutineScope) {
    data class Release(val version: String, val apkUrl: String, val size: Long, val sha256: String?)

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val release: Release) : State
        /** [percent] is null until the size is known. */
        data class Downloading(val release: Release, val percent: Int?) : State
        data class Ready(val release: Release, val apk: File) : State
        /** [release] is set when the download failed, so it can be tried again. */
        data class Failed(val message: String, val release: Release? = null) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    private val folder get() = File(context.cacheDir, "updates")

    fun check() {
        if (_state.value is State.Checking || _state.value is State.Downloading) return
        _state.value = State.Checking
        scope.launch {
            _state.value = try {
                val release = parse(JSONObject(online.text(LATEST)))
                when {
                    release == null -> State.Failed("The latest release has no APK to install.")
                    isNewerVersion(release.version, BuildConfig.VERSION_NAME) -> State.Available(release)
                    else -> State.UpToDate
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Online.HttpError) {
                State.Failed(
                    when (e.code) {
                        404 -> "No releases have been published yet."
                        403, 429 -> "GitHub is busy. Try again in a while."
                        else -> "GitHub answered with an error (${e.code}). Try again later."
                    }
                )
            } catch (_: IOException) {
                State.Failed("Couldn't reach GitHub. Check your connection and try again.")
            } catch (_: JSONException) {
                State.Failed("GitHub sent an answer Fieldmark didn't understand.")
            }
        }
    }

    private fun parse(json: JSONObject): Release? {
        val assets = json.getJSONArray("assets")
        val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
            .firstOrNull { it.getString("name").endsWith(".apk", ignoreCase = true) } ?: return null
        return Release(
            version = json.getString("tag_name").removePrefix("v"),
            apkUrl = apk.getString("browser_download_url"),
            size = apk.optLong("size"),
            sha256 = apk.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:"),
        )
    }

    fun download(release: Release) {
        if (_state.value is State.Downloading) return
        _state.value = State.Downloading(release, null)
        scope.launch {
            _state.value = try {
                State.Ready(release, runInterruptible(Dispatchers.IO) { fetch(release) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: BadDownload) {
                State.Failed(e.message!!, release)
            } catch (_: IOException) {
                State.Failed("The download didn't finish. Check your connection and try again.", release)
            }
        }
    }

    private class BadDownload(message: String) : IOException(message)

    private fun fetch(release: Release): File {
        folder.deleteRecursively()
        folder.mkdirs()
        val apk = File(folder, "Fieldmark.apk")
        val sha = MessageDigest.getInstance("SHA-256")
        online.client.newCall(Request.Builder().url(release.apkUrl).build()).execute().use { r ->
            if (!r.isSuccessful) throw Online.HttpError(r.code)
            val body = r.body ?: throw IOException("Empty answer")
            val total = release.size.takeIf { it > 0 } ?: body.contentLength()
            var done = 0L
            apk.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                val input = body.byteStream()
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    sha.update(buffer, 0, n)
                    done += n
                    if (total > 0) _state.value = State.Downloading(release, (done * 100 / total).toInt().coerceAtMost(100))
                }
            }
            if (release.size > 0 && done != release.size) throw IOException("Incomplete download")
        }
        val digest = sha.digest().joinToString("") { "%02x".format(it) }
        if (release.sha256 != null && !digest.equals(release.sha256, ignoreCase = true)) {
            apk.delete()
            throw BadDownload("The download was damaged, so it was thrown away. Try again.")
        }
        return apk
    }

    /** Opens Android's installer, which asks for confirmation (and, the first time, for permission). */
    fun install(ready: State.Ready) {
        if (!ready.apk.exists()) { // Android may clear the cache at any time
            _state.value = State.Available(ready.release)
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", ready.apk)
        try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: ActivityNotFoundException) {
            _state.value = State.Failed("This phone has no installer for APK files.", ready.release)
        }
    }

    private companion object {
        const val LATEST = "https://api.github.com/repos/Timmy529/Fieldmark/releases/latest"
    }
}
