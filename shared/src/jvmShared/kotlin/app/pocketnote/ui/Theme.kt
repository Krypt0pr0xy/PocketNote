package app.pocketnote.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.text.TextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.pocketnote.data.ThemeStyle

/** Darstellungs-Stil (gleich wie in allen Pocket-Apps): Farben, Schriften, Kartenform, Etiketten und Kopfzeile. */
enum class ListLayout { CARD, LIST, STRIPE }
enum class TagLook { SOFT, SOLID, TEXT, BRACKET }
enum class RankLook { PLAIN, PADDED, BIG, BADGE }

class StyleSpec(
    val light: ColorScheme, val dark: ColorScheme, val radius: Int,
    val font: FontFamily = FontFamily.Default, val headlineFont: FontFamily = font,
    val titleWeight: FontWeight = FontWeight.SemiBold, val titleSize: Int = 16,
    val layout: ListLayout = ListLayout.CARD, val border: Boolean = false, val tintCards: Boolean = false,
    val tags: TagLook = TagLook.SOFT, val rank: RankLook = RankLook.PLAIN, val filledHeader: Boolean = false,
)

/** Hacker: phosphor green on black, monospace everywhere, [tags], 01 02 03. */
private val Terminal = StyleSpec(
    dark = darkColorScheme(
        primary = Color(0xFF39FF88), onPrimary = Color(0xFF00210E), secondary = Color(0xFFFFC23D),
        background = Color(0xFF050806), surface = Color(0xFF050806), surfaceVariant = Color(0xFF0E1611),
        surfaceContainer = Color(0xFF08100B), surfaceContainerHigh = Color(0xFF0F1A13),
        onBackground = Color(0xFFC8F5D6), onSurface = Color(0xFFC8F5D6), onSurfaceVariant = Color(0xFF6FA583),
        outline = Color(0xFF1F5A35), outlineVariant = Color(0xFF15361F),
    ),
    light = lightColorScheme(
        primary = Color(0xFF0B7A3B), onPrimary = Color.White, secondary = Color(0xFF9A6A00),
        background = Color(0xFFEFF3EC), surface = Color(0xFFEFF3EC), surfaceVariant = Color(0xFFE0E8DC),
        surfaceContainer = Color(0xFFF7FAF5), surfaceContainerHigh = Color(0xFFE3EBDF),
        onBackground = Color(0xFF0D2416), onSurface = Color(0xFF0D2416), onSurfaceVariant = Color(0xFF4A6655),
        outline = Color(0xFF8DB09A), outlineVariant = Color(0xFFC4D6C9),
    ),
    radius = 0, font = FontFamily.Monospace, titleWeight = FontWeight.Medium, titleSize = 15,
    border = true, tags = TagLook.BRACKET, rank = RankLook.PADDED,
)

/** Editorial: no cards, hairline rules, large serif headlines, plain small-caps labels. */
private val Feuilleton = StyleSpec(
    light = lightColorScheme(
        primary = Color(0xFF8C1C13), onPrimary = Color.White, secondary = Color(0xFF8C1C13),
        background = Color(0xFFFCFBF8), surface = Color(0xFFFCFBF8), surfaceVariant = Color(0xFFF0EEE8),
        surfaceContainer = Color(0xFFFCFBF8), surfaceContainerHigh = Color(0xFFF1EFEA),
        onBackground = Color(0xFF141414), onSurface = Color(0xFF141414), onSurfaceVariant = Color(0xFF6B6B6B),
        outline = Color(0xFFBDBAB2), outlineVariant = Color(0xFFE2DFD8),
    ),
    dark = darkColorScheme(
        primary = Color(0xFFE8A598), onPrimary = Color(0xFF2A0804), secondary = Color(0xFFE8A598),
        background = Color(0xFF121212), surface = Color(0xFF121212), surfaceVariant = Color(0xFF1E1E1E),
        surfaceContainer = Color(0xFF121212), surfaceContainerHigh = Color(0xFF1F1F1F),
        onBackground = Color(0xFFECE9E2), onSurface = Color(0xFFECE9E2), onSurfaceVariant = Color(0xFF9C9890),
        outline = Color(0xFF4A4843), outlineVariant = Color(0xFF2C2B28),
    ),
    radius = 0, headlineFont = FontFamily.Serif, titleWeight = FontWeight.Bold, titleSize = 20,
    layout = ListLayout.LIST, tags = TagLook.TEXT, rank = RankLook.BIG,
)

/** Bold: strong blue header, category stripe on every card, heavy sans titles, solid tags. */
private val Kontrast = StyleSpec(
    light = lightColorScheme(
        primary = Color(0xFF1739C9), onPrimary = Color.White, secondary = Color(0xFFFF5A1F),
        background = Color(0xFFE9ECF2), surface = Color(0xFFE9ECF2), surfaceVariant = Color(0xFFDDE1EA),
        surfaceContainer = Color(0xFFFFFFFF), surfaceContainerHigh = Color(0xFFE1E5EE),
        onBackground = Color(0xFF0B0F1A), onSurface = Color(0xFF0B0F1A), onSurfaceVariant = Color(0xFF4E5566),
        outline = Color(0xFFA9B0BF), outlineVariant = Color(0xFFD3D8E2),
    ),
    dark = darkColorScheme(
        primary = Color(0xFF3D5CFF), onPrimary = Color.White, secondary = Color(0xFFFF7A45),
        background = Color(0xFF0B0D14), surface = Color(0xFF0B0D14), surfaceVariant = Color(0xFF191D2A),
        surfaceContainer = Color(0xFF151927), surfaceContainerHigh = Color(0xFF1C2131),
        onBackground = Color(0xFFF1F3F9), onSurface = Color(0xFFF1F3F9), onSurfaceVariant = Color(0xFFA0A7BA),
        outline = Color(0xFF353C52), outlineVariant = Color(0xFF242A3B),
    ),
    radius = 4, titleWeight = FontWeight.ExtraBold, titleSize = 17,
    layout = ListLayout.STRIPE, tags = TagLook.SOLID, filledHeader = true,
)

/** Magazine: big rounded cards tinted by topic, number badges, warm coral accent. */
private val Magazin = StyleSpec(
    light = lightColorScheme(
        primary = Color(0xFFD9481F), onPrimary = Color.White, secondary = Color(0xFF2A7F8F),
        background = Color(0xFFFBF6EF), surface = Color(0xFFFBF6EF), surfaceVariant = Color(0xFFF1E9DE),
        surfaceContainer = Color(0xFFFFFFFF), surfaceContainerHigh = Color(0xFFF3ECE2),
        onBackground = Color(0xFF2B211B), onSurface = Color(0xFF2B211B), onSurfaceVariant = Color(0xFF7A6B60),
        outline = Color(0xFFCDBFAF), outlineVariant = Color(0xFFE8DED1),
    ),
    dark = darkColorScheme(
        primary = Color(0xFFFF8A65), onPrimary = Color(0xFF3A0D00), secondary = Color(0xFF6CC5D4),
        background = Color(0xFF1A1512), surface = Color(0xFF1A1512), surfaceVariant = Color(0xFF2A221D),
        surfaceContainer = Color(0xFF241D19), surfaceContainerHigh = Color(0xFF2E2621),
        onBackground = Color(0xFFF4EBE3), onSurface = Color(0xFFF4EBE3), onSurfaceVariant = Color(0xFFB8A89B),
        outline = Color(0xFF52463E), outlineVariant = Color(0xFF3A312B),
    ),
    radius = 22, titleWeight = FontWeight.Bold, titleSize = 17, tintCards = true, rank = RankLook.BADGE,
)

private fun spec(s: ThemeStyle) = when (s) {
    ThemeStyle.TERMINAL -> Terminal; ThemeStyle.FEUILLETON -> Feuilleton
    ThemeStyle.KONTRAST -> Kontrast; ThemeStyle.MAGAZIN -> Magazin
}

val LocalSpec = staticCompositionLocalOf { Kontrast }

/** PC-/Tablet-Layout: ruhigere Kopfzeilen (kein farbiger Balken), mehr Weissraum. */
val LocalWide = staticCompositionLocalOf { false }

/** PC: Hintergründe der drei Spalten (Seitenleiste dunkler, Editor am hellsten). */
object Panes {
    @Composable fun sidebar() = MaterialTheme.colorScheme.let { lerp(it.background, it.surfaceContainerHigh, 0.55f) }
    @Composable fun list() = MaterialTheme.colorScheme.background
    @Composable fun editor() = MaterialTheme.colorScheme.let { if (LocalWide.current) it.surfaceContainer else it.background }
}

/** Kopfzeile farbig gefüllt? (nur Handy, Stil Kontrast) */
@Composable
fun headerFilled() = LocalSpec.current.filledHeader && !LocalWide.current

private fun typography(sp: StyleSpec): Typography {
    val t = Typography()
    fun TextStyle.f(ff: FontFamily) = copy(fontFamily = ff)
    val b = sp.font; val h = sp.headlineFont
    return Typography(
        displayLarge = t.displayLarge.f(h), displayMedium = t.displayMedium.f(h), displaySmall = t.displaySmall.f(h),
        headlineLarge = t.headlineLarge.f(h), headlineMedium = t.headlineMedium.f(h), headlineSmall = t.headlineSmall.f(h),
        titleLarge = t.titleLarge.f(h), titleMedium = t.titleMedium.f(h), titleSmall = t.titleSmall.f(b),
        bodyLarge = t.bodyLarge.f(b), bodyMedium = t.bodyMedium.f(b), bodySmall = t.bodySmall.f(b),
        labelLarge = t.labelLarge.f(b), labelMedium = t.labelMedium.f(b), labelSmall = t.labelSmall.f(b),
    )
}

/** Selected chips and containers take the style's own accent instead of Material's default lavender. */
private fun tinted(c: ColorScheme) = c.copy(
    secondaryContainer = lerp(c.surface, c.primary, 0.16f), onSecondaryContainer = c.onSurface,
    primaryContainer = lerp(c.surface, c.primary, 0.16f), onPrimaryContainer = c.onSurface,
    tertiary = c.secondary, surfaceTint = c.primary,
)

@Composable
fun AppTheme(dark: Boolean = isSystemInDarkTheme(), style: ThemeStyle = ThemeStyle.KONTRAST, content: @Composable () -> Unit) {
    val sp = spec(style)
    val r = sp.radius
    MaterialTheme(
        colorScheme = tinted(if (dark) sp.dark else sp.light),
        typography = typography(sp),
        shapes = Shapes(
            small = RoundedCornerShape((r * 2 / 3).dp), medium = RoundedCornerShape(r.dp), large = RoundedCornerShape((r * 3 / 2).dp),
        ),
    ) {
        CompositionLocalProvider(LocalSpec provides sp) {
            Surface(color = MaterialTheme.colorScheme.background, content = content)
        }
    }
}

/** Hairline frame for the outlined styles. */
@Composable
fun cardBorder(): BorderStroke? = if (LocalSpec.current.border) BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)) else null

/** Top bar colours: filled with the accent in the bold style. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun appBarColors(): TopAppBarColors {
    val c = MaterialTheme.colorScheme
    return if (LocalSpec.current.filledHeader && !LocalWide.current) TopAppBarDefaults.topAppBarColors(
        containerColor = c.primary, titleContentColor = c.onPrimary, actionIconContentColor = c.onPrimary, navigationIconContentColor = c.onPrimary,
    ) else TopAppBarDefaults.topAppBarColors(containerColor = c.background)
}

/** Small coloured tag ("Politik", "Schweiz", "Mitte-links"). */
@Composable
fun Tag(text: String, color: Color, modifier: Modifier = Modifier) {
    when (LocalSpec.current.tags) {
        TagLook.SOFT -> Text(
            text, modifier.background(color.copy(alpha = 0.16f), MaterialTheme.shapes.small).padding(horizontal = 8.dp, vertical = 2.dp),
            color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
        )
        TagLook.SOLID -> Text(
            text.uppercase(), modifier.background(color, MaterialTheme.shapes.small).padding(horizontal = 6.dp, vertical = 2.dp),
            color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 0.4.sp, maxLines = 1, softWrap = false,
        )
        TagLook.TEXT -> Text(
            text.uppercase(), modifier.padding(vertical = 2.dp),
            color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, maxLines = 1, softWrap = false,
        )
        TagLook.BRACKET -> Text(
            "[" + text.lowercase() + "]", modifier.padding(vertical = 1.dp),
            color = color, fontSize = 12.sp, fontFamily = FontFamily.Monospace, maxLines = 1, softWrap = false,
        )
    }
}
