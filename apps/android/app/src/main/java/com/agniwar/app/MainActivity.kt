package com.agniwar.app

import android.app.Activity
import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.JavascriptInterface
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.net.http.SslError
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import com.google.android.libraries.ads.mobile.sdk.MobileAds
import com.google.android.libraries.ads.mobile.sdk.banner.AdSize
import com.google.android.libraries.ads.mobile.sdk.banner.AdView
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAd
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAdRequest
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.google.android.libraries.ads.mobile.sdk.initialization.InitializationConfig
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID

class MainActivity : Activity() {
    private lateinit var webView: WebView
    private lateinit var bannerContainer: FrameLayout
    private lateinit var privacyOptionsButton: Button
    private var bannerAdView: AdView? = null
    private var consentInformation: ConsentInformation? = null
    private var adsInitializationStarted = false
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private val fileChooserRequestCode = 4107
    private val transferUrl = "https://www.agniwar.com/?source=android"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(245, 245, 244)
        window.navigationBarColor = android.graphics.Color.rgb(245, 245, 244)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
            View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        createLayout()
        configureWebView()
        if (savedInstanceState == null) webView.loadUrl(transferUrl)
        else webView.restoreState(savedInstanceState)
        requestConsentAndInitializeAds()
    }

    private fun createLayout() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(android.graphics.Color.WHITE)
        }
        webView = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        privacyOptionsButton = Button(this).apply {
            text = getString(R.string.agniwar_privacy_options)
            textSize = 12f
            isAllCaps = false
            visibility = View.GONE
            setOnClickListener {
                UserMessagingPlatform.showPrivacyOptionsForm(this@MainActivity) {
                    updatePrivacyOptionsVisibility()
                }
            }
        }
        bannerContainer = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(android.graphics.Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        root.addView(webView)
        root.addView(privacyOptionsButton)
        root.addView(bannerContainer)
        setContentView(root)
    }

    @Suppress("SetJavaScriptEnabled")
    private fun configureWebView() {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadsImagesAutomatically = true
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            allowFileAccess = false
            allowContentAccess = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            cacheMode = WebSettings.LOAD_DEFAULT
            mediaPlaybackRequiresUserGesture = true
            safeBrowsingEnabled = true
        }
        CookieManager.getInstance().setAcceptCookie(true)
        webView.addJavascriptInterface(BlobDownloadBridge(this), "AgniwarNative")

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return false
                val uri = request.url
                val host = uri.host?.lowercase().orEmpty()
                if ((uri.scheme == "https" || uri.scheme == "http") &&
                    (host == "agniwar.com" || host.endsWith(".agniwar.com"))) return false
                return openExternal(uri)
            }

            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                handler.cancel()
            }

            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                if (isTrustedAgniwarUrl(Uri.parse(url))) {
                    view.evaluateJavascript(BLOB_DOWNLOAD_BRIDGE_SCRIPT, null)
                }
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                super.onReceivedError(view, request, error)
                if (request.isForMainFrame && isTrustedAgniwarUrl(request.url)) {
                    Toast.makeText(this@MainActivity, R.string.agniwar_browser_required, Toast.LENGTH_LONG).show()
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView,
                callback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {
                filePathCallback?.onReceiveValue(null)
                filePathCallback = callback
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
                return try {
                    startActivityForResult(intent, fileChooserRequestCode)
                    true
                } catch (_: Exception) {
                    filePathCallback?.onReceiveValue(null)
                    filePathCallback = null
                    false
                }
            }
        }

        webView.setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            if (url.startsWith("https://") || url.startsWith("http://")) {
                try {
                    val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
                    val request = DownloadManager.Request(Uri.parse(url))
                        .setTitle(fileName)
                        .setDescription("Downloading from Agniwar")
                        .setMimeType(mimeType)
                        .addRequestHeader("User-Agent", userAgent)
                        .setNotificationVisibility(
                            DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                        )
                        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                    (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
                } catch (_: Exception) {
                    Toast.makeText(this, R.string.agniwar_download_failed, Toast.LENGTH_LONG).show()
                }
            }
        })
    }

    private fun openExternal(uri: Uri): Boolean {
        return try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
            true
        } catch (_: Exception) {
            true
        }
    }

    private fun isTrustedAgniwarUrl(uri: Uri): Boolean {
        val host = uri.host?.lowercase().orEmpty()
        return uri.scheme == "https" && (host == "agniwar.com" || host.endsWith(".agniwar.com"))
    }

    private fun requestConsentAndInitializeAds() {
        consentInformation = UserMessagingPlatform.getConsentInformation(this)
        val params = ConsentRequestParameters.Builder().build()
        consentInformation?.requestConsentInfoUpdate(
            this,
            params,
            {
                updatePrivacyOptionsVisibility()
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(this) {
                    updatePrivacyOptionsVisibility()
                    if (consentInformation?.canRequestAds() == true) initializeAdsOnce()
                }
                if (consentInformation?.canRequestAds() == true) initializeAdsOnce()
            },
            {
                updatePrivacyOptionsVisibility()
                if (consentInformation?.canRequestAds() == true) initializeAdsOnce()
            }
        )
    }

    private fun updatePrivacyOptionsVisibility() {
        val required = consentInformation?.privacyOptionsRequirementStatus ==
            ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
        runOnUiThread {
            privacyOptionsButton.visibility = if (required) View.VISIBLE else View.GONE
        }
    }

    private fun initializeAdsOnce() {
        if (adsInitializationStarted || isFinishing) return
        adsInitializationStarted = true
        Thread {
            MobileAds.initialize(
                this,
                InitializationConfig.Builder(ADMOB_APP_ID).build()
            ) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) loadTestBanner()
                }
            }
        }.start()
    }

    private fun loadTestBanner() {
        if (bannerAdView != null || isFinishing) return
        val adView = AdView(this)
        bannerAdView = adView
        val widthDp = (resources.displayMetrics.widthPixels /
            resources.displayMetrics.density).toInt().coerceAtLeast(320)
        val adSize = AdSize.getLargeAnchoredAdaptiveBannerAdSize(this, widthDp)
        val request = BannerAdRequest.Builder(BuildConfig.ADMOB_BANNER_AD_UNIT_ID, adSize).build()
        bannerContainer.addView(
            adView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER
            )
        )
        adView.loadAd(request, object : AdLoadCallback<BannerAd> {
            override fun onAdLoaded(ad: BannerAd) {
                if (!isFinishing && !isDestroyed) bannerContainer.visibility = View.VISIBLE
            }
            override fun onAdFailedToLoad(adError: LoadAdError) {
                bannerContainer.visibility = View.GONE
                android.util.Log.w(TAG, "Banner failed to load: $adError")
            }
        })
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != fileChooserRequestCode) return
        val callback = filePathCallback ?: return
        filePathCallback = null
        val results = when {
            resultCode != RESULT_OK -> null
            data?.clipData != null -> {
                val clip = data.clipData!!
                Array(clip.itemCount) { index -> clip.getItemAt(index).uri }
            }
            data?.data != null -> arrayOf(data.data!!)
            else -> null
        }
        callback.onReceiveValue(results)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        webView.saveState(outState)
        super.onSaveInstanceState(outState)
    }

    @Deprecated("Deprecated in Android API; retained for broad device compatibility.")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) webView.goBack()
        else super.onBackPressed()
    }

    override fun onDestroy() {
        filePathCallback?.onReceiveValue(null)
        filePathCallback = null
        bannerAdView?.destroy()
        bannerAdView = null
        if (::webView.isInitialized) {
            webView.removeJavascriptInterface("AgniwarNative")
            webView.stopLoading()
            webView.destroy()
        }
        super.onDestroy()
    }

    private class BlobDownloadBridge(private val activity: MainActivity) {
        private data class PendingDownload(
            val name: String,
            val mimeType: String,
            val file: File,
            val output: FileOutputStream
        )
        private val pending = mutableMapOf<String, PendingDownload>()

        @Synchronized
        @JavascriptInterface
        fun beginDownload(name: String, mimeType: String): String {
            return try {
                val token = UUID.randomUUID().toString()
                val safeName = name.filter { it.isLetterOrDigit() || it in " ._-()" }
                    .trim().take(180).ifBlank { "agniwar-download" }
                val file = File(activity.cacheDir, "agniwar-$token.tmp")
                pending[token] = PendingDownload(
                    safeName,
                    mimeType.ifBlank { "application/octet-stream" },
                    file,
                    FileOutputStream(file)
                )
                token
            } catch (error: Exception) {
                android.util.Log.e(TAG, "Could not start Blob download", error)
                ""
            }
        }

        @Synchronized
        @JavascriptInterface
        fun appendDownload(token: String, base64Chunk: String) {
            val session = pending[token] ?: return
            try {
                session.output.write(Base64.decode(base64Chunk, Base64.DEFAULT))
            } catch (error: Exception) {
                android.util.Log.e(TAG, "Could not write Blob download chunk", error)
                failDownload(token)
            }
        }

        @Synchronized
        @JavascriptInterface
        fun finishDownload(token: String) {
            val session = pending.remove(token) ?: return
            try {
                session.output.flush()
                session.output.close()
                saveToDownloads(session)
            } catch (error: Exception) {
                android.util.Log.e(TAG, "Could not finish Blob download", error)
                session.file.delete()
                activity.runOnUiThread {
                    Toast.makeText(activity, R.string.agniwar_download_failed, Toast.LENGTH_LONG).show()
                }
            }
        }

        @Synchronized
        @JavascriptInterface
        fun failDownload(token: String) {
            pending.remove(token)?.let {
                try { it.output.close() } catch (_: Exception) {}
                it.file.delete()
            }
        }

        @JavascriptInterface
        fun notifyDownloadError() {
            activity.runOnUiThread {
                Toast.makeText(activity, R.string.agniwar_download_failed, Toast.LENGTH_LONG).show()
            }
        }

        private fun saveToDownloads(session: PendingDownload) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, session.name)
                    put(MediaStore.Downloads.MIME_TYPE, session.mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Agniwar")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = activity.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Could not create Downloads entry")
                try {
                    activity.contentResolver.openOutputStream(uri)?.use { output ->
                        FileInputStream(session.file).use { input -> input.copyTo(output) }
                    } ?: throw IllegalStateException("Could not open Downloads output")
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    activity.contentResolver.update(uri, values, null, null)
                    activity.runOnUiThread {
                        Toast.makeText(activity, R.string.agniwar_download_saved, Toast.LENGTH_LONG).show()
                    }
                } catch (error: Exception) {
                    activity.contentResolver.delete(uri, null, null)
                    throw error
                } finally {
                    session.file.delete()
                }
            } else {
                val directory = activity.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                    ?: throw IllegalStateException("Downloads directory unavailable")
                if (!directory.exists()) directory.mkdirs()
                val target = File(directory, session.name)
                FileInputStream(session.file).use { input ->
                    FileOutputStream(target).use { output -> input.copyTo(output) }
                }
                session.file.delete()
                activity.runOnUiThread {
                    Toast.makeText(activity, R.string.agniwar_download_saved_private, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private companion object {
        const val TAG = "Agniwar"
        const val ADMOB_APP_ID = "ca-app-pub-2134625850039327~5118163837"
        const val BLOB_DOWNLOAD_BRIDGE_SCRIPT = """
            (function () {
              if (window.__agniwarNativeDownloadInstalled) return;
              window.__agniwarNativeDownloadInstalled = true;
              var originalClick = HTMLAnchorElement.prototype.click;
              HTMLAnchorElement.prototype.click = function () {
                var anchor = this;
                var href = anchor.href || "";
                if (anchor.download && href.indexOf("blob:") === 0 && window.AgniwarNative) {
                  (async function () {
                    var token = "";
                    try {
                      var blob = await (await fetch(href)).blob();
                      token = window.AgniwarNative.beginDownload(
                        anchor.download || "agniwar-download",
                        blob.type || "application/octet-stream"
                      );
                      if (!token) throw new Error("Native download could not start");
                      var chunkSize = 262144;
                      for (var offset = 0; offset < blob.size; offset += chunkSize) {
                        var bytes = new Uint8Array(
                          await blob.slice(offset, offset + chunkSize).arrayBuffer()
                        );
                        var binary = "";
                        for (var i = 0; i < bytes.length; i += 32768) {
                          binary += String.fromCharCode.apply(
                            null,
                            bytes.subarray(i, Math.min(i + 32768, bytes.length))
                          );
                        }
                        window.AgniwarNative.appendDownload(token, btoa(binary));
                      }
                      window.AgniwarNative.finishDownload(token);
                    } catch (error) {
                      if (token) window.AgniwarNative.failDownload(token);
                      window.AgniwarNative.notifyDownloadError();
                    }
                  })();
                  return;
                }
                return originalClick.call(anchor);
              };
            })();
        """
    }
}
