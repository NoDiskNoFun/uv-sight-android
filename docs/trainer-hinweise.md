# Was das Visier misst und welche Tipps die App daraus ableitet

Diese Übersicht ist für Trainerinnen und Trainer gedacht. Sie zeigt, welche Werte das Visier **Anchored** beim Schießen erfasst und welche Tipps die App **Nocked** daraus macht. Bitte prüft, ob die Tipps fachlich stimmen, ob die Grenzen sinnvoll sind und was fehlt. Am Ende ist Platz für eure Anmerkungen.

Stand: App und Firmware 7.9.

## So liest man diese Übersicht

- **Teil 1** listet die Messwerte. Jeder hat ein Kürzel wie **M4**.
- **Teil 2** listet die Tipps. Bei jedem Tipp steht, welche Messwerte er nutzt, wann er erscheint und für welchen Bogentyp er gilt.
- **Teil 3** fasst zusammen, was sich je Bogentyp unterscheidet.
- **Teil 4** nennt, was die App sonst noch zeigt (Verläufe, Signale am Bogen).

Drei Dinge gelten für alle Tipps:

1. **Die App vergleicht den Schützen mit sich selbst.** Wo „als sonst“ steht, ist der eigene übliche Wert aus den früheren Passen gemeint, nicht eine Norm. Der übliche Wert ist der mittlere Wert (Median) aller früheren gültigen Passen mit demselben Pfeil-Setup.
2. **Ein Tipp erscheint nur, wenn die Daten dafür da sind.** Fehlt zum Beispiel das Foto der Auflage, gibt es keine Tipps zur Gruppe.
3. **Die Tipps stehen in der App** unter der letzten Passe im Training und in den Sitzungsdetails im Verlauf. Sie lassen sich in den Einstellungen abschalten.

## Was am Visier dafür eingeschaltet sein muss

| Funktion | Wozu | Einmalig nötig |
|---|---|---|
| Schusszähler | erkennt jeden Schuss | nichts |
| Verkantung | misst, ob der Bogen seitlich kippt | Kalibrierung in zwei Schritten |
| Zielwinkel | misst, wie steil der Bogen beim Zielen steht | dieselbe Kalibrierung |
| Schusszuordnung | misst die Drehung des Bogens beim Lösen und ordnet Pfeile den Schüssen zu | dieselbe Kalibrierung |
| Wertung per Foto | liefert die Lage jedes Pfeils auf der Auflage | Foto nach jeder Passe |

Ohne Foto kennt die App nur die Ringzahlen, nicht die Trefferlage.

## Teil 1: Die Messwerte

### Vom Visier am Bogen gemessen

| Kürzel | Messwert | Was das ist, einfach gesagt | Einheit |
|---|---|---|---|
| **M1** | Schuss | Das Visier spürt die Erschütterung beim Lösen und merkt sich den Zeitpunkt. | Zeitpunkt |
| **M2** | Schussstärke | Wie stark diese Erschütterung war. Ein schwächerer Schuss als sonst deutet auf einen kürzeren Auszug hin. | g (Vielfaches der Erdbeschleunigung) |
| **M3** | Zielwinkel | Wie steil der Bogen beim Zielen nach oben oder unten zeigt. Gemittelt über die letzte gute Sekunde vor dem Lösen (von 1,2 s bis 0,15 s davor). | Grad |
| **M4** | Halteunruhe | Wie stark der Zielwinkel in dieser Sekunde geschwankt hat. Kleiner Wert heißt ruhiger Halt. | ± Grad |
| **M5** | Haltezeit | Wie lange der Bogen vor dem Lösen ruhig im Ziel stand (innerhalb von ±0,6 Grad). | Sekunden |
| **M6** | Absinken | Ob der Bogen im letzten Moment vor dem Lösen nach unten weggesackt ist. Verglichen wird der Zielwinkel in den letzten 0,15 bis 0,4 s mit dem Halt davor. | Grad (negativ heißt abgesunken) |
| **M7** | Verkantung | Wie weit der Bogen beim Zielen seitlich gekippt war, je Schuss. Je Passe daraus: der Mittelwert, der größte Wert und die Zahl der Schüsse über der eingestellten Toleranz. | Grad, links oder rechts |
| **M8** | Drehung beim Lösen | Wie schnell sich der Bogen in den letzten rund 30 Millisekunden vor dem Einschlag gedreht hat. Ein hoher Wert heißt: Der Bogen wurde beim Lösen verrissen. | Grad je Sekunde |
| **M9** | Zeit zwischen den Schüssen | Die Abstände von Schuss zu Schuss innerhalb einer Passe. | Sekunden |

### Vom Schützen eingegeben oder aus dem Foto

| Kürzel | Messwert | Was das ist | Einheit |
|---|---|---|---|
| **M10** | Wertung | Ringzahl je Pfeil (X, 10 bis 1, M für Fehlschuss), getippt oder aus dem Foto. Auf Spots gilt mit Compound die Hallenregel: Nur der kleine innere Kreis zählt 10, der Rest der 10er-Zone 9. | Ringe |
| **M11** | Trefferlage | Die Lage jedes Pfeils auf der Auflage, aus dem Foto. Daraus rechnet die App: die **Gruppenmitte** (wie weit links/rechts und hoch/tief vom Zentrum), die **Gruppengröße** (mittlerer Abstand der Pfeile von der Gruppenmitte) und die **Streuung** getrennt nach hoch/tief und seitlich. | cm |
| **M12** | Zuordnung Pfeil zu Schuss | Welcher Pfeil auf dem Foto welcher Schuss war. Genutzt werden nur Zuordnungen, die sicher sind oder von Hand gesetzt wurden. | Reihenfolge |
| **M13** | Entfernung und Klickwert | Die Schussentfernung der Passe und, falls eingetragen, wie weit ein Klick am Visier die Gruppe auf 18 m verschiebt. | m, mm |

## Teil 2: Die Tipps

### Tipps zu einer einzelnen Passe

| Nr. | Tipp in der App | Erscheint, wenn | Nutzt | Bogentyp |
|---|---|---|---|---|
| **T1** | „Gruppe 3,2 cm links, 1,5 cm tief“ | Die Gruppenmitte liegt mehr als 2 cm neben dem Zentrum und zugleich deutlich außerhalb der eigenen Streuung (mehr als 60 % der Gruppengröße). Mindestens 3 Treffer. | M11 | alle |
| **T1a** | Zusatz: „Visier verstellen“, mit Klickwert auch „(2 Klicks rechts, 1 Klick hoch)“ | Wie T1, und die Gruppe ist eng (höchstens 30 % größer als sonst, oder es gibt noch keinen üblichen Wert). Eine enge Gruppe am falschen Ort spricht für das Visier, nicht für den Schützen. | M11, M13 | Compound, Recurve |
| **T1b** | Zusatz: „Crawl anpassen“ (Gruppe eher hoch/tief) oder „Anker und Gesichtskontakt prüfen“ (eher seitlich) | Wie T1a, aber ohne Visier. | M11 | Blankbogen |
| **T1c** | Zusatz: „Lücke (Gap) und Anker prüfen“ (eher hoch/tief) oder „Anker und Bogenarm prüfen“ (eher seitlich) | Wie T1a, aber ohne Visier. | M11 | Traditionell |
| **T2** | „Senkrechte Streuung …“ mit Hinweis je Bogentyp, siehe Teil 3 | Die Pfeile streuen hoch/tief mehr als 3 cm und mehr als das 1,5-Fache der seitlichen Streuung. Mindestens 4 Treffer. | M11 | alle, Wortlaut verschieden |
| **T3** | „Waagerechte Streuung …“ mit Hinweis je Bogentyp, siehe Teil 3 | Die Pfeile streuen seitlich mehr als 3 cm und mehr als das 1,5-Fache der Streuung hoch/tief. Mindestens 4 Treffer. | M11 | alle, Wortlaut verschieden |
| **T4** | „Weitere Gruppe als sonst (6,1 cm gegen 3,8 cm)“ | Die Gruppe ist mehr als 3 cm groß und mehr als das 1,5-Fache der üblichen Größe. Mindestens 3 Treffer. | M11 | alle |
| **T5** | „Unruhiger Halt (±0,31° gegen sonst ±0,18°)“ | Die Halteunruhe der Passe ist mehr als das 1,5-Fache des üblichen Werts. Es braucht mindestens 3 frühere Passen. | M4 | alle |
| **T6** | „Bogen bei 4 von 6 Schüssen nach links verkantet“ | Mindestens 2 Schüsse der Passe lagen über der eingestellten Verkantungstoleranz. | M7 | Compound, Recurve, Blankbogen |
| **T6a** | „Bogen im Mittel 2,4° nach rechts verkantet“ | Weniger als 2 Schüsse über der Toleranz, aber der Mittelwert der Passe liegt darüber. | M7 | Compound, Recurve, Blankbogen |
| **T6b** | „Verkantung schwankte in der Passe um ±1,8° (sonst ±0,9°): Halte bei jedem Schuss dieselbe Verkantung.“ | Die Verkantung schwankt in der Passe um mehr als 1 Grad und, sobald es einen üblichen Wert gibt, um mehr als dessen 1,5-Faches. Mindestens 3 Schüsse. | M7 | Traditionell |
| **T7** | „Ziel ist bei 3 Schüssen vor dem Lösen abgesunken“ | Bei mindestens 2 Schüssen sackte der Bogen kurz vor dem Lösen ab. Die Grenze je Bogentyp steht in Teil 3. | M6 | alle, Grenze verschieden |
| **T8** | „Harter Release bei Schuss 4: der Bogen hat sich mit 210°/s gedreht“ | Ein Schuss dreht mehr als doppelt so schnell wie der mittlere Schuss der Passe und liegt über einer Mindestgrenze je Bogentyp, siehe Teil 3. Mindestens 3 Schüsse mit Messwert. | M8 | alle, Grenze verschieden |
| **T9** | „Unruhiger Rhythmus: 14,0 bis 41,5 s zwischen den Schüssen“ | Die Abstände zwischen den Schüssen schwanken stark: ihre Streuung ist größer als die Hälfte des mittleren Abstands. Mindestens 4 Schüsse. | M9 | alle |

### Tipps zu einer ganzen Sitzung

| Nr. | Tipp in der App | Erscheint, wenn | Nutzt | Bogentyp |
|---|---|---|---|---|
| **T10** | „Der erste Pfeil einer Passe liegt 1,2 Punkte unter den anderen (6 Passen)“ | Der erste Pfeil wertet im Schnitt mindestens 0,8 Ringe schlechter als die übrigen. Es braucht mindestens 4 Passen mit sicher erkanntem ersten Pfeil. | M10, M12 | alle |
| **T11** | „Die Wertung fiel über die Sitzung von 8,90 auf 8,20 je Pfeil“ | Der Schnitt je Pfeil ist im letzten Drittel der Sitzung mindestens 0,5 Ringe niedriger als im ersten Drittel. Mindestens 6 Passen. | M10 | alle |
| **T11a** | Zusatz: „…, und der Halt wurde unruhiger“ | Wie T11, und die Halteunruhe ist im letzten Drittel mehr als 30 % höher als im ersten. | M10, M4 | alle |
| **T12** | „Die Haltung wurde über die Sitzung unruhiger und die Schüsse schwächer: … Prüfe die Schulter des Bogenarms: tief und ruhig halten und den Bogen zum Ziel schieben.“ | Im letzten Drittel der Schüsse ist die Halteunruhe mindestens 30 % (und mindestens 0,05 Grad) höher und die Schussstärke mindestens 15 % niedriger als im ersten Drittel. Mindestens 12 Schüsse. | M4, M2 | alle, Wortlaut verschieden |

Bei T12 lautet die Deutung beim Compound „nicht bis an die Wand gezogen (Kriechen)“, bei allen anderen „ein kürzerer Auszug“.

## Teil 3: Was sich je Bogentyp unterscheidet

Der Bogentyp wird einmal am Visier eingestellt: Compound, Recurve (mit Visier), Blankbogen oder Traditionell (Jagdbogen, Langbogen).

| | Compound | Recurve | Blankbogen | Traditionell |
|---|---|---|---|---|
| **T1 Gruppe versetzt, enge Gruppe** | Visier verstellen, mit Klicks | Visier verstellen, mit Klicks | hoch/tief: Crawl anpassen. Seitlich: Anker und Gesichtskontakt | hoch/tief: Lücke (Gap) und Anker. Seitlich: Anker und Bogenarm |
| **T2 Senkrechte Streuung** | „Der Auszug ist fest, prüfe Release-Timing, Peep-Ausrichtung und Bogenarm.“ | „Anker und Auszugslänge prüfen.“ | „Anker und Auszugslänge prüfen.“ | „Die Auszugslänge schwankt; prüfe den Anker und ziehe jedes Mal bis zum selben Punkt.“ |
| **T3 Waagerechte Streuung** | „Prüfe Release und Griff (Torque).“ | „Prüfe das Lösen (Zupfen an der Sehne).“ | „Prüfe das Lösen (Zupfen an der Sehne).“ | „Prüfe Lösen und Bogenarm.“ |
| **T6 Verkantung** | Größe zählt. Vorgeschlagene Toleranz 1,5° | Größe zählt. Vorgeschlagene Toleranz 2° | Größe zählt. Vorgeschlagene Toleranz 4° | Nur die Gleichmäßigkeit zählt (T6b), weil hier bewusst verkantet wird |
| **T7 Absinken ab** | 0,4° | 0,4° | 0,5° | 0,8°, weil ein kurzer Halt kein Absinken ist |
| **T8 Harter Release ab** | 150°/s | 150°/s | 250°/s | 350°/s, weil Bögen ohne Stabilisator sich von Natur aus mehr drehen |
| **T12 Deutung** | nicht bis an die Wand gezogen (Kriechen) | kürzerer Auszug | kürzerer Auszug | kürzerer Auszug |

Die Verkantungstoleranz ist ein Vorschlag der App und lässt sich je Visier ändern.

## Teil 4: Was die App sonst noch zeigt

**Verläufe über die letzten Sitzungen** (im Verlauf, ohne Bewertung, nur als Linie): Schnitt je Sitzung (M10), Gruppengröße (M11), Halteunruhe (M4), Gleichmäßigkeit der Verkantung (M7) und Haltezeit (M5).

**Zielkurve eines Schusses:** Zu jedem Schuss lässt sich ansehen, wie Zielwinkel und Verkantung in den letzten knapp zwei Sekunden vor dem Lösen verliefen (M3, M7).

**Signale direkt am Bogen** (Licht im Visier, während des Zielens, bei Compound und Recurve):

| Signal | Bedeutung | Nutzt |
|---|---|---|
| Blinken, schneller bei mehr Schräglage | Der Bogen ist über die Toleranz hinaus verkantet. | M7 |
| Doppelblinken | Der Zielwinkel ist für die eingestellte Entfernung zu niedrig. | M3, M13 |
| Dreifachblinken | Der Zielwinkel ist für die eingestellte Entfernung zu hoch. | M3, M13 |

Das Visier lernt aus den geschossenen Passen, welcher Zielwinkel zu welcher Entfernung gehört.

## Grenzen der Messung

- Das Visier misst den Bogen, nicht den Körper. Schulter, Anker, Kopfhaltung und Stand sieht es nicht. Tipps wie T12 sind deshalb Schlüsse aus Bogenwerten und sollten am Schützen überprüft werden.
- Die Trefferlage stammt aus einem Foto und ist auf wenige Millimeter genau, bei schrägen Fotos etwas schlechter.
- Die Schussstärke (M2) ist ein Vergleichswert. Sie hängt vom Bogen und von der Montage des Visiers ab und sagt nur im Vergleich mit den eigenen früheren Schüssen etwas aus.
- Alle Grenzen in Teil 2 und 3 sind bisher Schätzungen des Entwicklers. Genau hier hilft euer Urteil.

## Fragen an euch

1. Stimmen die Deutungen der Tipps, vor allem T2, T3 und T12, für jeden Bogentyp?
2. Sind die Grenzen sinnvoll: zu empfindlich, zu träge?
3. Welche Tipps fehlen, die sich aus den Messwerten M1 bis M13 ableiten ließen? Zum Beispiel zur Haltezeit (M5), für die es bisher keinen Tipp gibt.
4. Gibt es Messwerte, die ihr euch zusätzlich wünscht?
5. Sind die Formulierungen so, wie ihr sie einem Schützen sagen würdet?

### Platz für Anmerkungen

| Tipp oder Messwert | Anmerkung | Vorschlag |
|---|---|---|
| | | |
| | | |
| | | |
