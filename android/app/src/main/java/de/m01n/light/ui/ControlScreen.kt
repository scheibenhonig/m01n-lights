package de.m01n.light.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.m01n.light.R
import de.m01n.light.ble.LampManager
import de.m01n.light.ble.LinkState
import de.m01n.light.protocol.Protocol
import kotlin.math.roundToInt

val STROBE_LABELS = listOf("1/100 s", "1/20 s", "1/10 s", "1/2 s", "1 s", "2 s", "3 s", "4 s")

/** Controls one lamp ([groupId] == null) or a group. Commands go to every target lamp. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ControlScreen(manager: LampManager, initialTargets: List<String>, groupId: String?, go: (Screen) -> Unit) {
    val states by manager.states.collectAsState()
    val known by manager.known.collectAsState()
    val groups by manager.groups.collectAsState()
    val group = groups.firstOrNull { it.id == groupId }
    val targets = group?.members ?: initialTargets
    val isGroup = groupId != null

    LaunchedEffect(targets) { targets.forEach(manager::connect) }

    val lead = targets.mapNotNull { states[it] }.firstOrNull { it.status != null }
    val s = lead?.status
    val connected = targets.count { states[it]?.link == LinkState.CONNECTED }
    val title = group?.name ?: manager.label(targets.first())

    // Slider values follow the lamp unless the user moved them in the last moments.
    var warm by remember { mutableIntStateOf(s?.warm ?: 50) }
    var cool by remember { mutableIntStateOf(s?.cool ?: 0) }
    var touched by remember { mutableLongStateOf(0L) }
    LaunchedEffect(s?.warm, s?.cool) {
        if (s != null && System.currentTimeMillis() - touched > 1500) { warm = s.warm; cool = s.cool }
    }

    var strobeOn by remember { mutableIntStateOf(s?.strobeOnIndex ?: 3) }
    var strobeOff by remember { mutableIntStateOf(s?.strobeOffIndex ?: 3) }
    val boostUntil by manager.boostUntil.collectAsState()
    val boosted = targets.any { states[it]?.status?.boost == true || it in boostUntil }
    var boostSeconds by remember { mutableIntStateOf(60) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(boosted) { while (boosted) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(500) } }
    val boostLeft = targets.mapNotNull { boostUntil[it] }.maxOrNull()?.let { ((it - now) / 1000).coerceAtLeast(0) }
    val strobeActive = if (isGroup) targets.any { states[it]?.status?.strobeActive == true } else s?.strobeActive == true
    val lightOn = if (isGroup) targets.any { states[it]?.status?.lightOn == true } else s?.lightOn == true

    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.statusBars).windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            IconButton(onClick = { go(Screen.Home) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Text(
                    if (isGroup) stringResource(R.string.connected_of, connected, targets.size)
                    else stringResource(when (lead?.link) {
                        LinkState.CONNECTED -> R.string.connected
                        LinkState.CONNECTING -> R.string.connecting
                        else -> R.string.not_connected
                    }),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = { renaming = true }) { Text(stringResource(R.string.rename)) }
        }

        // the lamp(s): tap to switch
        val toggle = { manager.power(targets, !lightOn) }
        Box(
            Modifier.fillMaxWidth().height(250.dp).clickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = toggle,
            ),
            contentAlignment = Alignment.Center,
        ) {
            if (isGroup && targets.size > 1) {
                Row(horizontalArrangement = Arrangement.spacedBy((-48).dp)) {
                    targets.take(4).forEach { a ->
                        val st = states[a]?.status
                        LampGlow(st?.lightOn == true || st?.strobeActive == true, st?.warm ?: warm, st?.cool ?: cool,
                            size = (440 / targets.size.coerceIn(2, 4)).dp,
                            blink = if (strobeActive) strobeBlink(strobeOn, strobeOff) else null, boost = boosted)
                    }
                }
            } else {
                LampGlow(lightOn || strobeActive, warm, cool, size = 250.dp,
                    blink = if (strobeActive) strobeBlink(strobeOn, strobeOff) else null, boost = boosted)
            }
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (lightOn) {
                Button(onClick = toggle, modifier = Modifier.width(180.dp).height(56.dp)) {
                    Text(stringResource(R.string.off), style = MaterialTheme.typography.titleMedium)
                }
            } else {
                FilledTonalButton(onClick = toggle, modifier = Modifier.width(180.dp).height(56.dp)) {
                    Text(stringResource(R.string.on), style = MaterialTheme.typography.titleMedium)
                }
            }
        }

        Section {
            LightSlider(stringResource(R.string.warm_white), warm, LampColors.Warm) {
                warm = it; touched = System.currentTimeMillis(); manager.warm(targets, it)
            }
            LightSlider(stringResource(R.string.cool_white), cool, LampColors.Cool) {
                cool = it; touched = System.currentTimeMillis(); manager.cool(targets, it)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                listOf(
                    R.string.preset_candle to (15 to 0), R.string.preset_warm to (100 to 0),
                    R.string.preset_neutral to (60 to 60), R.string.preset_cool to (0 to 100), R.string.preset_max to (100 to 100),
                ).forEach { (label, v) ->
                    OutlinedButton(onClick = {
                        warm = v.first; cool = v.second; touched = System.currentTimeMillis()
                        manager.warm(targets, v.first); manager.cool(targets, v.second)
                    }) { Text(stringResource(label)) }
                }
            }
        }

        Section {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.boost), style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (boosted && boostLeft != null) stringResource(R.string.boost_off_in, boostLeft)
                        else stringResource(R.string.boost_text),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (boosted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(boosted, { on -> manager.boost(targets, on, boostSeconds) })
            }
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.boost_duration), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(30 to "30 s", 60 to "1 min", 120 to "2 min").forEach { (sec, label) ->
                    FilterChip(
                        selected = boostSeconds == sec,
                        onClick = { boostSeconds = sec; if (boosted) manager.boost(targets, true, sec) },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    )
                }
            }
        }

        Section {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.strobe), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.strobe_text), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(strobeActive, { on -> manager.strobe(targets, on, strobeOn, strobeOff) })
            }
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.flash_time), style = MaterialTheme.typography.labelLarge)
            TimeChips(strobeOn) {
                strobeOn = it; if (strobeActive) manager.strobe(targets, true, strobeOn, strobeOff)
            }
            Text(stringResource(R.string.dark_time), style = MaterialTheme.typography.labelLarge)
            TimeChips(strobeOff) {
                strobeOff = it; if (strobeActive) manager.strobe(targets, true, strobeOn, strobeOff)
            }
        }

        if (isGroup) {
            Section {
                Text(stringResource(R.string.members), style = MaterialTheme.typography.titleMedium)
                targets.forEach { a ->
                    val st = states[a]
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                        LampGlow(st?.status?.lightOn == true, st?.status?.warm ?: 60, st?.status?.cool ?: 0, size = 36.dp)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(manager.label(a))
                            Text(
                                st?.status?.let { stringResource(R.string.battery_n, it.battery) }
                                    ?: stringResource(if (st?.link == LinkState.CONNECTING) R.string.connecting else R.string.not_connected),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { go(Screen.Lamp(a)) }) { Text(stringResource(R.string.open)) }
                    }
                }
            }
        } else if (lead != null) {
            Section {
                Text(stringResource(R.string.info), style = MaterialTheme.typography.titleMedium)
                InfoLine(stringResource(R.string.battery), s?.let { "${it.battery} %" + if (it.charging) " · " + stringResource(R.string.charging) else "" } ?: "–")
                InfoLine(stringResource(R.string.firmware), lead.firmware ?: "–")
                InfoLine(stringResource(R.string.address), lead.address)
                InfoLine("Boost", s?.boost?.let { stringResource(if (it) R.string.on else R.string.off) } ?: "–")
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 16.dp)) {
            if (!isGroup) {
                OutlinedButton(onClick = {
                    if (lead?.link == LinkState.DISCONNECTED || lead == null) manager.connect(targets.first())
                    else manager.disconnect(targets.first())
                }) { Text(stringResource(if (lead?.link == LinkState.CONNECTED) R.string.disconnect else R.string.connect)) }
            }
            TextButton(onClick = { confirmDelete = true }) {
                Text(stringResource(if (isGroup) R.string.delete_group else R.string.forget_lamp), color = MaterialTheme.colorScheme.error)
            }
        }
    }

    if (renaming) {
        var name by remember { mutableStateOf(title) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text(stringResource(R.string.rename)) },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    if (group != null) manager.updateGroup(group.copy(name = name.ifBlank { group.name }))
                    else manager.rename(targets.first(), name)
                    renaming = false
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(if (isGroup) R.string.delete_group else R.string.forget_lamp)) },
            text = { Text(stringResource(if (isGroup) R.string.delete_group_text else R.string.forget_lamp_text)) },
            confirmButton = {
                TextButton(onClick = {
                    if (groupId != null) manager.deleteGroup(groupId) else manager.forget(targets.first())
                    confirmDelete = false; go(Screen.Home)
                }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun Section(content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
    ) { Column(Modifier.padding(16.dp)) { content() } }
}

@Composable
private fun LightSlider(label: String, value: Int, color: Color, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.dp)) { LampGlow(true, if (color == LampColors.Warm) 100 else 0, if (color == LampColors.Cool) 100 else 0, 12.dp) }
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        Text("$value %", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    }
    Slider(
        value = value.toFloat(),
        onValueChange = { onChange(it.roundToInt()) },
        valueRange = 0f..100f,
        colors = SliderDefaults.colors(
            thumbColor = color, activeTrackColor = color,
            inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        ),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TimeChips(selected: Int, onSelect: (Int) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Protocol.STROBE_TIMES.indices.forEach { i ->
            FilterChip(
                selected = i == selected,
                onClick = { onSelect(i) },
                label = { Text(STROBE_LABELS[i]) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                ),
            )
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value)
    }
}
