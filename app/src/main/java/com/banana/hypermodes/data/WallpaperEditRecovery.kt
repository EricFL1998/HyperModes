package com.banana.hypermodes.data

import android.content.Context
import android.util.AtomicFile
import com.banana.hypermodes.utils.HyperLog
import java.io.File
import java.io.FileNotFoundException

/** Tracks which baseline must be restored if the screen or app disappears during an edit. */
internal class WallpaperEditRecovery(private val file: File) {
    private val journal = AtomicFile(file)
    private var activeId: String? = null
    private var restoring = false

    fun hasPending(): Boolean = activeId != null || restoring || journalExists()

    fun begin(id: String): Boolean {
        if (hasPending() || !WallpaperSnapshotFiles.isSnapshotId(id)) return false
        return try {
            val stream = journal.startWrite()
            try {
                stream.write(id.toByteArray(Charsets.UTF_8))
                journal.finishWrite(stream)
            } catch (e: Exception) {
                journal.failWrite(stream)
                throw e
            }
            // AtomicFile logs rename failures internally. Verify the committed value before staging.
            if (pendingId() != id) return false
            activeId = id
            true
        } catch (e: Exception) {
            HyperLog.e(TAG, "Could not record wallpaper edit", e)
            false
        }
    }

    fun owns(id: String): Boolean = activeId == id

    fun release(id: String) {
        if (owns(id)) activeId = null
    }

    fun keepChanges(id: String): Boolean {
        if (!owns(id)) return false
        activeId = null
        journal.delete()
        return !journalExists()
    }

    /** Returns false if a live editor owns the session or restoration is already in flight. */
    fun recover(restore: (String, (Boolean) -> Unit) -> Unit, onDone: (Boolean) -> Unit): Boolean {
        if (activeId != null || restoring) return false
        if (!journalExists()) {
            onDone(true)
            return true
        }
        val id = pendingId()
        if (id == null) {
            onDone(false)
            return true
        }
        restoring = true
        restore(id) { restored ->
            if (restored) journal.delete()
            restoring = false
            onDone(restored && !journalExists())
        }
        return true
    }

    internal fun pendingId(): String? = try {
        journal.readFully().toString(Charsets.UTF_8).takeIf(WallpaperSnapshotFiles::isSnapshotId)
    } catch (_: FileNotFoundException) {
        null
    } catch (e: Exception) {
        HyperLog.e(TAG, "Could not read wallpaper edit", e)
        null
    }

    private fun journalExists(): Boolean =
        file.exists() || File(file.path + ".bak").exists()

    companion object {
        private const val TAG = "WallpaperEditRecovery"
        private var instance: WallpaperEditRecovery? = null

        // All app bridge callbacks and lifecycle calls are on the main thread.
        fun get(context: Context): WallpaperEditRecovery =
            instance ?: WallpaperEditRecovery(File(context.noBackupFilesDir, "wallpaper-edit"))
                .also { instance = it }
    }
}
