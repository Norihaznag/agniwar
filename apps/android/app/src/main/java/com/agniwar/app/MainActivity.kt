package com.agniwar.app

import android.app.Activity
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import java.io.*
import java.net.*
import java.util.concurrent.Executors
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private val workers = Executors.newCachedThreadPool()
    private val peers = linkedMapOf<String, Peer>()
    private lateinit var root: LinearLayout
    private lateinit var peerList: LinearLayout
    private lateinit var status: TextView
    private lateinit var messages: TextView
    private lateinit var messageInput: EditText
    @Volatile private var selectedPeer: Peer? = null
    @Volatile private var running = true
    private var multicastLock: WifiManager.MulticastLock? = null
    @Volatile private var receiveServer: ServerSocket? = null
    private val tcpPort = 38889
    private val discoveryPort = 38888
    private val peerTtlMs = 12_000L

    data class Peer(val host: String, val port: Int, val name: String, val seen: Long = System.currentTimeMillis())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xFFF7F8F7.toInt()
        window.navigationBarColor = 0xFFF7F8F7.toInt()
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        buildHome()
        startNetwork()
    }

    private fun buildHome() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(24), dp(22), dp(16))
            setBackgroundColor(0xFFF7F8F7.toInt())
        }
        val scroll = ScrollView(this)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val brand = TextView(this).apply {
            text = "agniwar"
            textSize = 30f
            setTextColor(0xFF18251E.toInt())
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
        }
        body.addView(brand)
        body.addView(label("Send anything. Nearby."))
        status = label("Looking for devices on your Wi-Fi…").apply { setPadding(0, dp(18), 0, dp(12)) }
        body.addView(status)
        body.addView(section("NEARBY DEVICES"))
        peerList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(peerList)
        body.addView(section("SEND"))
        body.addView(actionButton("Send files", true) { chooseFiles() })
        body.addView(section("MESSAGE"))
        messageInput = EditText(this).apply {
            hint = "Write a message…"
            textSize = 16f
            minLines = 2
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setBackgroundColor(0xFFFFFFFF.toInt())
        }
        body.addView(messageInput)
        body.addView(actionButton("Send message", false) { sendMessage() })
        body.addView(section("RECENT ACTIVITY"))
        messages = label("Your sent and received files and messages will appear here.")
        body.addView(messages)
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val footer = label("No internet required • Same Wi-Fi network").apply {
            gravity = Gravity.CENTER
            textSize = 12f
            setPadding(0, dp(12), 0, 0)
        }
        root.addView(footer)
        setContentView(root)
        renderPeers()
    }

    private fun label(value: String) = TextView(this).apply {
        text = value
        textSize = 15f
        setTextColor(0xFF647067.toInt())
    }
    private fun section(value: String) = TextView(this).apply {
        text = value
        textSize = 11f
        letterSpacing = 0.12f
        setTextColor(0xFF77827A.toInt())
        setPadding(0, dp(22), 0, dp(8))
    }
    private fun actionButton(value: String, primary: Boolean, action: () -> Unit) = Button(this).apply {
        text = value
        isAllCaps = false
        textSize = 15f
        setTextColor(if (primary) 0xFFFFFFFF.toInt() else 0xFF20382A.toInt())
        setBackgroundColor(if (primary) 0xFF244B35.toInt() else 0xFFE5ECE6.toInt())
        setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(-1, dp(52)).apply { bottomMargin = dp(8) }
    }

    private fun startNetwork() {
        try {
            val wifi = applicationContext.getSystemService(WIFI_SERVICE) as WifiManager
            multicastLock = wifi.createMulticastLock("agniwar-discovery").apply { setReferenceCounted(false); acquire() }
        } catch (_: Exception) {}
        workers.execute { listenForPeers() }
        workers.execute { broadcastPresence() }
        workers.execute { acceptTransfers() }
    }

    private fun listenForPeers() {
        try {
            DatagramSocket(null).use { socket ->
                socket.reuseAddress = true
                socket.broadcast = true
                socket.bind(InetSocketAddress(discoveryPort))
                val data = ByteArray(512)
                while (running) {
                    val packet = DatagramPacket(data, data.size)
                    socket.soTimeout = 3000
                    try {
                        socket.receive(packet)
                        val text = String(packet.data, 0, packet.length)
                        val fields = text.split("|", limit = 3)
                        if (fields.size == 3 && fields[0] == "AGNIWAR") {
                            val peer = Peer(packet.address.hostAddress ?: continue, fields[1].toIntOrNull() ?: continue, fields[2])
                            if (peer.host != localIp()) {
                                synchronized(peers) {
                                    peers[peer.host] = peer
                                    if (selectedPeer?.host == peer.host) selectedPeer = peer
                                }
                                runOnUiThread { status.text = "Devices on your network"; renderPeers() }
                            }
                        }
                    } catch (_: SocketTimeoutException) {}
                    synchronized(peers) {
                        val expiredHosts = peers.filterValues {
                            System.currentTimeMillis() - it.seen > peerTtlMs
                        }.keys.toList()
                        expiredHosts.forEach { host ->
                            peers.remove(host)
                            if (selectedPeer?.host == host) selectedPeer = null
                        }
                    }
                    runOnUiThread { renderPeers() }
                }
            }
        } catch (e: Exception) { runOnUiThread { status.text = "Network discovery unavailable: ${e.message}" } }
    }

    private fun broadcastPresence() {
        while (running) {
            try {
                val payload = "AGNIWAR|$tcpPort|${android.os.Build.MODEL}".toByteArray()
                DatagramSocket().use { socket ->
                    socket.broadcast = true
                    socket.send(DatagramPacket(payload, payload.size, InetAddress.getByName("255.255.255.255"), discoveryPort))
                }
            } catch (_: Exception) {}
            Thread.sleep(2000)
        }
    }

    private fun localIp(): String? = try {
        val wifi = applicationContext.getSystemService(WIFI_SERVICE) as WifiManager
        val ip = wifi.connectionInfo.ipAddress
        if (ip == 0) null else InetAddress.getByAddress(byteArrayOf(ip.toByte(), (ip shr 8).toByte(), (ip shr 16).toByte(), (ip shr 24).toByte())).hostAddress
    } catch (_: Exception) { null }

    private fun renderPeers() {
        if (!::peerList.isInitialized) return
        peerList.removeAllViews()
        val current = synchronized(peers) { peers.values.toList() }
        if (current.isEmpty()) {
            peerList.addView(label("Open Agniwar on another device connected to this Wi-Fi."))
            return
        }
        current.forEach { peer ->
            val row = Button(this).apply {
                text = "↗   ${peer.name}   •   ${peer.host}"
                isAllCaps = false
                gravity = Gravity.CENTER_VERTICAL
                setTextColor(0xFF20382A.toInt())
                setBackgroundColor(if (selectedPeer == peer) 0xFFD8E7DC.toInt() else 0xFFFFFFFF.toInt())
                setOnClickListener {
                    selectedPeer = peer
                    status.text = "Ready to send to ${peer.name}"
                    renderPeers()
                }
            }
            peerList.addView(row, LinearLayout.LayoutParams(-1, dp(52)).apply { bottomMargin = dp(6) })
        }
    }

    private fun chooseFiles() {
        if (selectedPeer == null) { toast("Choose a nearby device first."); return }
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"; putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        startActivityForResult(intent, 102)
    }

    @Deprecated("Legacy result callback for document picker")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 102 || resultCode != RESULT_OK || data == null) return
        val uris = mutableListOf<android.net.Uri>()
        data.clipData?.let { clip -> for (i in 0 until clip.itemCount) uris.add(clip.getItemAt(i).uri) }
        if (uris.isEmpty()) data.data?.let { uris.add(it) }
        uris.forEach { uri -> workers.execute { sendUri(uri) } }
    }

    private fun sendUri(uri: android.net.Uri) {
        val peer = selectedPeer ?: return
        try {
            val name = queryName(uri)
            val temp = File(cacheDir, "out-${System.nanoTime()}")
            contentResolver.openInputStream(uri)!!.use { input -> FileOutputStream(temp).use { output -> input.copyTo(output) } }
            val error = try {
                NativeTransfer.sendFile(peer.host, peer.port, temp.absolutePath, name)
            } finally {
                temp.delete()
            }
            if (error.isNotEmpty()) throw IOException(error)
            addActivity("Sent $name to ${peer.name}")
        } catch (e: Exception) { addActivity("Could not send file: ${e.message}") }
    }

    private fun queryName(uri: android.net.Uri): String {
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) return cursor.getString(index) ?: "file"
        }
        return "file"
    }

    private fun sendMessage() {
        val peer = selectedPeer ?: run { toast("Choose a nearby device first."); return }
        val text = messageInput.text.toString().trim()
        if (text.isEmpty()) return
        if (text.toByteArray(Charsets.UTF_8).size > 1024 * 1024) {
            toast("Messages must be 1 MB or smaller.")
            return
        }
        workers.execute {
            val error = NativeTransfer.sendMessage(peer.host, peer.port, text)
            if (error.isEmpty()) {
                runOnUiThread { messageInput.setText("") }
                addActivity("Message sent to ${peer.name}: $text")
            } else addActivity("Message failed: $error")
        }
    }

    private fun acceptTransfers() {
        try {
            ServerSocket(tcpPort).use { server ->
                receiveServer = server
                while (running) {
                    val socket = server.accept()
                    workers.execute { receive(socket) }
                }
                receiveServer = null
            }
        } catch (e: Exception) { if (running) runOnUiThread { status.text = "Receive service error: ${e.message}" } }
    }

    private fun receive(socket: Socket) {
        socket.use { s ->
            var partialFile: File? = null
            try {
                s.soTimeout = 120_000
                val input = DataInputStream(BufferedInputStream(s.getInputStream()))
                val magic = ByteArray(4); input.readFully(magic)
                if (String(magic) != "AGNW") throw IOException("Unknown Agniwar packet")
                val type = input.readUnsignedByte()
                val nameLength = input.readUnsignedShort()
                val size = input.readLong()
                if (size < 0 || size > 20L * 1024 * 1024 * 1024) throw IOException("Invalid file size")
                val nameBytes = ByteArray(nameLength); input.readFully(nameBytes)
                val name = String(nameBytes, Charsets.UTF_8)
                    .filter { it.isLetterOrDigit() || it in " ._-()" }
                    .take(160)
                    .trim()
                    .trim('.')
                    .ifBlank { "received-file" }
                if (type == 2) {
                    if (size > 1024L * 1024L) throw IOException("Message exceeds the 1 MB limit")
                    val bytes = ByteArray(size.toInt())
                    input.readFully(bytes)
                    addActivity("Message received: ${String(bytes, Charsets.UTF_8)}")
                } else if (type == 1) {
                    val dir = getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS) ?: filesDir
                    if (!dir.exists() && !dir.mkdirs()) throw IOException("Cannot create download folder")
                    val output = createUniqueFile(dir, name)
                    partialFile = output
                    FileOutputStream(output).use { out ->
                        val buffer = ByteArray(256 * 1024)
                        var remaining = size
                        while (remaining > 0) {
                            val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                            if (count < 0) throw EOFException("Transfer interrupted")
                            out.write(buffer, 0, count)
                            remaining -= count
                        }
                    }
                    partialFile = null
                    addActivity("Received ${output.name} • ${formatSize(size)}")
                } else throw IOException("Unsupported transfer type")
            } catch (e: Exception) {
                partialFile?.delete()
                addActivity("Incoming transfer failed: ${e.message}")
            }
        }
    }

    private fun createUniqueFile(directory: File, originalName: String): File {
        val safeName = originalName.trim().trim('.').ifBlank { "received-file" }
        val dot = safeName.lastIndexOf('.').takeIf { it > 0 } ?: safeName.length
        val base = safeName.substring(0, dot)
        val extension = safeName.substring(dot)
        for (index in 1..10_000) {
            val candidate = File(
                directory,
                if (index == 1) safeName else "$base ($index)$extension"
            )
            if (candidate.createNewFile()) return candidate
        }
        throw IOException("Could not create a unique destination file")
    }

    private fun formatSize(bytes: Long): String = if (bytes < 1_000_000) "${bytes / 1000} KB" else "${bytes / 1_000_000} MB"
    private fun addActivity(value: String) { runOnUiThread { messages.text = "$value\n\n${messages.text}" } }
    private fun toast(value: String) = Toast.makeText(this, value, Toast.LENGTH_SHORT).show()
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        running = false
        try { receiveServer?.close() } catch (_: Exception) {}
        try { multicastLock?.release() } catch (_: Exception) {}
        workers.shutdownNow()
        super.onDestroy()
    }
}

object NativeTransfer {
    init { System.loadLibrary("agniwar_transfer") }
    external fun sendFile(host: String, port: Int, path: String, name: String): String
    external fun sendMessage(host: String, port: Int, message: String): String
}
