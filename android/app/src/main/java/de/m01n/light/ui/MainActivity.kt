package de.m01n.light.ui

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import de.m01n.light.R
import de.m01n.light.ble.DebugLog
import de.m01n.light.ble.LampManager

class M01NApp : Application() {
    lateinit var manager: LampManager
        private set

    override fun onCreate() {
        super.onCreate()
        manager = LampManager(this)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { CrashStore.save(this, e) }
            previous?.uncaughtException(t, e)
        }
        CrashStore.load(this)?.let { DebugLog.error("previous crash:\n$it") }
    }
}

/** Where the user is. Kept as a string so it survives configuration changes. */
sealed class Screen {
    data object Home : Screen()
    data class Lamp(val address: String) : Screen()
    data class Group(val id: String) : Screen()
    data object Debug : Screen()

    fun encode() = when (this) {
        Home -> "home"; Debug -> "debug"; is Lamp -> "lamp:$address"; is Group -> "group:$id"
    }

    companion object {
        fun decode(s: String): Screen = when {
            s.startsWith("lamp:") -> Lamp(s.removePrefix("lamp:"))
            s.startsWith("group:") -> Group(s.removePrefix("group:"))
            s == "debug" -> Debug
            else -> Home
        }
    }
}

class MainActivity : ComponentActivity() {
    private val manager get() = (application as M01NApp).manager

    override fun onStart() {
        super.onStart()
        if (requiredPermissions().all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) manager.onForeground()
    }

    override fun onStop() {
        super.onStop()
        manager.onBackground()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            M01NTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    PermissionGate { AppRoot(manager) }
                }
            }
        }
    }
}

fun requiredPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

@Composable
private fun PermissionGate(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    fun granted() = requiredPermissions().all {
        ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED
    }
    var ok by remember { mutableStateOf(granted()) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        ok = granted()
    }
    if (ok) { content(); return }
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ScanSun(active = true, size = 160.dp)
        Spacer(Modifier.height(24.dp))
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.permission_text),
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = { launcher.launch(requiredPermissions()) }) { Text(stringResource(R.string.permission_button)) }
    }
}

@Composable
private fun AppRoot(manager: LampManager) {
    var route by rememberSaveable { mutableStateOf(Screen.Home.encode()) }
    val screen = Screen.decode(route)
    val go: (Screen) -> Unit = { route = it.encode() }
    val enableBt = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (manager.bluetoothOn) { manager.connectKnown(); manager.startScan() }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (!manager.bluetoothOn) {
            runCatching { enableBt.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }
        } else {
            manager.connectKnown()
            manager.startScan()
        }
    }
    BackHandler(enabled = screen != Screen.Home) { go(Screen.Home) }
    AnimatedContent(
        targetState = screen,
        transitionSpec = {
            if (targetState == Screen.Home) {
                (slideInHorizontally { -it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { it / 3 } + fadeOut())
            } else {
                (slideInHorizontally { it / 3 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 4 } + fadeOut())
            }
        },
        label = "nav",
    ) { s ->
        when (s) {
            Screen.Home -> HomeScreen(manager, go)
            is Screen.Lamp -> ControlScreen(manager, listOf(s.address), groupId = null, go = go)
            is Screen.Group -> {
                val g = manager.groups.value.firstOrNull { it.id == s.id }
                if (g == null) HomeScreen(manager, go) else ControlScreen(manager, g.members, groupId = g.id, go = go)
            }
            Screen.Debug -> DebugScreen(manager, go)
        }
    }
}
