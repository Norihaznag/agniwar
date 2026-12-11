
package com.agniwar.app

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import org.json.JSONArray
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URLConnection
import java.security.SecureRandom
import java.util.Hashtable
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val workers = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
    private val preferences by lazy { getSharedPreferences(PREFS_NAME, MODE_PRIVATE) }

    private lateinit var statusText: TextView
    private lateinit var addressText: TextView
    private lateinit var pairingCodeText: TextView
    private lateinit var qrImage: ImageView
    private lateinit var hostingDetails: LinearLayout
    private lateinit var sharedFilesText: TextView
    private lateinit var activityText: TextView
    private lateinit var messageInput: EditText
    private lateinit var startButton: Button
    private lateinit var stopButton: Button

    private var eventCursor = 0L
    private var lastDisplayedUrl = ""

    private val receiveDirectory: File
        get() = File(filesDir, "agniwar-received")

    private val shareDirectory: File
        get() = File(filesDir, "agniwar-share")

    private val poller = object : Runnable {
        override fun run() {
            refreshServerState()
            pollServerEvents()
            ui.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(247, 249, 247)
        window.navigationBarColor = Color.rgb(247, 249, 247)
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR

        receiveDirectory.mkdirs()
        shareDirectory.mkdirs()
        buildHome()

        if (preferences.getBoolean(KEY_HOSTING_REQUESTED, false)) {
            startServerService(
                preferences.getString(KEY_PAIRING_CODE, "") ?: "",
                preferences.getString(KEY_RECEIVE_DIR, receiveDirectory.absolutePath) ?: receiveDirectory.absolutePath,
                preferences.getString(KEY_SHARE_DIR, shareDirectory.absolutePath) ?: shareDirectory.absolutePath,
            )
        }
    }

    override fun onStart() {
        super.onStart()
        ui.removeCallbacks(poller)
        ui.post(poller)
    }

    override fun onStop() {
        ui.removeCallbacks(poller)
        super.onStop()
    }

    private fun buildHome() {
        val scroll = ScrollView(this)
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(25), dp(22), dp(22))
            setBackgroundColor(Color.rgb(247, 249, 247))
        }

        body.addView(TextView(this).apply {
            text = "agniwar"
            textSize = 31f
            setTextColor(Color.rgb(23, 38, 31))
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        })
        body.addView(text(
            "Your phone. Your browser. No laptop app.",
            15f,
            Color.rgb(100, 112, 103)
        ).apply { setPadding(0, 0, 0, dp(18)) })

        statusText = text("Not sharing yet. Start a session when you're ready.", 14f, Color.rgb(78, 96, 84))
        body.addView(card().apply {
            addView(sectionTitle("SHARING STATUS"))
            addView(statusText)
            addView(actionButton("Start sharing", true) { startHosting() }.also { startButton = it })
            addView(actionButton("Stop sharing", false) { stopHosting() }.also { stopButton = it })
        })

        hostingDetails = card()
        hostingDetails.visibility = View.GONE
        hostingDetails.addView(sectionTitle("OPEN THIS ADDRESS ON YOUR LAPTOP"))
        addressText = text("", 17f, Color.rgb(29, 74, 48)).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextIsSelectable(true)
            setPadding(0, dp(5), 0, dp(8))
        }
        hostingDetails.addView(addressText)
        hostingDetails.addView(actionButton("Copy address", false) { copyAddress() })
        hostingDetails.addView(sectionTitle("PAIRING CODE"))
        pairingCodeText = text("------", 29f, Color.rgb(23, 38, 31)).apply {
            letterSpacing = 0.18f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(8))
        }
        hostingDetails.addView(pairingCodeText)
        qrImage = ImageView(this).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.WHITE)
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        hostingDetails.addView(qrImage, LinearLayout.LayoutParams(dp(210), dp(210)).apply {
            gravity = Gravity.CENTER
            topMargin = dp(8)
            bottomMargin = dp(8)
        })
        hostingDetails.addView(text(
            "Keep Agniwar open while transferring. Only someone with this code can connect.",
            12f,
            Color.rgb(105, 117, 108)
        ).apply { gravity = Gravity.CENTER })
        body.addView(hostingDetails)

        body.addView(card().apply {
            addView(sectionTitle("FILES ON YOUR PHONE"))
            sharedFilesText = text("No files selected yet.", 14f, Color.rgb(100, 112, 103))
            addView(sharedFilesText)
            addView(actionButton("Add files from phone", true) { chooseFilesForLaptop() })
            addView(text(
                "Files you add here become downloadable from the laptop browser.",
                12f,
                Color.rgb(105, 117, 108)
            ))
        })

        body.addView(card().apply {
            addView(sectionTitle("MESSAGES"))
            messageInput = EditText(this@MainActivity).apply {
                hint = "Write a message to the laptop…"
                textSize = 15f
                minLines = 2
                setPadding(dp(13), dp(10), dp(13), dp(10))
                background = roundedBackground(Color.WHITE, dp(12).toFloat())
            }
            addView(messageInput)
            addView(actionButton("Send message", false) { sendPhoneMessage() })
        })

        body.addView(card().apply {
            addView(sectionTitle("RECENT ACTIVITY"))
            activityText = text("Your files and messages will appear here.", 13f, Color.rgb(100, 112, 103))
            addView(activityText)
        })

        body.addView(text(
            "No internet required • Same Wi-Fi network • Files stay on your devices",
            11f,
            Color.rgb(116, 127, 119)
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, 0)
        })

        scroll.addView(body)
        setContentView(scroll)
        refreshSharedFiles()
        refreshServerState()
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(17), dp(16), dp(17), dp(16))
        background = roundedBackground(Color.WHITE, dp(18).toFloat())
        elevation = dp(2).toFloat()
        layoutParams = LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(13)
        }
    }

    private fun sectionTitle(value: String) = TextView(this).apply {
        text = value
        textSize = 10.5f
        letterSpacing = 0.14f
        setTextColor(Color.rgb(118, 130, 120))
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPadding(0, 0, 0, dp(9))
    }

    private fun text(value: String, size: Float, color: Int) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        setPadding(0, dp(2), 0, dp(5))
    }

    private fun actionButton(value: String, primary: Boolean, action: () -> Unit) =
        Button(this).apply {
            text = value
            isAllCaps = false
            textSize = 14f
            setTextColor(if (primary) Color.WHITE else Color.rgb(31, 61, 42))
            background = roundedBackground(
                if (primary) Color.rgb(36, 75, 53) else Color.rgb(229, 237, 231),
                dp(12).toFloat()
            )
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(-1, dp(49)).apply {
                topMargin = dp(7)
            }
        }

    private fun roundedBackground(color: Int, radius: Float) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
    }

    private fun startHosting() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
        }

        val code = SecureRandom().nextInt(1_000_000).toString().padStart(6, '0')
        preferences.edit()
            .putBoolean(KEY_HOSTING_REQUESTED, true)
            .putString(KEY_PAIRING_CODE, code)
            .putString(KEY_RECEIVE_DIR, receiveDirectory.absolutePath)
            .putString(KEY_SHARE_DIR, shareDirectory.absolutePath)
            .putString(KEY_SERVER_ERROR, "")
            .apply()

        startServerService(code, receiveDirectory.absolutePath, shareDirectory.absolutePath)
        statusText.text = "Starting your private sharing session…"
        startButton.isEnabled = false
        addActivity("Starting local sharing server.")
    }

    private fun startServerService(code: String, receivePath: String, sharePath: String) {
        val intent = Intent(this, ServerService::class.java).apply {
            putExtra(ServerService.EXTRA_PAIRING_CODE, code)
            putExtra(ServerService.EXTRA_RECEIVE_DIR, receivePath)
            putExtra(ServerService.EXTRA_SHARE_DIR, sharePath)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
        } catch (error: Exception) {
            preferences.edit()
                .putBoolean(KEY_HOSTING_REQUESTED, false)
                .putString(KEY_SERVER_ERROR, error.message ?: "Could not start sharing.")
                .apply()
            startButton.isEnabled = true
            statusText.text = "Could not start sharing: " + (error.message ?: "")
        }
    }

    private fun stopHosting() {
        preferences.edit().putBoolean(KEY_HOSTING_REQUESTED, false).apply()
        stopService(Intent(this, ServerService::class.java))
        hostingDetails.visibility = View.GONE
        startButton.isEnabled = true
        statusText.text = "Sharing stopped. Your files remain on this phone."
        addActivity("Sharing session stopped.")
    }

    private fun refreshServerState() {
        val running = try { NativeTransfer.isServerRunning() } catch (_: Exception) { false }
        val requested = preferences.getBoolean(KEY_HOSTING_REQUESTED, false)

        startButton.isEnabled = !running && !requested
        stopButton.isEnabled = running || requested

        if (!running) {
            hostingDetails.visibility = View.GONE
            val error = preferences.getString(KEY_SERVER_ERROR, "") ?: ""
            statusText.text = when {
                error.isNotBlank() -> "Server error: " + error
                requested -> "Starting your local sharing server…"
                else -> "Not sharing yet. Start a session when you're ready."
            }
            return
        }

        val port = NativeTransfer.getServerPort()
        val address = findLocalIpv4()
        if (port <= 0 || address == null) {
            statusText.text = "Server is running. Connect your phone to Wi-Fi to show its address."
            hostingDetails.visibility = View.GONE
            return
        }

        val url = "http://$address:$port"
        statusText.text = "Your phone is ready. Open this address on your laptop."
        hostingDetails.visibility = View.VISIBLE
        addressText.text = url
        pairingCodeText.text = preferences.getString(KEY_PAIRING_CODE, "------") ?: "------"

        if (lastDisplayedUrl != url) {
            lastDisplayedUrl = url
            renderQrCode(url)
        }
    }

    private fun findLocalIpv4(): String? {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            val addresses = mutableListOf<Pair<Int, String>>()
            while (interfaces.hasMoreElements()) {
                val network = interfaces.nextElement()
                if (!network.isUp || network.isLoopback || network.isVirtual) continue
                val isWifi = network.name.startsWith("wlan", ignoreCase = true) ||
                    network.name.startsWith("ap", ignoreCase = true)
                val values = network.inetAddresses
                while (values.hasMoreElements()) {
                    val address = values.nextElement()
                    if (address is Inet4Address &&
                        !address.isLoopbackAddress &&
                        !address.isLinkLocalAddress &&
                        address.isSiteLocalAddress
                    ) {
                        addresses.add((if (isWifi) 0 else 1) to address.hostAddress.orEmpty())
                    }
                }
            }
            addresses.sortedBy { it.first }.firstOrNull()?.second
        } catch (_: Exception) {
            null
        }
    }

    private fun renderQrCode(value: String) {
        try {
            val hints = Hashtable<EncodeHintType, Any>().apply {
                put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M)
                put(EncodeHintType.MARGIN, 1)
                put(EncodeHintType.CHARACTER_SET, "UTF-8")
            }
            val matrix = QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, 360, 360, hints)
            val pixels = IntArray(matrix.width * matrix.height)
            for (y in 0 until matrix.height) {
                for (x in 0 until matrix.width) {
                    pixels[y * matrix.width + x] = if (matrix[x, y]) Color.BLACK else Color.WHITE
                }
            }
            qrImage.setImageBitmap(
                Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
            )
        } catch (error: Exception) {
            addActivity("Could not create QR code: " + (error.message ?: "unknown error"))
        }
    }

    private fun copyAddress() {
        val value = addressText.text.toString()
        if (value.isBlank()) return
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Agniwar address", value))
        toast("Address copied.")
    }

    private fun chooseFilesForLaptop() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        startActivityForResult(intent, REQUEST_SHARE_FILES)
    }

    @Deprecated("Document picker result callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_SHARE_FILES || resultCode != RESULT_OK || data == null) return

        val uris = mutableListOf<Uri>()
        data.clipData?.let { clip ->
            for (index in 0 until clip.itemCount) uris.add(clip.getItemAt(index).uri)
        }
        if (uris.isEmpty()) data.data?.let(uris::add)
        if (uris.isEmpty()) return

        workers.execute {
            var added = 0
            val failures = mutableListOf<String>()
            uris.forEach { uri ->
                try {
                    val name = queryDisplayName(uri)
                    val destination = createUniqueFile(shareDirectory, name)
                    val input = contentResolver.openInputStream(uri)
                        ?: throw java.io.IOException("Could not read " + name)
                    input.use { source ->
                        FileOutputStream(destination).use { output ->
                            source.copyTo(output, 256 * 1024)
                            output.fd.sync()
                        }
                    }
                    added++
                } catch (error: Exception) {
                    failures.add(error.message ?: "File could not be copied.")
                }
            }
            ui.post {
                refreshSharedFiles()
                if (added > 0) addActivity("Added " + added + " file(s) for laptop download.")
                if (failures.isNotEmpty()) toast(failures.first())
            }
        }
    }

    private fun queryDisplayName(uri: Uri): String {
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) {
                return cursor.getString(index) ?: "file"
            }
        }
        return "file"
    }

    private fun createUniqueFile(directory: File, originalName: String): File {
        if (!directory.exists() && !directory.mkdirs()) {
            throw java.io.IOException("Could not create Agniwar folder.")
        }
        val filtered = originalName
            .filter { it.isLetterOrDigit() || it in " ._-()[]" }
            .take(140)
            .trim()
            .trim('.')
            .ifBlank { "file" }

        val dot = filtered.lastIndexOf('.').takeIf { it > 0 } ?: filtered.length
        val base = filtered.substring(0, dot)
        val extension = filtered.substring(dot)

        for (index in 1..10_000) {
            val candidate = File(
                directory,
                if (index == 1) filtered else "$base ($index)$extension"
            )
            if (candidate.createNewFile()) return candidate
        }
        throw java.io.IOException("Could not create a unique file name.")
    }

    private fun refreshSharedFiles() {
        if (!::sharedFilesText.isInitialized) return
        val files = shareDirectory.listFiles()?.filter { it.isFile }.orEmpty()
        sharedFilesText.text = if (files.isEmpty()) {
            "No files selected yet."
        } else {
            files.size.toString() + " file(s) ready for download:\n" +
                files.sortedBy { it.name.lowercase() }.take(8).joinToString("\n") {
                    "• " + it.name + " (" + formatSize(it.length()) + ")"
                } +
                if (files.size > 8) "\n…and " + (files.size - 8) + " more." else ""
        }
    }

    private fun sendPhoneMessage() {
        val message = messageInput.text.toString().trim()
        if (message.isEmpty()) return
        if (!NativeTransfer.isServerRunning()) {
            toast("Start sharing before sending a message.")
            return
        }
        if (message.toByteArray(Charsets.UTF_8).size > 1024 * 1024) {
            toast("Messages must be 1 MB or smaller.")
            return
        }
        NativeTransfer.sendPhoneMessage(message)
        messageInput.setText("")
    }

    private fun pollServerEvents() {
        if (!NativeTransfer.isServerRunning()) return
        try {
            val payload = NativeTransfer.pollEvents(eventCursor)
            val events = JSONArray(payload)
            for (index in 0 until events.length()) {
                val event = events.getJSONObject(index)
                val id = event.optLong("id", 0L)
                if (id <= eventCursor) continue
                eventCursor = id

                when (event.optString("kind")) {
                    "message" -> {
                        val sender = event.optString("sender")
                        val message = event.optString("text")
                        addActivity(if (sender.isBlank()) message else "$sender: $message")
                    }
                    "file_received" -> {
                        val name = event.optString("fileName")
                        publishReceivedFile(name)
                        refreshSharedFiles()
                    }
                }
            }
        } catch (_: Exception) {
            // Retry on the next tick; a transient read must not stop the server.
        }
    }

    private fun publishReceivedFile(name: String) {
        val source = File(receiveDirectory, name)
        if (!source.isFile) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            var pendingUri: Uri? = null
            try {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, source.name)
                    put(
                        MediaStore.MediaColumns.MIME_TYPE,
                        URLConnection.guessContentTypeFromName(source.name) ?: "application/octet-stream"
                    )
                    put(
                        MediaStore.MediaColumns.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + "/Agniwar"
                    )
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw java.io.IOException("Could not create Downloads entry.")
                pendingUri = uri
                contentResolver.openOutputStream(uri)?.use { output ->
                    FileInputStream(source).use { input -> input.copyTo(output, 256 * 1024) }
                } ?: throw java.io.IOException("Could not open Downloads entry.")
                val completed = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                contentResolver.update(uri, completed, null, null)
                pendingUri = null
                source.delete()
                addActivity("Received " + name + " • Saved to Downloads/Agniwar.")
            } catch (error: Exception) {
                pendingUri?.let { uri ->
                    try { contentResolver.delete(uri, null, null) } catch (_: Exception) {}
                }
                addActivity("Received " + name + ", but could not copy it to Downloads: " + (error.message ?: "error"))
            }
        } else {
            addActivity("Received " + name + " • Stored in Agniwar app storage.")
        }
    }

    private fun addActivity(value: String) {
        runOnUiThread {
            if (!::activityText.isInitialized) return@runOnUiThread
            val current = activityText.text.toString()
            activityText.text = if (current.startsWith("Your files and messages")) {
                value
            } else {
                value + "\n\n" + current
            }
        }
    }

    private fun formatSize(bytes: Long): String {
        if (bytes < 1024) return bytes.toString() + " B"
        var value = bytes / 1024.0
        val units = listOf("KB", "MB", "GB", "TB")
        var index = 0
        while (value >= 1024 && index < units.lastIndex) {
            value /= 1024
            index++
        }
        return String.format("%.1f %s", value, units[index])
    }

    private fun toast(value: String) =
        Toast.makeText(this, value, Toast.LENGTH_SHORT).show()

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        ui.removeCallbacks(poller)
        workers.shutdown()
        super.onDestroy()
    }

    companion object {
        const val PREFS_NAME = "agniwar_local_server"
        const val KEY_HOSTING_REQUESTED = "hosting_requested"
        const val KEY_PAIRING_CODE = "pairing_code"
        const val KEY_RECEIVE_DIR = "receive_dir"
        const val KEY_SHARE_DIR = "share_dir"
        const val KEY_SERVER_ERROR = "server_error"

        private const val REQUEST_SHARE_FILES = 210
        private const val REQUEST_NOTIFICATIONS = 211
    }
}

object NativeTransfer {
    init {
        System.loadLibrary("agniwar_transfer")
    }

    external fun startServer(receiveDir: String, shareDir: String, pairingCode: String): String
    external fun stopServer()
    external fun isServerRunning(): Boolean
    external fun getServerPort(): Int
    external fun pollEvents(cursor: Long): String
    external fun sendPhoneMessage(message: String)
}
