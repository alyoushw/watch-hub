package com.alyoushw.watchhub.ui

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket

/**
 * TV: type on the phone. A tiny page served by the TV on the home Wi-Fi (no app needed on the phone, no internet
 * round trip): each letter typed there shows on the TV at once; «بحث» there runs the search here.
 */
class PhoneTypeServer(
    private val onText: (String) -> Unit,
    private val onDone: () -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private var socket: ServerSocket? = null
    /** A secret part of the address, so nobody else on the network can type into this TV. */
    private val key = java.util.UUID.randomUUID().toString().take(8)

    /** Starts serving; the address to open on the phone, or null when the TV is not on a network. */
    fun start(initial: String): String? {
        val ip = localIp() ?: return null
        val s = try { ServerSocket(0) } catch (_: Exception) { return null }
        socket = s
        Thread {
            while (!s.isClosed) {
                val c = try { s.accept() } catch (_: Exception) { break }
                Thread { runCatching { c.use { handle(it, initial) } } }.start()
            }
        }.apply { isDaemon = true }.start()
        return "http://$ip:${s.localPort}/$key"
    }

    fun stop() { runCatching { socket?.close() }; socket = null }

    private fun handle(c: Socket, initial: String) {
        c.soTimeout = 10_000
        val input = c.getInputStream().buffered()
        val head = readHead(input) ?: return
        val first = head.lineSequence().firstOrNull().orEmpty().split(' ')
        val method = first.getOrNull(0).orEmpty()
        val path = first.getOrNull(1).orEmpty()
        val length = Regex("(?im)^content-length:\\s*(\\d+)").find(head)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, 4000) ?: 0
        val body = ByteArray(length).also { var r = 0; while (r < length) { val n = input.read(it, r, length - r); if (n < 0) break; r += n } }
            .toString(Charsets.UTF_8)
        val out = c.getOutputStream()
        fun reply(code: String, type: String, text: String) {
            val bytes = text.toByteArray(Charsets.UTF_8)
            out.write("HTTP/1.1 $code\r\nContent-Type: $type; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray())
            out.write(bytes); out.flush()
        }
        when {
            method == "GET" && path == "/$key" -> reply("200 OK", "text/html", page(initial))
            method == "POST" && path == "/$key/t" -> { val t = body.take(200); main.post { onText(t) }; reply("200 OK", "text/plain", "ok") }
            method == "POST" && path == "/$key/done" -> { val t = body.take(200); main.post { onText(t); onDone() }; reply("200 OK", "text/plain", "ok") }
            else -> reply("404 Not Found", "text/plain", "")
        }
    }

    private fun readHead(input: java.io.InputStream): String? {
        val sb = StringBuilder()
        while (sb.length < 8000) {
            val b = input.read()
            if (b < 0) return null
            sb.append(b.toChar())
            if (sb.endsWith("\r\n\r\n")) return sb.toString()
        }
        return null
    }

    private fun page(initial: String): String {
        val init = initial.take(200).replace("\\", "\\\\").replace("\"", "\\\"").replace("<", "\\u003c").replace("\n", " ")
        return """<!doctype html><html dir="rtl"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Watch Hub</title><style>
body{margin:0;background:#0e0d0b;color:#f1eee9;font-family:system-ui,sans-serif;display:flex;flex-direction:column;gap:16px;padding:24px}
h1{font-size:18px;margin:0;color:#E8A33D}p{margin:0;color:#b9b2a8;font-size:14px}
input{font-size:20px;padding:14px;border-radius:12px;border:1px solid #4d4740;background:#181614;color:#fff;outline:none}
input:focus{border-color:#E8A33D}button{font-size:18px;padding:14px;border:0;border-radius:12px;background:#E8A33D;color:#1c1206;font-weight:700}
</style></head><body><h1>اكتب للتلفاز</h1><p>اللي تكتبه يطلع في التلفاز على طول.</p>
<input id="q" autofocus autocomplete="off" enterkeyhint="search"><button id="go">بحث</button>
<script>
var q=document.getElementById('q');q.value="$init";var t=null,base=location.pathname;
function send(p){fetch(base+p,{method:'POST',body:q.value}).catch(function(){})}
q.addEventListener('input',function(){clearTimeout(t);t=setTimeout(function(){send('/t')},120)});
function done(){clearTimeout(t);send('/done');q.blur()}
document.getElementById('go').onclick=done;q.addEventListener('keydown',function(e){if(e.key==='Enter')done()});
</script></body></html>"""
    }

    private fun localIp(): String? = try {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .let { all -> all.firstOrNull { it.isSiteLocalAddress } ?: all.firstOrNull() }?.hostAddress
    } catch (_: Exception) { null }
}

/** The QR to scan with the phone; the text arrives live through [onText], «بحث» on the phone calls [onDone]. */
@Composable
fun PhoneTypeDialog(initial: String, onText: (String) -> Unit, onDone: () -> Unit, onClose: () -> Unit) {
    var url by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf(initial) }
    val server = remember {
        PhoneTypeServer(onText = { typed = it; onText(it) }, onDone = { onDone(); onClose() })
    }
    DisposableEffect(Unit) {
        val u = server.start(initial)
        if (u == null) failed = true else url = u
        onDispose { server.stop() }
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.width(420.dp).clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("اكتب من جوالك", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Gold)
            if (failed) Text("التلفاز مو متصل بشبكة. وصّله بالواي فاي وجرّب.", textAlign = TextAlign.Center)
            url?.let { u ->
                Box(Modifier.clip(RoundedCornerShape(12.dp)).background(Color.White).padding(10.dp)) { QrCode(u, Modifier.size(190.dp)) }
                Text("امسح الرمز بكاميرا الجوال (لازم الجوال على نفس الواي فاي)", fontSize = 13.sp, textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(u, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                typed.ifBlank { "…" }, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(12.dp),
            )
            Button(onClick = onClose, modifier = Modifier.focusRequester(focus).focusFrame()) { Text("تم") }
        }
    }
}
