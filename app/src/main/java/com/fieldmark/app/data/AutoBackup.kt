package com.fieldmark.app.data

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Writes a rolling backup file into a folder the user picked (Downloads, an SD card, a synced
 * folder...). The previous copy is kept as a fallback until the new one is complete.
 */
class AutoBackup(private val context: Context, private val repo: Repository) {
    private val lock = Mutex()

    sealed interface Result {
        data object Off : Result
        data object Skipped : Result
        data class Done(val summary: Backup.Summary) : Result
        data class Failed(val message: String) : Result
    }

    /** Backs up when it's been a day since the last one, or always when [force] is set. */
    suspend fun run(force: Boolean = false): Result = lock.withLock {
        withContext(Dispatchers.IO) {
            val uri = repo.prefs.autoBackupUri.value
            if (uri.isBlank()) return@withContext Result.Off
            if (!force && System.currentTimeMillis() - repo.prefs.lastBackupAt.value < 20 * 3_600_000L) {
                return@withContext Result.Skipped
            }
            val folder = DocumentFile.fromTreeUri(context, Uri.parse(uri))
            if (folder == null || !folder.canWrite()) return@withContext Result.Failed("Can't write to the backup folder. Pick it again in Settings.")
            try {
                folder.findFile(TEMP_NAME)?.delete()
                val temp = folder.createFile("application/json", TEMP_NAME)
                    ?: return@withContext Result.Failed("Couldn't create a file in the backup folder.")
                val summary = context.contentResolver.openOutputStream(temp.uri, "w")!!.use { Backup.export(repo, it) }
                val current = folder.findFile(FILE_NAME)
                val previous = folder.findFile(PREVIOUS_NAME)
                if (current != null) {
                    previous?.delete()
                    if (!current.renameTo(PREVIOUS_NAME)) current.delete()
                }
                if (!temp.renameTo(FILE_NAME)) {
                    // Some providers can't rename; the temp file is still a complete backup.
                }
                repo.prefs.setLastBackupAt(System.currentTimeMillis())
                Result.Done(summary)
            } catch (e: Exception) {
                Result.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    companion object {
        const val FILE_NAME = "Fieldmark backup.json"
        const val PREVIOUS_NAME = "Fieldmark backup (previous).json"
        private const val TEMP_NAME = "Fieldmark backup (in progress).json"
    }
}
