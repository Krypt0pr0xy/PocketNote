package app.pocketnote

import androidx.compose.runtime.Composable

/** System-Zurück (Android-Taste / Geste; PC: Esc wird im Fenster behandelt). */
@Composable
expect fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit)

/** Installierte App-Version, z. B. "0.1.0" (leer, wenn unbekannt). */
@Composable
expect fun appVersion(): String

/**
 * Selbst-Update aus dem GitHub-Branch "apk" (version.json). [auto]: stille Prüfung beim Start,
 * Dialog nur bei neuer Version; sonst ein Button für die Einstellungen.
 */
@Composable
expect fun UpdateCheck(auto: Boolean)
