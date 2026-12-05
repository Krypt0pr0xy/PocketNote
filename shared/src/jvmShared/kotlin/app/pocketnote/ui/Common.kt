package app.pocketnote.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Farben für Notizbücher (Index wird gespeichert). */
val NotebookColors = listOf(
    Color(0xFF3D5CFF), Color(0xFFD9481F), Color(0xFF2EA66F), Color(0xFF9C4DCC),
    Color(0xFFE0A100), Color(0xFF2A9DB0), Color(0xFFD6336C), Color(0xFF6B7280),
)

fun nbColor(i: Int) = NotebookColors[((i % NotebookColors.size) + NotebookColors.size) % NotebookColors.size]

@Composable
fun Header(t: String, modifier: Modifier = Modifier) {
    Text(t, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, modifier = modifier)
}

@Composable
fun Hint(t: String, modifier: Modifier = Modifier) {
    Text(t, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
}

@Composable
fun Toggle(title: String, sub: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value, role = Role.Switch, onValueChange = onChange).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (sub.isNotEmpty()) Hint(sub)
        }
        Switch(checked = value, onCheckedChange = null)
    }
}

@Composable
fun Dot(color: Color, size: Int = 10) {
    Box(Modifier.size(size.dp).background(color, CircleShape))
}

@Composable
fun EmptyHint(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Dialog mit einem Textfeld (Name eingeben, umbenennen). */
@Composable
fun TextDialog(title: String, initial: String = "", label: String = "Name", confirm: String = "OK", onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var t by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(t, { t = it }, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton(onClick = { onOk(t); onDismiss() }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onDismiss: () -> Unit, onOk: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = { onOk(); onDismiss() }) { Text(confirm, color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

/** Farbauswahl für Notizbücher. */
@Composable
fun ColorPicker(selected: Int, onPick: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NotebookColors.forEachIndexed { i, c ->
            Box(
                Modifier.size(if (i == selected) 30.dp else 24.dp).background(c, CircleShape).clickable { onPick(i) },
            )
        }
    }
}

private val dateFmt = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMAN)

fun fmtTime(t: Long): String {
    if (t <= 1) return "–"
    val d = System.currentTimeMillis() - t
    return when {
        d < 0 -> dateFmt.format(Date(t))
        d < 60_000 -> "gerade eben"
        d < 3_600_000 -> "vor ${d / 60_000} Min."
        d < 86_400_000 -> "vor ${d / 3_600_000} Std."
        else -> dateFmt.format(Date(t))
    }
}
