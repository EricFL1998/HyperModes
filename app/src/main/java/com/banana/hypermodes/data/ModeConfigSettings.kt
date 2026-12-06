package com.banana.hypermodes.data

import com.banana.hypermodes.protocol.Protocol
import android.content.Context
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.core.net.toUri
import com.banana.hypermodes.systemserver.config.ConfigParser
import com.banana.hypermodes.systemserver.config.FullConfig
import java.security.MessageDigest

enum class ModeConfigWriteResult { WRITTEN, CONFLICT, FAILED }

internal object ModeConfigSettings {
    const val KEY = "pixel_routines_full_config"
    const val METHOD = "${Protocol.MODULE_PACKAGE}.COMPARE_AND_SET_MODE_CONFIG"
    const val WATCH_SET_MODE_METHOD = "${Protocol.MODULE_PACKAGE}.WATCH_SET_MODE"
    private const val EXPECTED = "expected"
    private const val REPLACEMENT = "replacement"
    private const val RESULT = "result"
    private const val TAG = "ModeConfigSettings"
    private const val MAX_ATTEMPTS = 4
    private val uri by lazy { "content://settings".toUri() }

    fun read(context: Context): String? = Settings.Global.getString(context.contentResolver, KEY)

    fun update(context: Context, transform: (String?) -> String?): Boolean =
        update({ read(context) }, { expected, replacement ->
            compareAndSet(context, expected, replacement)
        }, transform)

    fun updateConfig(context: Context, transform: (FullConfig) -> FullConfig?): Boolean =
        update(context) { raw ->
            val config = raw?.let(ConfigParser::parseConfig) ?: return@update null
            val updated = transform(config) ?: return@update null
            if (updated == config) raw else ConfigParser.serializeConfig(updated)
        }

    fun clear(context: Context): Boolean = repeatOnConflict {
        val current = read(context)
        if (current == null) ModeConfigWriteResult.WRITTEN else compareAndSet(context, current, null)
    }

    fun update(
        read: () -> String?,
        compareAndSet: (String?, String) -> ModeConfigWriteResult,
        transform: (String?) -> String?
    ): Boolean = repeatOnConflict {
        val expected = read()
        val updated = transform(expected) ?: return@repeatOnConflict ModeConfigWriteResult.FAILED
        compareAndSet(expected, updated)
    }

    private fun repeatOnConflict(commit: () -> ModeConfigWriteResult): Boolean {
        repeat(MAX_ATTEMPTS) {
            when (commit()) {
                ModeConfigWriteResult.WRITTEN -> return true
                ModeConfigWriteResult.CONFLICT -> Unit
                ModeConfigWriteResult.FAILED -> return false
            }
        }
        return false
    }

    fun compareAndSet(context: Context, expected: String?, replacement: String?): ModeConfigWriteResult {
        val request = Bundle().apply {
            putByteArray(EXPECTED, fingerprint(expected))
            putString(REPLACEMENT, replacement)
        }
        return try {
            val response = context.contentResolver.call(uri, METHOD, null, request)
            when (response?.getString(RESULT)) {
                ModeConfigWriteResult.WRITTEN.name -> ModeConfigWriteResult.WRITTEN
                ModeConfigWriteResult.CONFLICT.name -> ModeConfigWriteResult.CONFLICT
                else -> ModeConfigWriteResult.FAILED
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Unable to commit mode config", e)
            ModeConfigWriteResult.FAILED
        }
    }

    /** Runs on the SettingsProvider side while holding its mutation lock. */
    fun handleRequest(context: Context, request: Bundle?): Bundle {
        if (request == null || !request.containsKey(EXPECTED) || !request.containsKey(REPLACEMENT)) {
            return result(ModeConfigWriteResult.FAILED)
        }
        val current = read(context)
        if (!fingerprint(current).contentEquals(request.getByteArray(EXPECTED))) {
            return result(ModeConfigWriteResult.CONFLICT)
        }
        val updated = try {
            request.getString(REPLACEMENT)?.let {
                ConfigParser.prepareCommit(current, it, System.currentTimeMillis())
            }
        } catch (_: IllegalArgumentException) {
            return result(ModeConfigWriteResult.FAILED)
        } catch (_: ArithmeticException) {
            return result(ModeConfigWriteResult.FAILED)
        }
        val committed = current == updated || (
            Settings.Global.putString(context.contentResolver, KEY, updated) && read(context) == updated
        )
        return result(if (committed) ModeConfigWriteResult.WRITTEN else ModeConfigWriteResult.FAILED)
    }

    /** Runs on the SettingsProvider side while holding its mutation lock. */
    fun handleWatchSetMode(context: Context, modeId: String?, extras: Bundle?): Bundle? {
        if (modeId.isNullOrBlank() || extras == null || !extras.containsKey("active")) return null
        val active = extras.getBoolean("active")
        val issuedAt = extras.getLong("issued_at")
        val current = read(context) ?: return Bundle().apply { putBoolean("applied", false) }
        val parsed = try {
            ConfigParser.parseConfig(current)
        } catch (_: Exception) {
            return Bundle().apply { putBoolean("applied", false) }
        }
        val now = System.currentTimeMillis()
        val updatedConfig = com.banana.hypermodes.bridge.ModeControlBridge.applyWatchModeConfig(
            parsed, modeId, active, issuedAt, now
        ) ?: return Bundle().apply { putBoolean("applied", false) }
        if (updatedConfig == parsed) {
            return Bundle().apply { putBoolean("applied", true) }
        }
        val replacement = ConfigParser.serializeConfig(updatedConfig)
        val committed = try {
            val prepared = ConfigParser.prepareCommit(current, replacement, now)
            current == prepared || (
                Settings.Global.putString(context.contentResolver, KEY, prepared) && read(context) == prepared
            )
        } catch (_: Exception) {
            false
        }
        return Bundle().apply { putBoolean("applied", committed) }
    }

    private fun result(result: ModeConfigWriteResult): Bundle =
        Bundle().apply { putString(RESULT, result.name) }

    private fun fingerprint(raw: String?): ByteArray? = raw?.let {
        MessageDigest.getInstance("SHA-256").digest(it.toByteArray(Charsets.UTF_8))
    }
}
