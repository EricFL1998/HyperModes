package com.banana.hypermodes.data

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import android.provider.Settings
import android.util.AtomicFile
import android.util.Log
import com.banana.hypermodes.protocol.Protocol
import com.banana.hypermodes.systemserver.config.ConfigParser
import com.banana.hypermodes.utils.HyperLog
import java.io.File
import java.util.UUID

/**
 * Ask the system_server bridge to capture the current lock-screen style JSON +
 * wallpaper bytes. system_server returns JPEG-compressed wallpaper bytes (writing
 * into the app's external dir from another process is blocked by scoped storage),
 * and the App persists them into its own files dir. Used after the user edits
 * wallpaper in the official ThemeManager UI, so HyperModes can store the set.
 *
 * onResult runs on the main thread exactly once; null means the bridge is
 * unavailable (module disabled or an older build).
 */
object WallpaperSnapshotBridge {

    internal data class EditBaseline(val id: String, val preview: WallpaperSet)

    private fun previewDir(context: Context): File =
        File(File(context.filesDir, "wallpapers"), "preview")

    /**
     * 同步读取上次缓存的系统壁纸预览（无跨进程等待），
     * 用于详情页进入时立即显示，随后再后台刷新。
     */
    fun readCachedCurrent(context: Context): WallpaperSet? {
        val dir = previewDir(context)
        val lockFile = File(dir, "lock_wallpaper.jpg")
        val desktopFile = File(dir, "desktop_wallpaper.jpg")
        val lockJsonFile = File(dir, "lockscreen.json")
        val templateEditorFile = File(dir, "template_editor.json")
        val subjectMaskFile = File(dir, "subject_mask.png")
        val lockEffectFile = File(dir, "effect_type_2.txt")
        val desktopEffectFile = File(dir, "effect_type_1.txt")
        if (!lockFile.exists() && !desktopFile.exists()) return null
        // system_server 侧预览目录（captureCurrent 时会同步落盘一份）。App 无法直接 stat
        // /data/system，但预先填上该路径即可：恢复/预置编辑时 system_server 会自行校验
        // 存在性。否则 sysImagePath 为 null 会回退到 App 私有目录，uid 1000 读不到，
        // 导致壁纸图恢复被静默跳过（真实壁纸残留的根因之一）。
        val sysPreviewDir = File("/data/system/hypermodes_backup/modes/preview")
        return WallpaperSet(
            lock = if (lockFile.exists()) {
                WallpaperItem(
                    imagePath = lockFile.absolutePath,
                    sysImagePath = File(sysPreviewDir, "lock_wallpaper.jpg").absolutePath,
                    sysSubjectMaskPath = if (subjectMaskFile.exists()) {
                        File(sysPreviewDir, "subject_mask.png").absolutePath
                    } else null,
                    lockscreenJson = runCatching { lockJsonFile.takeIf { it.exists() }?.readText() }.getOrNull(),
                    templateEditorJson = runCatching {
                        templateEditorFile.takeIf { it.exists() }?.readText()
                    }.getOrNull(),
                    subjectMaskPath = subjectMaskFile.takeIf { it.exists() }?.absolutePath,
                    effectType = runCatching { lockEffectFile.readText().toIntOrNull() }.getOrNull(),
                    which = 2
                )
            } else null,
            desktop = if (desktopFile.exists()) {
                WallpaperItem(
                    imagePath = desktopFile.absolutePath,
                    sysImagePath = File(sysPreviewDir, "desktop_wallpaper.jpg").absolutePath,
                    effectType = runCatching { desktopEffectFile.readText().toIntOrNull() }.getOrNull(),
                    which = 1
                )
            } else null
        )
    }

    /**
     * Capture the current lock-screen style JSON + wallpaper files into a shared
     * preview dir (never overwrites a mode's saved wallpaper). Used when entering
     * the detail page so unconfigured previews show the real system wallpaper
     * and lock-screen style.
     */
    fun captureCurrent(context: Context, onResult: (WallpaperSet?) -> Unit) {
        captureInternal(context, modeId = "preview", previewOnly = true, onResult = onResult)
    }

    /** Capture into a mode-specific dir; used after the user edits wallpaper in
     *  the official UI so the resulting set can be stored in the mode. */
    fun capture(context: Context, modeId: String, onResult: (WallpaperSet?) -> Unit) {
        val snapshotId = "snapshot-${UUID.randomUUID()}"
        HyperLog.i("WallpaperSnapshotBridge", "capture mode=$modeId snapshot=$snapshotId")
        captureInternal(context, modeId = snapshotId, previewOnly = false, onResult = onResult)
    }

    /** A fresh snapshot plus a durable, system-owned rollback baseline. */
    internal fun captureForEdit(context: Context, onResult: (EditBaseline?) -> Unit) {
        val id = "snapshot-${UUID.randomUUID()}"
        captureInternal(context, id, previewOnly = false, editBaseline = true) { snapshot ->
            onResult(snapshot?.let { EditBaseline(id, it) })
        }
    }

    internal fun restoreEdit(context: Context, id: String, onDone: (Boolean) -> Unit) {
        val handler = Handler(Looper.getMainLooper())
        var delivered = false
        fun deliver(result: Boolean) {
            if (delivered) return
            delivered = true
            onDone(result)
        }
        val timeout = Runnable { deliver(false) }
        val receiver = object : ResultReceiver(handler) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                handler.removeCallbacks(timeout)
                deliver(resultCode == 0)
            }
        }
        handler.postDelayed(timeout, 20000)
        try {
            context.sendBroadcast(Intent(Protocol.ACTION_RESTORE_WALLPAPER_EDIT).apply {
                setPackage(Protocol.FRAMEWORK_PACKAGE)
                putExtra(Protocol.EXTRA_MODE_ID, id)
                putExtra(Protocol.EXTRA_RESULT_RECEIVER, receiver)
            })
        } catch (e: Exception) {
            handler.removeCallbacks(timeout)
            Log.w("WallpaperSnapshotBridge", "Could not request wallpaper recovery", e)
            handler.post { deliver(false) }
        }
    }

    /** Called only while there is no editing or recovery session. Recent captures are retained. */
    internal fun pruneOrphans(context: Context) {
        if (WallpaperEditRecovery.get(context).hasPending()) return
        val appContext = context.applicationContext
        val receiver = object : ResultReceiver(Handler(Looper.getMainLooper())) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                if (resultCode != 0 || WallpaperEditRecovery.get(appContext).hasPending()) return
                val systemReferences = resultData?.getStringArrayList(Protocol.EXTRA_WALLPAPER_KEEP_PATHS) ?: return
                Thread({
                    runCatching {
                        val config = Settings.Global.getString(appContext.contentResolver, ModeStore.CONFIG_KEY)
                            ?: return@runCatching
                        ConfigParser.parseConfig(config)
                        WallpaperSnapshotFiles.prune(
                            File(appContext.filesDir, "wallpapers"), systemReferences + config
                        )
                    }.onFailure { Log.w("WallpaperSnapshotBridge", "Could not prune app wallpapers", it) }
                }, "wallpaper-snapshot-cleanup").start()
            }
        }
        runCatching {
            appContext.sendBroadcast(Intent(Protocol.ACTION_PRUNE_WALLPAPER_SNAPSHOTS).apply {
                setPackage(Protocol.FRAMEWORK_PACKAGE)
                putExtra(Protocol.EXTRA_RESULT_RECEIVER, receiver)
            })
        }.onFailure { Log.w("WallpaperSnapshotBridge", "Could not request wallpaper cleanup", it) }
    }

    /**
     * 打开官方编辑器前，把模式已保存的单个子项（锁屏/桌面）预置到系统，
     * 让编辑器从保存的样式开始编辑而不是当前系统样式。
     *
     * @param item 模式已保存的 WallpaperItem（lock 或 desktop）
     * @param onDone 预置完成后回调（主线程）；成功返回 true，超时返回 false。
     */
    private fun prepareEdit(context: Context, item: WallpaperItem, editId: String?, onDone: (Boolean) -> Unit) {
        HyperLog.i("WallpaperSnapshotBridge", "prepareEdit: which=${item.which} imagePath=${item.imagePath} sysImagePath=${item.sysImagePath}")
        val handler = Handler(Looper.getMainLooper())
        var delivered = false
        fun deliver(result: Boolean) {
            if (delivered) return
            delivered = true
            onDone(result)
        }
        val timeout = Runnable {
            Log.w("WallpaperSnapshotBridge", "prepareEdit timeout: which=${item.which}")
            deliver(false)
        }
        val receiver = object : ResultReceiver(handler) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                if (delivered) return
                handler.removeCallbacks(timeout)
                HyperLog.i("WallpaperSnapshotBridge", "prepareEdit result: which=${item.which} resultCode=$resultCode")
                deliver(resultCode == 0)
            }
        }
        handler.postDelayed(timeout, 10000)
        try {
            context.sendBroadcast(
                Intent(Protocol.ACTION_PREPARE_WALLPAPER_EDIT).apply {
                    setPackage(Protocol.FRAMEWORK_PACKAGE)
                    putExtra(Protocol.EXTRA_RESULT_RECEIVER, receiver)
                    if (editId != null) putExtra(Protocol.EXTRA_MODE_ID, editId)
                    putExtra(Protocol.EXTRA_WHICH, item.which)
                    when (item.which) {
                        2 -> putExtra(Protocol.EXTRA_LOCK_IMAGE_PATH, item.imagePath)
                        else -> putExtra(Protocol.EXTRA_DESKTOP_IMAGE_PATH, item.imagePath)
                    }
                    putExtra(
                        if (item.which == 2) Protocol.EXTRA_LOCK_SYS_IMAGE_PATH
                        else Protocol.EXTRA_DESKTOP_SYS_IMAGE_PATH,
                        item.sysImagePath
                    )
                    putExtra(Protocol.EXTRA_SUBJECT_MASK_SYS_PATH, item.sysSubjectMaskPath)
                    putExtra(Protocol.EXTRA_LOCKSCREEN_JSON, item.lockscreenJson)
                    putExtra(Protocol.EXTRA_TEMPLATE_EDITOR_JSON, item.templateEditorJson)
                    item.scrollEnabled?.let {
                        putExtra(Protocol.EXTRA_DESKTOP_SCROLL_ENABLED, it)
                    }
                    item.effectType?.let {
                        putExtra(
                            if (item.which == 2) Protocol.EXTRA_LOCK_WALLPAPER_EFFECT_TYPE
                            else Protocol.EXTRA_WALLPAPER_EFFECT_TYPE,
                            it
                        )
                    }
                }
            )
        } catch (e: Exception) {
            handler.removeCallbacks(timeout)
            Log.w("WallpaperSnapshotBridge", "Could not send prepareEdit request", e)
            handler.post { deliver(false) }
        }
    }

    private fun captureInternal(
        context: Context,
        modeId: String,
        previewOnly: Boolean,
        editBaseline: Boolean = false,
        onResult: (WallpaperSet?) -> Unit
    ) {
        HyperLog.i("WallpaperSnapshotBridge", "captureInternal: modeId=$modeId previewOnly=$previewOnly")
        val handler = Handler(Looper.getMainLooper())
        var delivered = false
        fun deliver(result: WallpaperSet?) {
            if (delivered) return
            delivered = true
            onResult(result)
        }
        val timeout = Runnable { deliver(null) }
        // 解码压缩壁纸 + 跨进程回传需要时间，放宽到 5s
        handler.postDelayed(timeout, if (editBaseline) 15000 else 5000)

        val receiver = object : ResultReceiver(handler) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                if (delivered) return
                handler.removeCallbacks(timeout)
                val result = if (resultCode == 0 &&
                    (!editBaseline || resultData?.getBoolean(Protocol.EXTRA_EDIT_BASELINE) == true)
                ) {
                    try {
                        parse(context, resultData, modeId, previewOnly)
                    } catch (e: Exception) {
                        Log.w("WallpaperSnapshotBridge", "Could not read wallpaper snapshot", e)
                        null
                    }
                } else null
                deliver(result)
            }
        }
        try {
            context.sendBroadcast(
                Intent(Protocol.ACTION_CAPTURE_WALLPAPER_SNAPSHOT).apply {
                    setPackage(Protocol.FRAMEWORK_PACKAGE)
                    putExtra(Protocol.EXTRA_MODE_ID, modeId)
                    putExtra(Protocol.EXTRA_PREVIEW_ONLY, previewOnly)
                    if (editBaseline) putExtra(Protocol.EXTRA_EDIT_BASELINE, true)
                    putExtra(Protocol.EXTRA_RESULT_RECEIVER, receiver)
                }
            )
        } catch (e: Exception) {
            handler.removeCallbacks(timeout)
            Log.w("WallpaperSnapshotBridge", "Could not send capture request", e)
            handler.post { deliver(null) }
        }
    }

    private fun parse(
        context: Context,
        data: Bundle?,
        modeId: String,
        previewOnly: Boolean
    ): WallpaperSet? {
        if (data == null) return null
        HyperLog.i("WallpaperSnapshotBridge", "parse: modeId=" + modeId + " previewOnly=" + previewOnly +
            " keys=" + data.keySet().joinToString(","))
        if (previewOnly) {
            // containsKey 区分"桥显式返回 null"（当前系统已无该样式，要清掉旧缓存，
            // 否则 readCachedCurrent 会把旧样式当成系统当前复活）与
            // "旧版桥不返回该键"（保持原样，兼容旧模块）。
            if (data.containsKey(Protocol.EXTRA_LOCKSCREEN_JSON)) {
                cacheLockscreenJson(context, data.getString(Protocol.EXTRA_LOCKSCREEN_JSON))
            }
            if (data.containsKey(Protocol.EXTRA_TEMPLATE_EDITOR_JSON)) {
                cacheTemplateEditorJson(context, data.getString(Protocol.EXTRA_TEMPLATE_EDITOR_JSON))
            }
            // 当前样式不带景深蒙版时同步删掉旧蒙版缓存，避免旧蒙版被当成当前景深。
            if (!data.containsKey(Protocol.EXTRA_SUBJECT_MASK_SYS_PATH)) {
                File(previewDir(context), "subject_mask.png").delete()
            }
            cacheEffectType(
                context,
                data.getInt(Protocol.EXTRA_LOCK_WALLPAPER_EFFECT_TYPE, -1).takeIf { it != -1 },
                data.getInt(Protocol.EXTRA_WALLPAPER_EFFECT_TYPE, -1).takeIf { it != -1 }
            )
        }
        val lockBytes = data.getByteArray(Protocol.EXTRA_LOCK_IMAGE_BYTES)
        val desktopBytes = data.getByteArray(Protocol.EXTRA_DESKTOP_IMAGE_BYTES)
        val subjectMaskBytes = data.getByteArray(Protocol.EXTRA_SUBJECT_MASK_BYTES)
        val subjectMaskPath = persistWallpaper(
            context,
            subjectMaskBytes,
            null,
            "subject_mask.png",
            modeId,
            previewOnly
        )
        val lockImage = persistWallpaper(
            context,
            lockBytes,
            data.getString(Protocol.EXTRA_LOCK_IMAGE_PATH),
            "lock_wallpaper.jpg",
            modeId,
            previewOnly
        )
        val desktopImage = persistWallpaper(
            context,
            desktopBytes,
            data.getString(Protocol.EXTRA_DESKTOP_IMAGE_PATH),
            "desktop_wallpaper.jpg",
            modeId,
            previewOnly
        )
        val lockJson = data.getString(Protocol.EXTRA_LOCKSCREEN_JSON)
        val lockSystemPath = data.getString(Protocol.EXTRA_LOCK_SYS_IMAGE_PATH)
        val desktopSystemPath = data.getString(Protocol.EXTRA_DESKTOP_SYS_IMAGE_PATH)
        HyperLog.i("WallpaperSnapshotBridge", "parse result: lockBytes=" + (lockBytes?.size) +
            " desktopBytes=" + (desktopBytes?.size) +
            " maskBytes=" + (subjectMaskBytes?.size) +
            " lockImage=" + lockImage + " desktopImage=" + desktopImage +
            " hasJson=" + (lockJson != null))
        val result = WallpaperSet(
            lock = if (lockImage != null || lockSystemPath != null || lockJson != null) {
                WallpaperItem(
                    imagePath = lockImage,
                    sysImagePath = lockSystemPath,
                    sysSubjectMaskPath = data.getString(Protocol.EXTRA_SUBJECT_MASK_SYS_PATH),
                    lockscreenJson = lockJson,
                    templateEditorJson = data.getString(Protocol.EXTRA_TEMPLATE_EDITOR_JSON),
                    subjectMaskPath = subjectMaskPath,
                    effectType = if (data.containsKey(Protocol.EXTRA_LOCK_WALLPAPER_EFFECT_TYPE)) {
                        data.getInt(Protocol.EXTRA_LOCK_WALLPAPER_EFFECT_TYPE)
                    } else null,
                    which = 2
                )
            } else null,
            desktop = if (desktopImage != null || desktopSystemPath != null) {
                WallpaperItem(
                    imagePath = desktopImage,
                    sysImagePath = desktopSystemPath,
                    scrollEnabled = if (data.containsKey(Protocol.EXTRA_DESKTOP_SCROLL_ENABLED)) {
                        data.getBoolean(Protocol.EXTRA_DESKTOP_SCROLL_ENABLED)
                    } else null,
                    effectType = if (data.containsKey(Protocol.EXTRA_WALLPAPER_EFFECT_TYPE)) {
                        data.getInt(Protocol.EXTRA_WALLPAPER_EFFECT_TYPE)
                    } else null,
                    which = 1
                )
            } else null
        )
        return result.takeIf { it.hasAny }
    }

    /**
     * 编辑前预置锁屏 + 桌面两侧。官方编辑器打开时会同时读取两侧壁纸；
     * 只预置编辑侧会导致另一侧被重置为默认壁纸。
     *
     * @param which 用户要编辑的一侧：1 桌面 / 2 锁屏
     * @param set 包含当前系统两侧状态 + 编辑侧已保存配置的 WallpaperSet
     */
    fun prepareEditSet(
        context: Context,
        set: WallpaperSet,
        which: Int,
        editId: String? = null,
        onDone: (Boolean) -> Unit
    ) {
        HyperLog.i("WallpaperSnapshotBridge", "prepareEditSet: which=$which")
        val editedItem = if (which == 2) set.lock else set.desktop
        val otherItem = if (which == 2) set.desktop else set.lock
        val items = listOfNotNull(editedItem, otherItem)
        if (items.isEmpty()) {
            Handler(Looper.getMainLooper()).post { onDone(false) }
            return
        }
        var remaining = items.size
        var failed = false
        val checkDone = { ok: Boolean ->
            if (!ok) failed = true
            remaining--
            if (remaining == 0) {
                HyperLog.i("WallpaperSnapshotBridge", "prepareEditSet done: success=${!failed}")
                onDone(!failed)
            }
        }
        // 另一侧即使未保存也要预置为当前系统值，防止编辑器把它重置为默认。
        items.forEach { prepareEdit(context, it, editId, checkDone) }
    }

    /** preview 模式缓存壁纸特效类型，供 readCachedCurrent 立即使用。 */
    private fun cacheEffectType(
        context: Context,
        lockEffectType: Int?,
        desktopEffectType: Int?
    ) {
        runCatching {
            val dir = previewDir(context)
            dir.mkdirs()
            lockEffectType?.let { File(dir, "effect_type_2.txt").writeText(it.toString()) }
            desktopEffectType?.let { File(dir, "effect_type_1.txt").writeText(it.toString()) }
        }
    }

    /** 优先用 system_server 返回的 JPEG 字节写入 App 自己的 files 目录；
     *  无字节时回退使用快照路径（旧版/兼容）。 */
    private fun persistWallpaper(
        context: Context,
        bytes: ByteArray?,
        fallbackPath: String?,
        fileName: String,
        modeId: String,
        previewOnly: Boolean
    ): String? {
        if (bytes != null && bytes.isNotEmpty()) {
            return runCatching {
                // 按 modeId 分目录：preview 走共享预览目录，模式保存走各自目录，
                // 避免不同模式的壁纸文件互相覆盖（加载时 imagePath 指向各自文件）。
                val dir = File(
                    File(context.filesDir, "wallpapers"),
                    if (previewOnly) "preview" else modeId
                )
                dir.mkdirs()
                val file = File(dir, fileName)
                val atomicFile = AtomicFile(file)
                val stream = atomicFile.startWrite()
                try {
                    stream.write(bytes)
                    atomicFile.finishWrite(stream)
                } catch (e: Exception) {
                    atomicFile.failWrite(stream)
                    throw e
                }
                file.absolutePath
            }.getOrNull() ?: fallbackPath
        }
        return fallbackPath
    }

    /** preview 模式额外缓存锁屏 JSON，供 readCachedCurrent 立即恢复样式；
     *  新快照显式无锁屏样式时删除旧缓存，避免旧样式被当成系统当前。 */
    private fun cacheLockscreenJson(context: Context, json: String?) {
        val file = File(previewDir(context), "lockscreen.json")
        if (json.isNullOrEmpty()) {
            file.delete()
            return
        }
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(json)
        }
    }

    /** preview 模式额外缓存完整 template_editor JSON（官方完整锁屏模板需要）。 */
    private fun cacheTemplateEditorJson(context: Context, json: String?) {
        val file = File(previewDir(context), "template_editor.json")
        if (json.isNullOrEmpty()) {
            file.delete()
            return
        }
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(json)
        }
    }
}
