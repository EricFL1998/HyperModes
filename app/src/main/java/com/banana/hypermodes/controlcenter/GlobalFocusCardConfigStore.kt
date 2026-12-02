package com.banana.hypermodes.controlcenter

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import com.banana.hypermodes.data.ModeConfigSettings
import com.banana.hypermodes.data.ModeConfigWriteResult

class GlobalFocusCardConfigStore(
    context: Context,
    private val handler: Handler = Handler(Looper.getMainLooper())
) : ObservableFocusCardConfigStore {
    private val context: Context = context

    override fun read(): String? =
        ModeConfigSettings.read(context)

    override fun compareAndSet(expected: String?, json: String): ModeConfigWriteResult =
        ModeConfigSettings.compareAndSet(context, expected, json)

    override fun observe(onChanged: () -> Unit): AutoCloseable {
        val observer = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                onChanged()
            }
        }
        context.contentResolver.registerContentObserver(
            Settings.Global.getUriFor(ModeConfigSettings.KEY),
            false,
            observer
        )
        return AutoCloseableRegistration {
            context.contentResolver.unregisterContentObserver(observer)
        }
    }

    private class AutoCloseableRegistration(
        private val onClose: () -> Unit
    ) : AutoCloseable {
        private var closed = false

        override fun close() {
            if (closed) return
            closed = true
            onClose()
        }
    }
}
