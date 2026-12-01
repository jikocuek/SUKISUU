package me.weishu.kernelsu.shizuku

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Entry screen of the non-root build: Shizuku activation plus a small shell toolbox. */
class ShizukuActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ShizukuClient.init(applicationContext)
        enableEdgeToEdge()
        setContent {
            val context = LocalContext.current
            val scheme = if (isSystemInDarkTheme()) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            MaterialTheme(colorScheme = scheme) {
                Surface(modifier = Modifier.fillMaxSize()) { ShizukuScreen() }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        ShizukuClient.refresh()
    }
}

@Composable
private fun ShizukuScreen() {
    val context = LocalContext.current
    val state by ShizukuClient.state.collectAsState()
    val scope = rememberCoroutineScope()
    var command by remember { mutableStateOf("id") }
    var output by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun run(cmd: String) {
        if (busy) return
        busy = true
        scope.launch {
            val r = ShizukuClient.exec(cmd)
            output = buildString {
                append("$ ").append(cmd).append('\n')
                append(r.out)
                if (r.err.isNotBlank()) append(r.err)
                append("[exit ").append(r.code).append(']')
            }
            busy = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("FinaSU", style = MaterialTheme.typography.headlineMedium)
        Text("Mode non-root, diaktifkan lewat izin Shizuku", style = MaterialTheme.typography.bodyMedium)

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Status Shizuku", style = MaterialTheme.typography.titleMedium)
                Text("Terpasang: " + if (state.installed || state.running) "ya" else "belum")
                Text("Berjalan: " + if (state.running) "ya" else "belum")
                Text("Izin untuk FinaSU: " + if (state.granted) "diberikan" else "belum")
                if (state.running) {
                    val mode = when (state.serverUid) {
                        0 -> "root"
                        2000 -> "adb (shell)"
                        else -> state.serverUid.toString()
                    }
                    Text("Server: $mode, versi ${state.serverVersion}")
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Aktivasi", style = MaterialTheme.typography.titleMedium)
                when {
                    state.granted -> Text("Shizuku aktif. FinaSU sudah bisa menjalankan perintah level shell.")
                    state.running -> {
                        Text("Shizuku sudah berjalan. Berikan izin agar FinaSU bisa memakainya.")
                        Button(onClick = { ShizukuClient.requestPermission() }) { Text("Beri izin Shizuku") }
                    }
                    state.installed -> {
                        Text("Shizuku terpasang tapi belum berjalan. Buka Shizuku lalu mulai lewat Debug nirkabel (atau root).")
                        Button(onClick = {
                            context.packageManager.getLaunchIntentForPackage(ShizukuClient.SHIZUKU_PACKAGE)
                                ?.let { context.startActivity(it) }
                        }) { Text("Buka Shizuku") }
                    }
                    else -> {
                        Text("Pasang aplikasi Shizuku dulu, lalu jalankan.")
                        Button(onClick = {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/"))
                            )
                        }) { Text("Unduh Shizuku") }
                    }
                }
                OutlinedButton(onClick = { ShizukuClient.refresh() }) { Text("Segarkan status") }
            }
        }

        if (state.granted) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Perintah shell", style = MaterialTheme.typography.titleMedium)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(
                            "id",
                            "getprop ro.build.version.release",
                            "pm list packages -3",
                            "dumpsys battery",
                        ).forEach { preset ->
                            AssistChip(onClick = { command = preset }, label = { Text(preset) })
                        }
                    }
                    OutlinedTextField(
                        value = command,
                        onValueChange = { command = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Perintah") },
                    )
                    Button(enabled = !busy && command.isNotBlank(), onClick = { run(command) }) {
                        Text(if (busy) "Menjalankan..." else "Jalankan")
                    }
                    if (output.isNotEmpty()) {
                        SelectionContainer {
                            Text(
                                output,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Catatan", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Fitur berbasis kernel (su, modul, Zygisk, SUSFS, App Profile) hanya tersedia di perangkat " +
                        "yang kernelnya sudah dipasangi FinaSU. Tanpa itu, FinaSU berjalan di mode non-root " +
                        "dengan hak akses level shell dari Shizuku.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}
