package de.m01n.light.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.m01n.light.R
import de.m01n.light.ble.FoundLamp
import de.m01n.light.ble.KnownLamp
import de.m01n.light.ble.LampGroup
import de.m01n.light.ble.LampManager
import de.m01n.light.ble.LampState
import de.m01n.light.ble.LinkState

private data class Row(val address: String, val label: String, val found: FoundLamp?, val state: LampState?, val known: Boolean)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(manager: LampManager, go: (Screen) -> Unit) {
    val found by manager.found.collectAsState()
    val known by manager.known.collectAsState()
    val states by manager.states.collectAsState()
    val groups by manager.groups.collectAsState()
    val scanning by manager.scanning.collectAsState()

    var selection by remember { mutableStateOf(setOf<String>()) }
    var naming by remember { mutableStateOf(false) }
    val selecting = selection.isNotEmpty()

    val rows = (known.keys + found.keys).distinct().map { a ->
        val k = known[a]
        Row(a, k?.label ?: KnownLamp(a, found[a]?.name ?: a).label, found[a], states[a], k != null)
    }.sortedWith(compareBy({ !it.known }, { it.found?.firstSeen ?: 0L }, { it.label }))

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(
                    Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                    IconButton(onClick = { go(Screen.Debug) }) {
                        Icon(Icons.Filled.Build, stringResource(R.string.debug_title), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item { ScanHero(scanning, rows.size, onScan = { if (scanning) manager.stopScan() else manager.startScan() }) }

            if (groups.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.groups)) }
                items(groups, key = { "g" + it.id }) { g ->
                    GroupCard(g, states, manager::label, onClick = { go(Screen.Group(g.id)) }, onPower = { on -> manager.power(g.members, on) })
                }
            }

            item { SectionTitle(stringResource(R.string.lamps)) }
            if (rows.isEmpty()) {
                item {
                    Text(
                        stringResource(if (scanning) R.string.searching_hint else R.string.no_lamps),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(8.dp),
                    )
                }
            }
            items(rows, key = { it.address }) { r ->
                LampCard(
                    r,
                    selected = r.address in selection,
                    modifier = Modifier.animateItem(),
                    onClick = {
                        when {
                            selecting -> selection = selection.toggle(r.address)
                            else -> { manager.connect(r.address); go(Screen.Lamp(r.address)) }
                        }
                    },
                    onLongClick = { selection = selection.toggle(r.address) },
                    onPower = { on -> manager.power(listOf(r.address), on) },
                    onConnect = { manager.connect(r.address) },
                )
            }
            item {
                if (rows.size >= 2 && !selecting) {
                    Text(
                        stringResource(R.string.group_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = selecting,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                shape = MaterialTheme.shapes.large,
                tonalElevation = 6.dp,
                modifier = Modifier.padding(16.dp).windowInsetsPadding(WindowInsets.navigationBars),
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { selection = emptySet() }) { Icon(Icons.Filled.Close, stringResource(R.string.cancel)) }
                    Text(
                        stringResource(R.string.selected_n, selection.size),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Button(onClick = { naming = true }, enabled = selection.size >= 2) {
                        Text(stringResource(R.string.sync_lamps))
                    }
                }
            }
        }
    }

    if (naming) {
        var name by remember { mutableStateOf("") }
        val defaultName = stringResource(R.string.group_n, groups.size + 1)
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text(stringResource(R.string.new_group)) },
            text = {
                Column {
                    Text(stringResource(R.string.new_group_text), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(stringResource(R.string.name)) })
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val members = selection.toList()
                    members.forEach(manager::connect)
                    val g = manager.createGroup(name.ifBlank { defaultName }, members)
                    naming = false; selection = emptySet()
                    go(Screen.Group(g.id))
                }) { Text(stringResource(R.string.create)) }
            },
            dismissButton = { TextButton(onClick = { naming = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

private fun Set<String>.toggle(a: String) = if (a in this) this - a else this + a

@Composable
private fun SectionTitle(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 8.dp, top = 12.dp),
    )
}

@Composable
private fun ScanHero(scanning: Boolean, count: Int, onScan: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            ScanSun(active = scanning, size = 88.dp)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(if (scanning) R.string.searching else R.string.search_title),
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    stringResource(R.string.lamps_nearby, count),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(10.dp))
                FilledTonalButton(onClick = onScan) {
                    Text(stringResource(if (scanning) R.string.stop else R.string.search))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LampCard(
    r: Row,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onPower: (Boolean) -> Unit,
    onConnect: () -> Unit,
) {
    // A lamp appearing for the first time pops in with the "sunrise" rings.
    val fresh = remember(r.address) { r.found != null && System.currentTimeMillis() - r.found.firstSeen < 3000 }
    var shown by remember(r.address) { mutableStateOf(!fresh) }
    androidx.compose.runtime.LaunchedEffect(r.address) { shown = true }
    val s = r.state?.status
    val link = r.state?.link ?: LinkState.DISCONNECTED

    AnimatedVisibility(
        visible = shown,
        enter = scaleIn(initialScale = 0.85f, animationSpec = spring(Spring.DampingRatioMediumBouncy)) + fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
        modifier = modifier,
    ) {
        Card(
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(
                containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
            ),
            border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
            modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).combinedClickable(onClick = onClick, onLongClick = onLongClick),
        ) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(contentAlignment = Alignment.Center) {
                    LampGlow(
                        on = s?.lightOn == true || s?.strobeActive == true,
                        warm = s?.warm ?: 60, cool = s?.cool ?: 0,
                        size = 64.dp, appear = fresh,
                        blink = if (s?.strobeActive == true) strobeBlink(s.strobeOnIndex, s.strobeOffIndex) else null,
                        inRange = r.found != null || link != LinkState.DISCONNECTED,
                    )
                    if (selected) Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp).align(Alignment.BottomEnd).clip(CircleShape))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(r.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        subtitle(r, link),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                when (link) {
                    LinkState.CONNECTED -> Switch(
                        checked = s?.lightOn == true,
                        onCheckedChange = onPower,
                        colors = SwitchDefaults.colors(checkedTrackColor = MaterialTheme.colorScheme.primary),
                    )
                    LinkState.CONNECTING -> Text(stringResource(R.string.connecting), style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary)
                    LinkState.DISCONNECTED -> TextButton(onClick = onConnect) { Text(stringResource(R.string.connect)) }
                }
            }
        }
    }
}

@Composable
private fun subtitle(r: Row, link: LinkState): String {
    val s = r.state?.status
    return when {
        link == LinkState.CONNECTED && s != null -> buildString {
            append(stringResource(R.string.battery_n, s.battery))
            if (s.charging) append(" · ").append(stringResource(R.string.charging))
            if (s.lightOn) append(" · ${s.warm}% / ${s.cool}%")
            if (s.strobeActive) append(" · ").append(stringResource(R.string.strobe))
        }
        link == LinkState.CONNECTED -> stringResource(R.string.connected)
        r.found != null -> stringResource(R.string.signal_n, r.found.rssi)
        else -> stringResource(R.string.not_in_range)
    }
}

@Composable
private fun GroupCard(
    g: LampGroup,
    states: Map<String, LampState>,
    label: (String) -> String,
    onClick: () -> Unit,
    onPower: (Boolean) -> Unit,
) {
    val connected = g.members.count { states[it]?.link == LinkState.CONNECTED }
    val anyOn = g.members.any { states[it]?.status?.lightOn == true }
    Card(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(76.dp).height(64.dp)) {
                g.members.take(3).forEachIndexed { i, a ->
                    val s = states[a]?.status
                    LampGlow(
                        on = s?.lightOn == true, warm = s?.warm ?: 60, cool = s?.cool ?: 0, size = 48.dp,
                        modifier = Modifier.padding(start = (i * 14).dp, top = if (i % 2 == 0) 0.dp else 14.dp),
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(g.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                Text(
                    g.members.joinToString(" · ") { label(it) },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.75f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(R.string.connected_of, connected, g.members.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.75f),
                )
            }
            Switch(checked = anyOn, onCheckedChange = onPower, enabled = connected > 0)
        }
    }
}
