# AutoKlang

Android-App, die per Hörtest die passende Equalizer-Einstellung für einen Tesla findet.
Läuft ab Android 8, ohne Internet, Konto oder Mikrofon.

## Installieren

1. `release/AutoKlang.apk` auf das Handy laden und antippen.
2. Android fragt einmal, ob diese Quelle Apps installieren darf: erlauben. Play Protect warnt eventuell
   vor einem unbekannten Entwickler, weil die App nicht aus dem Play Store kommt.

## Benutzen

1. Parken, Handy per Bluetooth mit dem Tesla verbinden und dort Bluetooth als Quelle wählen.
2. In der App prüfen, ob die bisherigen Reglerwerte stimmen. Danach im Tesla alle Regler auf 0 stellen.
3. „Hörtest starten“: 16-mal A und B anhören und antippen, was besser klingt.
4. Die angezeigten Werte im Tesla unter Klang einstellen.

Im letzten Vergleich treten die alte und die neue Einstellung gegeneinander an, ohne dass man weiß, welche welche ist.
Gewinnt die neue nicht, bleibt es bei den alten Werten.

## Grenzen

- Die App kann den Tesla nicht selbst verstellen, die Werte müssen von Hand übertragen werden.
- Tesla veröffentlicht nicht, wie die fünf Regler genau arbeiten. Die App bildet sie nach einer
  [Messung am Model 3](https://teslamotorsclub.com/tmc/threads/2024-tesla-model3-long-range-sound-system-measurement.328826/) nach.

## Technik

- `core/`: Nachbildung des Equalizers, Lautheitsangleich und Auswertung der Antworten in reinem Java.
- `app/`: Android-Oberfläche und Wiedergabe, ohne Fremdbibliotheken.

Nach jeder Antwort schätzt die App neu, wo die Lieblingseinstellung liegt, und fragt dort weiter, wo sie am unsichersten
ist. A und B sind immer gleich laut, sonst gewinnt meist die lautere Seite.

```
gradle :core:test -PcoreOnly     # Tests ohne Android-SDK
gradle :app:assembleRelease      # APK, signiert, wenn keystore.properties vorhanden ist
```

## Musik

Ausschnitte von je 20 Sekunden in `app/src/main/assets`, zu Schleifen geschnitten (PCM, 48 kHz, 16 Bit, stereo):

- `1.pcm`: [Let's Go Fishin'](https://freemusicarchive.org/music/Karissa_Hobbs/Age_of_Flowers/09_Lets_Go_Fishin/) von
  Karissa Hobbs, [CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/); der Ausschnitt steht unter derselben Lizenz
- `2.pcm`: Dancing Fool von Loyalty Freak Music, CC0
- `3.pcm`: Back In The 80s von HoliznaCC0, CC0
