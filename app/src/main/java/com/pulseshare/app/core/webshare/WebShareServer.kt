package com.pulseshare.app.core.webshare

import android.content.Context
import com.pulseshare.app.core.crypto.TransferCrypto
import com.pulseshare.app.core.protocol.FileTransferEngine
import com.pulseshare.app.core.util.Formatters
import com.pulseshare.app.data.model.ShareableFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.UUID

/**
 * Lightweight, zero-dependency embedded HTTP/1.1 WebShare server.
 * Allows any PC, macOS, Linux, or iOS browser on the same Wi-Fi/hotspot to:
 *  - Authenticate with the 6-digit session PIN
 *  - Download shared files at full local Wi-Fi speed
 *  - Upload files straight into the Android device's Download/PulseShare folder
 *
 * Security protections:
 *  - Expiring PIN auth check on API/download/upload routes (constant-time compare)
 *  - Strict filename sanitization & no arbitrary filesystem browsing
 *  - Safe private staging before publishing via MediaStore
 */
class WebShareServer(
    private val context: Context,
    private val transferEngine: FileTransferEngine,
    private val onLog: (String) -> Unit,
    private val onFileUploaded: (fileName: String, sizeBytes: Long, savedUri: String) -> Unit
) {
    private var serverSocket: ServerSocket? = null
    private var serverJob: Job? = null
    private var currentPin: String = ""
    private var sharedFilesProvider: () -> List<ShareableFile> = { emptyList() }

    // Brute-force guard: a 6-digit PIN over HTTP can otherwise be guessed quickly.
    private var badPinCount = 0
    private var lockedUntil = 0L

    val isRunning: Boolean
        get() = serverSocket?.let { !it.isClosed } == true

    fun start(
        scope: CoroutineScope,
        port: Int,
        pin: String,
        filesProvider: () -> List<ShareableFile>,
        onError: (String) -> Unit
    ) {
        stop()
        currentPin = pin
        badPinCount = 0
        lockedUntil = 0L
        sharedFilesProvider = filesProvider
        serverJob = scope.launch(Dispatchers.IO) {
            try {
                val socket = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(port))
                }
                if (!isActive) {
                    socket.close()
                    return@launch
                }
                serverSocket = socket
                onLog("WebShare listening on port $port")
                while (isActive && !socket.isClosed) {
                    val client = try {
                        socket.accept()
                    } catch (_: Exception) {
                        break
                    }
                    // An idle or dropped browser connection must never crash the app.
                    launch(Dispatchers.IO) { runCatching { handleRequest(client) } }
                }
            } catch (e: Exception) {
                if (e !is CancellationException) {
                    onError(e.message ?: "WebShare server failed")
                }
            }
        }
    }

    fun stop() {
        serverJob?.cancel()
        serverJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        onLog("WebShare stopped")
    }

    private fun handleRequest(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 60_000
            val input = BufferedInputStream(s.getInputStream(), 128 * 1024)
            val output = BufferedOutputStream(s.getOutputStream(), 128 * 1024)

            val requestLine = readLineAscii(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val fullPath = parts[1]

            val headers = mutableMapOf<String, String>()
            while (headers.size < 100) {
                val line = readLineAscii(input) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) {
                    headers[line.substring(0, idx).trim().lowercase()] =
                        line.substring(idx + 1).trim()
                }
            }

            val pathOnly = fullPath.substringBefore('?')
            val queryParams = parseQuery(fullPath.substringAfter('?', ""))
            val providedPin = queryParams["pin"] ?: headers["x-pulse-pin"].orEmpty()
            val clientIp = s.inetAddress?.hostAddress ?: "client"

            try {
                when {
                    method == "GET" && (pathOnly == "/" || pathOnly == "/index.html") -> {
                        val html = buildWebUiHtml(currentPin)
                        sendText(output, "200 OK", "text/html; charset=utf-8", html)
                    }

                    method == "GET" && pathOnly == "/api/files" -> {
                        if (!isAuthorized(providedPin)) {
                            sendText(output, "401 Unauthorized", "application/json", """{"error":"Invalid PIN"}""")
                            return
                        }
                        val json = buildFilesJson(sharedFilesProvider())
                        sendText(output, "200 OK", "application/json; charset=utf-8", json)
                    }

                    method == "GET" && pathOnly.startsWith("/download/") -> {
                        if (!isAuthorized(providedPin)) {
                            sendText(output, "401 Unauthorized", "text/plain; charset=utf-8", "Invalid PIN")
                            return
                        }
                        val fileId = URLDecoder.decode(pathOnly.removePrefix("/download/"), "UTF-8")
                        val file = sharedFilesProvider().firstOrNull { it.id == fileId }
                        if (file == null) {
                            sendText(output, "404 Not Found", "text/plain; charset=utf-8", "File not found")
                            return
                        }
                        streamFileDownload(output, file)
                        onLog("Downloaded ${file.name} → $clientIp")
                    }

                    method == "POST" && pathOnly == "/api/upload" -> {
                        if (!isAuthorized(providedPin)) {
                            sendText(output, "401 Unauthorized", "application/json", """{"error":"Invalid PIN"}""")
                            return
                        }
                        // parseQuery already decoded the name; decoding twice breaks "%" and "+".
                        val rawName = queryParams["name"] ?: headers["x-file-name"] ?: "upload.bin"
                        val safeName = Formatters.sanitizeFileName(rawName)
                        val contentLen = headers["content-length"]?.toLongOrNull()
                        if (contentLen == null || contentLen < 0L) {
                            sendText(output, "411 Length Required", "text/plain; charset=utf-8", "Content-Length required")
                            return
                        }
                        val mimeType = headers["content-type"]?.substringBefore(';')
                            ?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
                            ?: "application/octet-stream"

                        val stagingFile = File(context.cacheDir, "staging/web_${UUID.randomUUID()}_$safeName")
                        stagingFile.parentFile?.mkdirs()

                        var totalRead = 0L
                        val savedUri = try {
                            FileOutputStream(stagingFile).use { fos ->
                                val buf = ByteArray(128 * 1024)
                                while (totalRead < contentLen) {
                                    val toRead = minOf(buf.size.toLong(), contentLen - totalRead).toInt()
                                    val r = input.read(buf, 0, toRead)
                                    if (r <= 0) break
                                    fos.write(buf, 0, r)
                                    totalRead += r
                                }
                            }
                            // A cut-off upload must not be saved as a complete file.
                            check(totalRead == contentLen) { "Incomplete upload" }
                            transferEngine.publishStagedFile(stagingFile, safeName, mimeType)
                        } finally {
                            stagingFile.delete()
                        }
                        onLog("Uploaded $safeName (${Formatters.formatBytes(totalRead)}) ← $clientIp")
                        onFileUploaded(safeName, totalRead, savedUri)
                        sendText(output, "200 OK", "application/json", """{"ok":true,"name":"${escapeJson(safeName)}","size":$totalRead}""")
                    }

                    else -> sendText(output, "404 Not Found", "text/plain; charset=utf-8", "Not Found")
                }
            } catch (e: Exception) {
                runCatching {
                    sendText(output, "500 Internal Server Error", "text/plain; charset=utf-8", e.message ?: "Error")
                }
            }
        }
    }

    @Synchronized
    private fun isAuthorized(providedPin: String): Boolean {
        val now = System.currentTimeMillis()
        if (currentPin.isEmpty() || now < lockedUntil) return false
        if (TransferCrypto.constantTimeEquals(currentPin, providedPin.trim())) {
            badPinCount = 0
            return true
        }
        if (++badPinCount >= 5) {
            badPinCount = 0
            lockedUntil = now + 60_000
        }
        return false
    }

    private fun streamFileDownload(output: BufferedOutputStream, file: ShareableFile) {
        val safeName = Formatters.sanitizeFileName(file.name)
        val encodedName = URLEncoder.encode(safeName, "UTF-8").replace("+", "%20")
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: ${file.mimeType}\r\n")
            if (file.sizeBytes > 0L) append("Content-Length: ${file.sizeBytes}\r\n")
            append("Content-Disposition: attachment; filename=\"$safeName\"; filename*=UTF-8''$encodedName\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.UTF_8))
        context.contentResolver.openInputStream(file.uri)?.use { stream ->
            val buf = ByteArray(128 * 1024)
            while (true) {
                val r = stream.read(buf)
                if (r <= 0) break
                output.write(buf, 0, r)
            }
        }
        output.flush()
    }

    private fun sendText(output: BufferedOutputStream, status: String, contentType: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 $status\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.UTF_8))
        output.write(bytes)
        output.flush()
    }

    private fun readLineAscii(input: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (baos.size() == 0) null else baos.toString("UTF-8")
            }
            if (b == '\n'.code) {
                val bytes = baos.toByteArray()
                val end = if (prev == '\r'.code && bytes.isNotEmpty()) bytes.size - 1 else bytes.size
                return String(bytes, 0, end, Charsets.UTF_8)
            }
            if (baos.size() >= 8192) return null
            baos.write(b)
            prev = b
        }
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        return query.split('&').mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) null else {
                val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                k to v
            }
        }.toMap()
    }

    private fun buildFilesJson(files: List<ShareableFile>): String {
        val items = files.joinToString(",") { f ->
            """{"id":"${escapeJson(f.id)}","name":"${escapeJson(f.name)}","size":${f.sizeBytes},"mime":"${escapeJson(f.mimeType)}"}"""
        }
        return "[$items]"
    }

    private fun escapeJson(value: String): String {
        return value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
    }

    private fun buildWebUiHtml(pinHint: String): String = """
<!DOCTYPE html>
<html lang="ar" dir="rtl">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>PulseShare • نبض شير</title>
  <style>
    :root { --bg:#0A0F1E; --card:#131B2E; --primary:#00D4FF; --accent:#7C4DFF; --text:#EEF4FF; --muted:#8FA1C1; --ok:#22C55E; }
    * { box-sizing:border-box; font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif; }
    body { margin:0; background:radial-gradient(circle at top,#172447,#0A0F1E 60%); color:var(--text); min-height:100vh; padding:24px 16px; }
    .wrap { max-width:720px; margin:0 auto; }
    .brand { display:flex; align-items:center; justify-content:space-between; margin-bottom:20px; }
    .brand h1 { margin:0; font-size:1.5rem; background:linear-gradient(90deg,var(--primary),var(--accent)); -webkit-background-clip:text; -webkit-text-fill-color:transparent; }
    .badge { font-size:.78rem; padding:4px 10px; border-radius:999px; background:rgba(0,212,255,.12); color:var(--primary); border:1px solid rgba(0,212,255,.3); }
    .card { background:rgba(19,27,46,.92); border:1px solid rgba(255,255,255,.08); border-radius:18px; padding:18px; margin-bottom:16px; backdrop-filter:blur(10px); }
    input[type=text], input[type=file] { width:100%; padding:12px 14px; border-radius:12px; border:1px solid rgba(255,255,255,.14); background:#0D1426; color:var(--text); font-size:1rem; }
    .row { display:flex; gap:10px; align-items:center; flex-wrap:wrap; }
    button, .dl { border:none; cursor:pointer; padding:11px 18px; border-radius:12px; font-weight:600; background:linear-gradient(135deg,var(--primary),var(--accent)); color:#06101F; text-decoration:none; display:inline-block; }
    .file { display:flex; justify-content:space-between; align-items:center; padding:12px 0; border-bottom:1px solid rgba(255,255,255,.06); gap:10px; }
    .file:last-child { border-bottom:none; }
    .meta { color:var(--muted); font-size:.85rem; }
    #status { margin-top:10px; font-size:.9rem; color:var(--ok); }
  </style>
</head>
<body>
  <div class="wrap">
    <div class="brand">
      <h1>PulseShare • نبض شير</h1>
      <span class="badge">LAN • Zero Ads</span>
    </div>
    <div class="card">
      <div style="margin-bottom:8px;font-weight:600;">رمز الاقتران / Pairing PIN</div>
      <div class="row">
        <input id="pin" type="text" placeholder="أدخل رمز PIN المكون من 6 أرقام" maxlength="6" style="flex:1;" />
        <button onclick="loadFiles()">اتصال / Connect</button>
      </div>
      <div class="meta" style="margin-top:8px;">تحقق من الرمز الظاهر على شاشة الهاتف.</div>
    </div>

    <div class="card">
      <div style="margin-bottom:10px;font-weight:600;">إرسال ملف إلى الهاتف / Upload to Phone</div>
      <div class="row">
        <input id="uploadInput" type="file" multiple style="flex:1;" />
        <button onclick="uploadFiles()">رفع / Upload</button>
      </div>
      <div id="status"></div>
    </div>

    <div class="card">
      <div style="margin-bottom:8px;font-weight:600;">الملفات المتاحة للتنزيل / Available Downloads</div>
      <div id="files" class="meta">أدخل الرمز ثم اضغط اتصال لعرض الملفات.</div>
    </div>
  </div>

<script>
const qs = new URLSearchParams(location.search);
if (qs.get('pin')) { document.getElementById('pin').value = qs.get('pin'); setTimeout(loadFiles, 150); }
function fmt(b){ if(b<1024)return b+' B'; if(b<1048576)return (b/1024).toFixed(1)+' KB'; if(b<1073741824)return (b/1048576).toFixed(2)+' MB'; return (b/1073741824).toFixed(2)+' GB'; }
async function loadFiles(){
  const pin = document.getElementById('pin').value.trim();
  const box = document.getElementById('files');
  const res = await fetch('/api/files?pin=' + encodeURIComponent(pin));
  if(!res.ok){ box.innerHTML = '<span style="color:#F87171;">رمز PIN غير صحيح / Invalid PIN</span>'; return; }
  const list = await res.json();
  if(!list.length){ box.innerHTML = 'لا توجد ملفات مضافة بعد / No files shared yet.'; return; }
  box.innerHTML = list.map(f => '<div class="file"><div><div>'+f.name.replace(/</g,'&lt;')+'</div><div class="meta">'+fmt(f.size)+'</div></div><a class="dl" href="/download/'+encodeURIComponent(f.id)+'?pin='+encodeURIComponent(pin)+'">تنزيل</a></div>').join('');
}
async function uploadFiles(){
  const pin = document.getElementById('pin').value.trim();
  const files = document.getElementById('uploadInput').files;
  const st = document.getElementById('status');
  if(!pin){ st.textContent = 'أدخل رمز PIN أولاً'; return; }
  if(!files.length){ st.textContent = 'اختر ملفاً واحداً على الأقل'; return; }
  for(const f of files){
    st.textContent = 'جارٍ رفع ' + f.name + '...';
    const res = await fetch('/api/upload?pin='+encodeURIComponent(pin)+'&name='+encodeURIComponent(f.name), {
      method: 'POST', headers: {'Content-Type': f.type || 'application/octet-stream'}, body: f
    });
    if(!res.ok){ st.textContent = 'فشل الرفع / Upload failed'; return; }
  }
  st.textContent = 'تم الرفع بنجاح إلى Download/PulseShare ✓';
}
</script>
</body>
</html>
    """.trimIndent()
}
