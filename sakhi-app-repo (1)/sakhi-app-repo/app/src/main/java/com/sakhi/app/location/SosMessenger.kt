package com.sakhi.app.location

import android.content.Intent
import android.net.Uri

/**
 * Opens the phone's own SMS composer (or dialer) with content pre-filled.
 *
 * The app never sends an SMS itself, never asks for SEND_SMS and never dials
 * without the user pressing the call button in the dialer.
 */
object SosMessenger {

    /**
     * ACTION_SENDTO with an smsto: URI opens the default messaging app's composer.
     * The user still has to press Send there.
     */
    fun buildSmsIntent(message: String, recipients: List<String>): Intent? {
        val normalized = recipients.mapNotNull(::normalizeNumber).distinct()
        if (normalized.isEmpty()) return null
        val uri = Uri.parse("smsto:" + normalized.joinToString(","))
        return Intent(Intent.ACTION_SENDTO, uri).apply {
            putExtra("sms_body", message)
            putExtra(Intent.EXTRA_TEXT, message)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildDialIntent(number: String): Intent? {
        val normalized = normalizeNumber(number) ?: return null
        return Intent(Intent.ACTION_DIAL, Uri.parse("tel:$normalized")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun normalizeNumber(raw: String): String? {
        val cleaned = raw.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        return cleaned.takeIf { it.count(Char::isDigit) >= 1 }
    }
}
