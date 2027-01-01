# AutoKlang

Android-App, die den Klang im Auto misst und sagt, wie der Equalizer im Radio einzustellen ist.
Läuft ab Android 8, ohne Internet, Konto oder Anlernphase. Tonaufnahmen werden nicht gespeichert.

## Installieren

1. `release/AutoKlang.apk` auf das Handy laden und antippen.
2. Android fragt einmal, ob diese Quelle Apps installieren darf: erlauben. Play Protect warnt eventuell
   vor einem unbekannten Entwickler, weil die App nicht aus dem Play Store kommt.

## Benutzen

1. Handy mit dem Auto verbinden (Bluetooth, Kabel oder Android Auto). Motor und Lüftung aus, Fenster zu.
2. Tesla ist voreingestellt und zeigt die Werte in dB wie im Auto. Bei anderen Autos in der App eintragen, welche Regler das Radio hat und wie weit sie gehen (z. B. −6 bis +6).
3. Im Radio alle Regler auf 0, Loudness und Raumklang aus. Klangeffekte am Handy aus.
4. Handy auf Kopfhöhe an den Fahrersitz, Mikrofon frei. „Messung starten“ und den Anweisungen folgen.
5. Angezeigte Werte am Radio einstellen. Freiwillig: nachmessen, dann bessert die App nach.

## Grenzen

- Unter etwa 50 Hz und über 12 kHz sind Handymikrofone ungenau. Dort empfiehlt die App nur vorsichtige Änderungen.
- Die App kann das Radio nicht selbst verstellen, die Werte müssen von Hand übertragen werden.
- Wie viel dB eine Reglerstufe bewirkt, verraten Autoradios nicht. Die App nimmt zuerst einen üblichen Wert an
  und berechnet den echten beim Nachmessen.

## Technik

- `core/`: Testsignal, Messablauf, Analyse und Equalizer-Berechnung in reinem Java, mit Fahrzeugsimulator als Test.
- `app/`: Android-Oberfläche und Audio, ohne Fremdbibliotheken.

Das Testsignal ist periodisches rosa Rauschen. Die App misst Umgebung, beide Kanäle, links, rechts und zur Kontrolle
noch einmal beide, wertet in Terzbändern aus und sucht die Reglerstufen mit der kleinsten Abweichung vom Zielklang.
Ausgewertet wird nur die Klangform: Pegelschwankungen, etwa weil das Radio nachregelt, werden herausgerechnet, gestörte
Abschnitte wiederholt. Bei zu viel Lärm, Übersteuerung, langen Aussetzern oder verändertem Klang bricht sie ab.

```
gradle :core:test -PcoreOnly     # Tests ohne Android-SDK
gradle :app:assembleRelease      # APK, signiert, wenn keystore.properties vorhanden ist
```
