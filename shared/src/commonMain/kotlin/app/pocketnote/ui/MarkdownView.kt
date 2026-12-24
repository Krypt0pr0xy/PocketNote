package app.pocketnote.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.pocketnote.Markdown

/** Leseansicht einer Seite. Links, Tags und Aufgaben sind antippbar. */
@Composable
fun MarkdownView(
    src: String,
    scale: Float,
    exists: (String) -> Boolean,
    onLink: (String) -> Unit,
    onTag: (String) -> Unit,
    onToggle: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val ty = MaterialTheme.typography
    val uri = LocalUriHandler.current
    val base = ty.bodyLarge.copy(fontSize = ty.bodyLarge.fontSize * scale, lineHeight = ty.bodyLarge.lineHeight * scale)

    fun inline(s: String): AnnotatedString = buildAnnotatedString {
        for (sp in Markdown.spans(s)) when (sp) {
            is Markdown.Txt -> withStyle(
                SpanStyle(
                    fontWeight = if (sp.bold) FontWeight.Bold else null,
                    fontStyle = if (sp.italic) FontStyle.Italic else null,
                    textDecoration = if (sp.strike) TextDecoration.LineThrough else null,
                ),
            ) { append(sp.s) }
            is Markdown.CodeSpan -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = cs.surfaceVariant)) { append(" ${sp.s} ") }
            is Markdown.WikiLink -> {
                val ok = exists(sp.target)
                withLink(LinkAnnotation.Clickable("wiki:" + sp.target, TextLinkStyles(SpanStyle(color = if (ok) cs.primary else cs.primary.copy(alpha = 0.55f), fontWeight = FontWeight.SemiBold, textDecoration = if (ok) null else TextDecoration.Underline))) { onLink(sp.target) }) {
                    append(sp.label)
                }
            }
            is Markdown.UrlLink -> withLink(LinkAnnotation.Clickable("url:" + sp.url, TextLinkStyles(SpanStyle(color = cs.primary, textDecoration = TextDecoration.Underline))) {
                runCatching { uri.openUri(sp.url) }
            }) { append(sp.label) }
            is Markdown.TagSpan -> withLink(LinkAnnotation.Clickable("tag:" + sp.tag, TextLinkStyles(SpanStyle(color = cs.secondary, fontWeight = FontWeight.Medium))) { onTag(sp.tag) }) {
                append("#" + sp.tag)
            }
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (b in Markdown.parse(src)) when (b) {
            is Markdown.Heading -> {
                val st = when (b.level) { 1 -> ty.headlineMedium; 2 -> ty.headlineSmall; 3 -> ty.titleLarge; else -> ty.titleMedium }
                Text(inline(b.text), style = st.copy(fontSize = st.fontSize * scale), fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = if (b.level <= 2) 10.dp else 4.dp))
                if (b.level == 1 && LocalSpec.current.layout == ListLayout.LIST) HorizontalDivider(color = cs.outlineVariant)
            }
            is Markdown.Para -> Text(inline(b.text), style = base)
            is Markdown.ListItem -> Row(Modifier.padding(start = (b.indent * 20).dp), verticalAlignment = if (b.check != null) Alignment.CenterVertically else Alignment.Top) {
                when {
                    b.check != null -> Checkbox(b.check, { onToggle(b.line) }, Modifier.size(32.dp))
                    b.ordered != null -> Text("${b.ordered}.", style = base, color = cs.primary, modifier = Modifier.width(26.dp))
                    else -> Text(if (b.indent == 0) "•" else "◦", style = base, color = cs.primary, modifier = Modifier.width(18.dp))
                }
                Text(
                    inline(b.text), style = base.copy(
                        color = if (b.check == true) cs.onSurfaceVariant else base.color,
                        textDecoration = if (b.check == true) TextDecoration.LineThrough else null,
                    ),
                    modifier = Modifier.weight(1f).padding(start = 4.dp),
                )
            }
            is Markdown.Quote -> Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min).padding(vertical = 2.dp)) {
                Box(Modifier.width(3.dp).fillMaxHeight().background(cs.primary))
                Text(inline(b.text), style = base.copy(fontStyle = FontStyle.Italic, color = cs.onSurfaceVariant), modifier = Modifier.padding(start = 10.dp))
            }
            is Markdown.Code -> Box(
                Modifier.fillMaxWidth().background(cs.surfaceVariant, MaterialTheme.shapes.small)
                    .border(1.dp, cs.outlineVariant, MaterialTheme.shapes.small).horizontalScroll(rememberScrollState()).padding(10.dp),
            ) { Text(b.text, fontFamily = FontFamily.Monospace, fontSize = 13.sp * scale, color = cs.onSurface) }
            Markdown.Rule -> HorizontalDivider(Modifier.padding(vertical = 6.dp), color = cs.outline)
            is Markdown.Image -> AttachmentImage(b)
        }
    }
}


@Composable
fun TagChip(tag: String, count: Int? = null, onClick: () -> Unit) {
    Text(
        "#$tag" + (count?.let { "  $it" } ?: ""),
        Modifier.clickable(onClick = onClick).background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f), MaterialTheme.shapes.small)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelLarge, maxLines = 1,
    )
}

