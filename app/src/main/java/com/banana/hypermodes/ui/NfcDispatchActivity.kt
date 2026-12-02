package com.banana.hypermodes.ui

import android.app.Activity
import android.content.Intent
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.BadParcelableException
import android.os.Bundle
import com.banana.hypermodes.protocol.Protocol

/** Receives NFC dispatch through the manifest's system-only permission. */
class NfcDispatchActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            if (intent.action != NfcAdapter.ACTION_TAG_DISCOVERED) return
            val tag = intent.getParcelableExtra(NfcAdapter.EXTRA_TAG, Tag::class.java) ?: return
            val tagId = tag.id?.joinToString("") { "%02x".format(it) }.orEmpty()
            val event = Intent(Protocol.ACTION_NFC_TAG).putExtra(Protocol.EXTRA_NFC_TAG_ID, tagId)
            sendBroadcast(Intent(event).setPackage(packageName))
            sendBroadcast(Intent(event).setPackage(Protocol.FRAMEWORK_PACKAGE))
        } catch (_: BadParcelableException) {
            // Ignore malformed tag payloads.
        } finally {
            finish()
        }
    }
}
