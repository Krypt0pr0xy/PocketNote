package app.pocketnote.data

import kotlinx.serialization.Serializable

enum class Kind { NOTEBOOK, PAGE }

/**
 * Ein Notizbuch oder eine Seite. Seiten hängen an einem Notizbuch oder (Unterseite) an einer anderen Seite.
 * [vv] ist der Versionsvektor (Gerät -> Zähler): damit erkennt der Sync, welche Fassung neuer ist
 * oder ob zwei Geräte gleichzeitig geändert haben (dann entsteht eine Konfliktkopie, nichts geht verloren).
 */
@Serializable
data class Item(
    val id: String,
    val kind: Kind,
    val parent: String? = null,
    val title: String = "",
    val body: String = "",
    val color: Int = 0,
    val pinned: Boolean = false,
    val order: Double = 0.0,
    val created: Long = 0,
    val modified: Long = 0,
    /** Gerät der letzten Änderung (nur Anzeige). */
    val by: String = "",
    val deleted: Boolean = false,
    val vv: Map<String, Long> = emptyMap(),
)

/** Vergleich zweier Versionsvektoren. */
enum class Order { EQUAL, BEFORE, AFTER, CONCURRENT }

fun compareVv(a: Map<String, Long>, b: Map<String, Long>): Order {
    var less = false; var more = false
    for (k in a.keys + b.keys) {
        val x = a[k] ?: 0; val y = b[k] ?: 0
        if (x < y) less = true
        if (x > y) more = true
    }
    return when {
        less && more -> Order.CONCURRENT
        less -> Order.BEFORE
        more -> Order.AFTER
        else -> Order.EQUAL
    }
}

fun mergeVv(a: Map<String, Long>, b: Map<String, Long>): Map<String, Long> =
    (a.keys + b.keys).associateWith { maxOf(a[it] ?: 0, b[it] ?: 0) }

enum class ThemeMode(val label: String) { SYSTEM("System"), LIGHT("Hell"), DARK("Dunkel") }

enum class ThemeStyle(val label: String) { KONTRAST("Kontrast"), FEUILLETON("Feuilleton"), MAGAZIN("Magazin"), TERMINAL("Terminal") }

@Serializable
data class Settings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val style: ThemeStyle = ThemeStyle.KONTRAST,
    val syncEnabled: Boolean = true,
    /** Seiten im Lesemodus öffnen (sonst direkt im Editor). */
    val openInReadMode: Boolean = false,
    val monoEditor: Boolean = false,
    val autoCorrect: Boolean = true,
    val textScale: Float = 1f,
    /** Feste Adressen anderer eigener Geräte ("192.168.1.20" oder "host:48231"), falls Broadcasts im Netz gesperrt sind. */
    val manualPeers: List<String> = emptyList(),
    /** PC: Seitenleiste (Notizbücher) und Seitenspalte eingeklappt. */
    val sidebarCollapsed: Boolean = false,
    val pagesCollapsed: Boolean = false,
    /** Seiten, deren Unterseiten zugeklappt sind. */
    val collapsedPages: Set<String> = emptySet(),
    /** Updates im Hintergrund laden (PC) bzw. beim Start anbieten. */
    val autoUpdate: Boolean = true,
)

/**
 * Der Tresor gehört einer Person. Alle ihre Geräte kennen denselben geheimen [key] (32 Byte, Base64);
 * nur Geräte mit diesem Schlüssel erkennen sich im Netzwerk und können synchronisieren.
 */
@Serializable
data class Vault(val key: String, val name: String = "Meine Notizen", val createdAt: Long = 0)

@Serializable
data class DeviceInfo(val id: String, val name: String)

/** Ein anderes Gerät derselben Person. */
@Serializable
data class Peer(
    val id: String,
    val name: String = "",
    val lastSeen: Long = 0,
    val lastSync: Long = 0,
    val address: String = "",
    val platform: String = "",
)
