package de.m01n.light.ui

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import de.m01n.light.R
import de.m01n.light.ble.DebugLog
import de.m01n.light.ble.LampManager
import de.m01n.light.ble.LinkState
import de.m01n.light.protocol.Protocol
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DebugScreen(manager: LampManager, go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val entries by DebugLog.entries.collectAsState()
    val states by manager.states.collectAsState()
    val known by manager.known.collectAsState()
    var filter by remember { mutableStateOf<String?>(null) }
    var cmdHex by remember { mutableStateOf("07") }
    var payloadHex by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }

    val shown = entries.filter { filter == null || it.address == filter || it.address == null }
    val listState = rememberLazyListState()
    LaunchedEffect(shown.size) { if (shown.isNotEmpty()) listState.scrollToItem(shown.lastIndex) }

    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) {
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(buildReport(ctx, manager).toByteArray()) }
            message = ctx.getString(R.string.saved)
        }
    }

    Column(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 12.dp),
    ) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            IconButton(onClick = { go(Screen.Home) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
            Text(stringResource(R.string.debug_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = { manager.addDemoLamps(); go(Screen.Home) }) { Text(stringResource(R.string.demo_lamps)) }
            TextButton(onClick = { DebugLog.clear() }) { Text(stringResource(R.string.clear)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { saver.launch(reportName()) }) { Text(stringResource(R.string.save_report)) }
            FilledTonalButton(onClick = { share(ctx, buildReport(ctx, manager)) }) { Text(stringResource(R.string.share)) }
        }
        message?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 6.dp)) {
            item { FilterChip(filter == null, { filter = null }, { Text(stringResource(R.string.all)) }) }
            items(states.keys.toList()) { a ->
                FilterChip(filter == a, { filter = a }, { Text(manager.label(a)) })
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            LazyColumn(state = listState, modifier = Modifier.padding(8.dp)) {
                items(shown) { e ->
                    Text(
                        DebugLog.format(e),
                        style = Mono,
                        color = when (e.kind) {
                            DebugLog.Kind.TX -> LampColors.Honey
                            DebugLog.Kind.RX -> Color(0xFFB8E0A8)
                            DebugLog.Kind.BAD, DebugLog.Kind.ERROR -> MaterialTheme.colorScheme.error
                            DebugLog.Kind.INFO -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }

        // raw command sender
        val target = filter ?: states.entries.firstOrNull { it.value.link == LinkState.CONNECTED }?.key
        Text(
            stringResource(R.string.raw_command, target?.let { manager.label(it) } ?: "–"),
            style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp),
        )
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(cmdHex, { cmdHex = it.take(2) }, label = { Text("cmd") }, singleLine = true, modifier = Modifier.width(80.dp))
            OutlinedTextField(payloadHex, { payloadHex = it }, label = { Text("payload hex") }, singleLine = true, modifier = Modifier.weight(1f))
            Button(enabled = target != null, onClick = {
                val cmd = cmdHex.toIntOrNull(16)
                val payload = runCatching { hexToBytes(payloadHex) }.getOrNull()
                message = when {
                    cmd == null || payload == null -> ctx.getString(R.string.bad_hex)
                    cmd >= 0xB0 -> ctx.getString(R.string.firmware_blocked)
                    else -> {
                        val f = Protocol.frame(cmd, payload)
                        manager.connection(target!!)?.send(f)
                        null
                    }
                }
            }) { Text(stringResource(R.string.send)) }
        }
    }
}

private fun hexToBytes(s: String): ByteArray {
    val h = s.filter { !it.isWhitespace() }
    require(h.length % 2 == 0)
    return ByteArray(h.length / 2) { h.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
}

private fun reportName() = "m01n-debug-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date()) + ".txt"

fun buildReport(ctx: Context, manager: LampManager): String = buildString {
    val pkg = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
    appendLine("M01N Light debug report")
    appendLine("app ${pkg.versionName}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
    appendLine("time ${Date()}")
    appendLine()
    appendLine("== lamps")
    val known = manager.known.value
    for ((a, st) in manager.states.value) {
        appendLine("$a ${known[a]?.label ?: ""} name=${st.name} link=${st.link} firmware=${st.firmware}")
        st.status?.let { appendLine("   $it") }
    }
    for ((a, k) in known) if (a !in manager.states.value) appendLine("$a ${k.label} (remembered, no connection)")
    appendLine()
    appendLine("== found in last scan")
    manager.found.value.values.forEach { appendLine("${it.address} ${it.name} rssi=${it.rssi}") }
    appendLine()
    appendLine("== groups")
    manager.groups.value.forEach { appendLine("${it.name}: ${it.members.joinToString()}") }
    appendLine()
    appendLine("== log")
    DebugLog.entries.value.forEach { appendLine(DebugLog.format(it)) }
}

private fun share(ctx: Context, text: String) {
    val dir = File(ctx.cacheDir, "reports").apply { mkdirs() }
    val file = File(dir, reportName()).apply { writeText(text) }
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_SUBJECT, "M01N Light debug report")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    ctx.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
