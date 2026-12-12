# Scan-Erkennung: ML Kit verbessert statt Mirage eingebaut

Stand: 12.12.2026, Branch `feature/mlkit-scan`

## Ergebnis

Der Versuch mit dem OCR-Modell Mirage wurde abgebrochen, weil ML Kit auf denselben Dateien
deutlich besser las. Stattdessen wurde die bestehende ML-Kit-Erkennung an drei Stellen
verbessert: Code-Suche, Aufbereitung der Textzeilen und Deutung der Felder.

Gemessen auf der Prüfmenge (84 synthetische Dateien, während der Entwicklung nicht angesehen):

| Messgröße | vorher | nachher |
|---|---|---|
| Codes gefunden und richtig gelesen | 90 von 103 | 97 von 103 |
| Titel, Inhaber und Nummer richtig | 203 von 252 | 215 von 252 |
| Weitere Felder richtig | 254 von 352 | 255 von 352 |
| Zusätzlich gemeldete falsche Felder | 6 | 7 |
| Falsch gelesene Codes | 1 | 1 |
| Zeichenfehler im Text | 6,5 % | 6,3 % |
| Dauer je Datei im Emulator | 0,66 s | 0,66 s |

Die längste einzelne Auswertung stieg von 2,4 s auf 2,6 s.

## Nach Quellart (Prüfmenge, je 28 Dateien)

| Quelle | Codes vorher | Codes nachher | Kernfelder vorher | Kernfelder nachher |
|---|---|---|---|---|
| PDF | 33 von 34 | 33 von 34 | 72 von 84 | 77 von 84 |
| Bild | 31 von 34 | 34 von 34 | 79 von 84 | 82 von 84 |
| Kamerafoto (simuliert) | 26 von 35 | 30 von 35 | 52 von 84 | 56 von 84 |

Kernfelder sind Titel, Inhaber und Nummer. Keine Quellart wurde schlechter.

Kamerafotos bleiben die Schwachstelle: Dort liest ML Kit bei Unschärfe und Reflexen den Text
selbst falsch (Zeichenfehler 17 %), das lässt sich nachträglich nur begrenzt reparieren.

## Echte Scans

Zusätzlich liefen acht echte Vorlagen aus einem privaten Backup durch (Kundenkarten, Tickets,
ein Paketschein; die Inhalte stehen bewusst nicht in diesem Bericht).

- Codes: vorher wie nachher alle acht gefunden.
- Nummer: vorher bei drei von acht richtig, nachher bei sechs. Eine Vorlage hat keine lesbare
  Nummer. Offen ist ein Paketschein mit zwei Codes, bei dem die Nummer des falschen Codes
  vorgeschlagen wird.
- Tabellen-Ticket (PDF mit Beschriftung links, Wert rechts): Sieben statt fünf Felder, neu
  sind Straße und Ort. Als Nummer steht dort jetzt der Inhalt des Codes statt einer
  Beschriftung.
- Titel: weiterhin oft unbrauchbar (zwei von acht richtig). Echte Karten zeigen den Namen des
  Anbieters meist als Logo, das die Texterkennung nicht liest. Immerhin werden keine
  Beschriftungen wie „Kartennummer:" mehr als Titel vorgeschlagen.
- Ein Inhaber wird weiterhin falsch vorgeschlagen (eine Überschrift aus zwei Wörtern).

## Was geändert wurde

**Code-Suche (`PassScanner`)**
- ML Kit meldet jetzt auch Codes, die es gefunden, aber nicht gelesen hat. Diese Stellen werden
  ausgeschnitten und einzeln gelesen. Das findet kleine Zweitcodes neben einem großen Code.
- Bleibt eine Stelle unlesbar oder wurde gar nichts gefunden, wird die Seite einmal schärfer
  gerendert (4096 statt 2048 Pixel) und erneut geprüft. Das hilft vor allem Kamerafotos.
- ZXing liefert keine EAN-8- und UPC-E-Treffer mehr. Bei einem unscharfen 2D-Code hatte es eine
  solche Nummer erfunden.

**Textzeilen (`ScanLineBuilder`, `ScanTextCleaner`)**
- Zeilen werden in ihre Leserichtung gedreht. Schriftgröße und Reihenfolge stimmen damit auch
  bei schrägen und seitlich liegenden Fotos.
- Zahlen, die ML Kit ohne echte Lücke trennt („2038-458 -93128"), werden verbunden. Echte
  Lücken in Kartennummern bleiben.
- Zeilen, die auf schrägen Fotos in zwei Teile zerfallen, werden wieder zusammengesetzt.
- Typische Lesefehler werden korrigiert: „B" statt „ß", Leerzeichen in Datum und Uhrzeit,
  Buchstaben in langen Zahlen, „0" statt „O" am Wortanfang.

**Deutung (`ScanTextInterpreter`)**
- Beschriftung und Wert werden über ihre Position gepaart (gleiche Zeile rechts, sonst
  darunter) statt über die Reihenfolge der Zeilen.
- Die Nummer kommt zuerst aus einem beschrifteten Feld, dann aus einem rein numerischen Code,
  dann aus der längsten Ziffernfolge. Datum, Uhrzeit, Telefon und Postleitzahl zählen nicht.
- Beschriftungen, deren Werte und reine Zahlen werden nicht mehr als Titel vorgeschlagen.

## Was probiert und verworfen wurde

- **Getrennte Wörter verbinden** („Österbe rg"): Echte Wortabstände sind auf echten Scans
  teils genauso schmal, das Verbinden machte mehr kaputt als heil.
- **Text in höherer Auflösung oder mit verstärktem Kontrast lesen:** kein Gewinn bzw. klar
  schlechter (Zeichenfehler auf Kamerafotos 20 % statt 11 %).
- **Kleine Bilder vor dem Lesen vergrößern:** schlechter.
- **Seite immer in Kacheln nach Codes absuchen:** fand nicht mehr als die gezielte Nachlese,
  kostete aber rund 0,4 s je Seite.

## Mirage

Mirage (Cactus Compute, 51 Mio. Parameter, 22 MB) war auf einem eigenen Branch per JNI
eingebunden und lief im Emulator. Zwischenstand auf denselben Dateien: 23 % Zeichenfehler
gegenüber 4 % bei ML Kit, Umlaute und „ß" gingen häufig verloren. Die Code-Regionen von Mirage
brachten nur zwei zusätzliche Codes (70 statt 68 von 76). Dazu kamen eine Endlosschleife der
Engine bei einer Datei und ungültiges JSON in der Ausgabe. Der Einbau wurde vollständig
zurückgenommen.

## Grenzen der Messung

- Gemessen wurde nur im x86_64-Emulator. Tempo und Speicherbedarf auf echten Handys sind nicht
  gemessen. Die schärfere Zweitprüfung braucht bei einem 12-Megapixel-Foto kurzzeitig etwa
  50 MB zusätzlich; reicht der Speicher nicht, läuft der Scan ohne sie weiter.
- Die Kamerafotos der Testmenge sind simuliert (Perspektive, Schatten, Reflexe, Unschärfe).
- Die Abstimmung lief auf 42 eigenen Dateien und den acht echten Vorlagen. Die Schwellen für
  Zahlenabstände stammen aus diesen Daten und können bei anderen Schriften danebenliegen.
- Die Scan-Wege in der App selbst (Kamera, Import, „Code in Bild suchen") wurden nicht von Hand
  durchgespielt. Geprüft sind Unit-Tests, Lint, Debug- und Release-Build sowie der
  Vergleichslauf über den echten `PassScanner`.

## Nachmessen

`ScanBenchmark` (unter `app/src/androidTest`) schickt einen Ordner mit Dateien durch den
Scanner und schreibt die Ergebnisse als JSON-Zeilen in den App-Speicher:

```
adb shell am instrument -w \
  -e class org.shadowgrove.passporta.data.scanner.ScanBenchmark \
  -e corpus /data/local/tmp/<ordner> \
  org.shadowgrove.passporta.test/androidx.test.runner.AndroidJUnitRunner
```

Ohne `-e corpus` wird der Test übersprungen.
