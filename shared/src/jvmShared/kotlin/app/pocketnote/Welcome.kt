package app.pocketnote

import app.pocketnote.data.Item
import app.pocketnote.data.Kind

/** Startinhalt. Feste IDs und Versionen: auf allen Geräten identisch, der Sync erzeugt keine Doppel. */
object Welcome {
    private val vv = mapOf("willkommen" to 1L)

    fun items() = listOf(
        Item("willkommen-nb", Kind.NOTEBOOK, title = "Willkommen", color = 0, order = 0.0, created = 1, modified = 1, vv = vv),
        Item("willkommen-start", Kind.PAGE, parent = "willkommen-nb", title = "Erste Schritte", order = 1.0, created = 1, modified = 1, vv = vv, body = """
# Willkommen bei PocketNote

Deine Notizen liegen **nur auf deinen Geräten**. Es gibt keinen Server und kein Konto.

## So funktioniert es
- Links **Notizbücher**, darin **Seiten** und Unterseiten (wie OneNote)
- Seiten verlinken mit [[Markdown-Spickzettel]] (wie Obsidian), unten auf jeder Seite stehen die Rückverweise
- Schlagwörter wie #idee oder #projekt findest du unter *Suche*

## Geräte verbinden
1. Auf dem ersten Gerät: *Sync → Neues Gerät koppeln*
2. Auf dem neuen Gerät: *Sync → Mit meinem Tresor verbinden* und den 8-stelligen Code eingeben
3. Fertig: Im gleichen Netzwerk gleichen sich die Geräte automatisch und verschlüsselt ab

> Geräte anderer Personen im selben Netz sehen deine Notizen nie: Ohne deinen Tresorschlüssel scheitert jede Verbindung.

- [ ] PocketNote auf dem PC installieren
- [ ] Handy koppeln
""".trim()),
        Item("willkommen-md", Kind.PAGE, parent = "willkommen-nb", title = "Markdown-Spickzettel", order = 2.0, created = 1, modified = 1, vv = vv, body = """
# Überschrift 1
## Überschrift 2
### Überschrift 3

**fett**, *kursiv*, ~~durchgestrichen~~, `Code`

- Aufzählung
  - eingerückt
1. Nummeriert
- [ ] Aufgabe offen
- [x] Aufgabe erledigt

> Zitat

[[Erste Schritte]] verlinkt eine Seite, [Webseite](https://example.org) einen Link nach aussen.

```
Codeblock
```

---
#tag
""".trim()),
    )
}
