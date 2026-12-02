package com.banana.hypermodes.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class WallpaperSnapshotFilesTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun `pruning preserves references caches recent captures and unknown files`() {
        val root = folder.newFolder("wallpapers")
        val referenced = asset(root, "custom_123")
        val orphan = asset(root, "snapshot-72a9a70c-7e26-4af5-9c7f-1fe9f226f05a")
        val cached = asset(root, "preview")
        val recent = asset(root, "snapshot-9c78b06a-720a-48a1-ad55-a42d855fc270")
        val flat = asset(root, "")
        val external = folder.newFile("user_photo.jpg")
        val unknown = File(orphan.parentFile, "user_photo.jpg").apply { writeText("user data") }
        val symlink = File(root, "bedtime")
        Files.createSymbolicLink(symlink.toPath(), external.toPath())
        listOf(referenced, orphan, cached, flat, unknown, referenced.parentFile, orphan.parentFile).forEach {
            assertTrue(it.setLastModified(1L))
        }

        WallpaperSnapshotFiles.prune(root, listOf(referenced.absolutePath), recent.lastModified())

        assertFalse(orphan.exists())
        assertFalse(flat.exists())
        listOf(referenced, cached, recent, external, unknown, symlink).forEach { assertTrue(it.exists()) }
    }

    @Test
    fun `backup references retain only app paths across data aliases`() {
        val root = File("/data/user/0/com.banana.hypermodes/files/wallpapers")
        val oldRoot = "/data/data/com.banana.hypermodes/files/wallpapers"
        val references = listOf(
            """{"source":"$oldRoot/custom_123/lock_wallpaper.jpg","subject":"/private/unrelated.png"}""",
            """{"path":"$oldRoot/desktop_wallpaper.jpg"}"""
        )
        assertEquals(
            listOf("$oldRoot/custom_123/", "$oldRoot/desktop_wallpaper.jpg"),
            WallpaperSnapshotFiles.ownedReferences(root, references)
        )
    }

    private fun asset(root: File, id: String): File =
        File(File(root, id), "lock_wallpaper.jpg").apply {
            parentFile!!.mkdirs()
            writeText("wallpaper")
        }
}
