package dev.local.physicstoolbox.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import dev.local.physicstoolbox.core.recording.SampleSeries
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Records a tool's readings and exports them as CSV. */
class Recorder(val name: String, columns: List<String>, var minimumInterval: Double = 0.0) {
    var isRecording by mutableStateOf(false)
        private set
    var rows by mutableIntStateOf(0)
        private set
    var duration by mutableDoubleStateOf(0.0)
        private set
    var exportFile by mutableStateOf<File?>(null)
        private set
    private var series = SampleSeries(columns)
    private var startTime: Double? = null
    private var lastTime = Double.NEGATIVE_INFINITY

    fun start() {
        series = SampleSeries(series.columns)
        rows = 0
        duration = 0.0
        exportFile = null
        startTime = null
        lastTime = Double.NEGATIVE_INFINITY
        isRecording = true
    }

    fun stop(context: Context) {
        isRecording = false
        writeFile(context)
    }

    /** [time] is any monotonic clock in seconds; rows are stored relative to the first one. */
    fun append(time: Double, vararg values: Double) {
        if (!isRecording) return
        val t0 = startTime ?: time
        startTime = t0
        val t = time - t0
        if (t - lastTime < minimumInterval) return
        lastTime = t
        series.append(t, values)
        rows = series.count
        duration = t
    }

    private fun writeFile(context: Context) {
        if (series.count == 0) return
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, "$name-$stamp.csv")
        exportFile = runCatching { file.writeText(series.csv()); file }.getOrNull()
    }
}

fun shareFile(context: Context, file: File, mime: String = "text/csv") {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, file.name))
}

/** Record / stop / share controls for a tool. */
@Composable
fun RecordControls(recorder: Recorder) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(
            onClick = { if (recorder.isRecording) recorder.stop(context) else recorder.start() },
            colors = if (recorder.isRecording) ButtonDefaults.buttonColors(containerColor = Palette.red) else ButtonDefaults.buttonColors(),
        ) {
            Icon(if (recorder.isRecording) Icons.Filled.Stop else Icons.Filled.FiberManualRecord, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (recorder.isRecording) tr("Stop") else tr("Record"))
        }
        Column(Modifier.weight(1f)) {
            Text(trf("%s rows", recorder.rows), style = MaterialTheme.typography.labelMedium)
            Text("${recorder.duration.fixed(1)} s", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val file = recorder.exportFile
        if (file != null && !recorder.isRecording) {
            OutlinedButton(onClick = { shareFile(context, file) }) {
                Icon(Icons.Filled.Share, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("CSV")
            }
        }
    }
}
