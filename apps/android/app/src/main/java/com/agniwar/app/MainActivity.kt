package com.agniwar.app

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.browser.customtabs.CustomTabsIntent

/**
 * Lightweight native Android launcher for Agniwar.
 *
 * The transfer engine remains the existing browser WebRTC implementation.
 * Opening it in the system browser (Chrome when available) preserves the
 * full Chromium file picker, WebRTC and download behavior instead of
 * embedding a restricted WebView.
 */
class MainActivity : Activity() {
    private val transferUrl = "https://www.agniwar.com/transfer?source=android"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openAgniwar()
    }

    private fun openAgniwar() {
        try {
            val customTabsIntent = CustomTabsIntent.Builder()
                .setShowTitle(false)
                .setUrlBarHidingEnabled(true)
                .build()
            customTabsIntent.launchUrl(this, Uri.parse(transferUrl))
        } catch (_: ActivityNotFoundException) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(transferUrl)))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, R.string.browser_required, Toast.LENGTH_LONG).show()
            }
        }
        finish()
    }
}
