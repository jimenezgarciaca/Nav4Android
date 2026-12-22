package io.github.jimenezgarciaca.nav4android.crash

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity
import io.github.jimenezgarciaca.nav4android.ui.theme.ScreenTheme
import kotlin.system.exitProcess

/** Pantalla tras un cierre: el informe, y botones para compartirlo, copiarlo o volver a abrir la app. */
class CrashActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val report = CrashHandler.readReport(this) ?: getString(R.string.crash_no_report)
        // Sin activity-compose: ComposeView con setContentView (la actividad pone los propietarios de la vista).
        setContentView(ComposeView(this).apply { setContent {
            ScreenTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(R.string.ca_info_title), style = MaterialTheme.typography.headlineSmall)
                        Text(stringResource(R.string.crash_explanation), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.small,
                            modifier = Modifier.weight(1f).fillMaxWidth()) {
                            Text(report, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp,
                                modifier = Modifier.verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).padding(8.dp))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { share(report) }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.ca_export_button_share)) }
                            OutlinedButton(onClick = { copy(report) }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.ca_export_button_copy)) }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = ::close, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.ca_info_button_close)) }
                            Button(onClick = ::restart, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.ca_info_button_restart)) }
                        }
                    }
                }
            }
        } })
    }

    private fun share(report: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report)
        startActivity(Intent.createChooser(send, null))
    }

    private fun copy(report: String) {
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Nav4Android", report))
        Toast.makeText(this, R.string.ca_export_toast_log_copied_to_clipboard, Toast.LENGTH_SHORT).show()
    }

    private fun restart() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
        exitProcess(0)
    }

    private fun close() {
        finishAndRemoveTask()
        exitProcess(0)
    }
}
