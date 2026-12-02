package com.banana.hypermodes.data

import android.annotation.SuppressLint
import java.io.File
import java.util.concurrent.TimeUnit

internal object WallpaperSnapshotFiles {
    private val snapshotId = Regex(
        "snapshot-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"
    )
    private val legacyId = Regex("mode|dnd|bedtime|driving|custom_[0-9]+")
    private val ownedNames = setOf(
        "lock_wallpaper.jpg", "desktop_wallpaper.jpg", "subject_mask.png",
        "lockscreen.json", "template_editor.json", "effect_type_1.txt", "effect_type_2.txt",
        "edit-baseline.json", "edit-subject-mask", "edit-closed", "edit-restored"
    )

    fun isSnapshotId(id: String): Boolean = snapshotId.matches(id)
    fun isModeDirectory(id: String): Boolean = isSnapshotId(id) || legacyId.matches(id)

    fun cutoffTime(): Long = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)

    @SuppressLint("SdCardPath") // Compare the two spellings found in previously saved Settings data.
    private fun pathAliases(path: String): List<String> = when {
        path.startsWith("/data/user/0/") ->
            listOf(path, path.replaceFirst("/data/user/0/", "/data/data/"))
        path.startsWith("/data/data/") ->
            listOf(path, path.replaceFirst("/data/data/", "/data/user/0/"))
        else -> listOf(path)
    }

    /** Send only the paths needed for cleanup back across the bridge, without Settings contents. */
    fun ownedReferences(root: File, references: List<String>): ArrayList<String> {
        val paths = linkedSetOf<String>()
        val texts = references.map { it.replace("\\/", "/") }
        for (path in pathAliases(root.absolutePath)) {
            val entry = Regex("${Regex.escape(path)}/([^/\\s\"\\\\]+)(/?)")
            for (source in texts) {
                for (match in entry.findAll(source)) {
                    val (name, slash) = match.destructured
                    if ((slash == "/" && isModeDirectory(name)) || (slash.isEmpty() && name in ownedNames)) {
                        paths.add(match.value)
                    }
                }
            }
        }
        return ArrayList(paths)
    }

    /**
     * Prune only old known files from the two dedicated snapshot roots. Keep an entire snapshot
     * when any path in it is referenced. The preview directory and unknown layouts are excluded.
     */
    fun prune(root: File, references: List<String>, olderThan: Long = cutoffTime()) {
        if (java.nio.file.Files.isSymbolicLink(root.toPath())) return
        val canonicalRoot = root.canonicalFile
        val children = canonicalRoot.listFiles() ?: return
        val normalized = references.map { it.replace("\\/", "/") }
        fun referenced(file: File, directory: Boolean = false): Boolean {
            val rawPath = File(root, file.relativeTo(canonicalRoot).path).absolutePath
            val paths = listOf(rawPath, file.absolutePath).flatMap(::pathAliases)
            return paths.any { path ->
                val reference = if (directory) "$path/" else path
                normalized.any { reference in it }
            }
        }
        fun isOld(file: File): Boolean = file.lastModified() in 1 until olderThan
        fun deleteOwned(file: File) {
            val name = file.name.removeSuffix(".new").removeSuffix(".bak")
            if (name in ownedNames && file.canonicalFile == file && file.isFile && isOld(file)) {
                file.delete()
            }
        }
        for (child in children) {
            if (child.canonicalFile != child) continue
            if (!child.isDirectory) {
                if (!referenced(child)) deleteOwned(child)
                continue
            }
            if (!isModeDirectory(child.name)) continue
            if (!isOld(child) || referenced(child, directory = true)) continue
            val contents = child.listFiles() ?: continue
            contents.forEach(::deleteOwned)
            if (child.list()?.isEmpty() == true) child.delete()
        }
    }
}
