# ChunkBug Checker 1.3.3

LabyMod-3-Addon für Minecraft 1.8.9. Der Bot prüft automatisch, ob ein Chunkbug-Chunk noch funktioniert.

## Installation

1. `ChunkBugAddon-1.3.3.jar` unten unter **Assets** herunterladen.
2. In den Ordner `%appdata%\.minecraft\LabyMod\addons-1.8` kopieren (Ordner anlegen, falls er fehlt).
3. **Alte Versionen (1.0 bis 1.1.0) aus dem Ordner löschen**, sonst lädt LabyMod das Addon doppelt.
4. LabyMod 1.8.9 starten → Einstellungen → Addons → **ChunkBug Checker**.

## So funktioniert der Bot

1. Steht er auf seiner Bot-Position und hat kein signiertes Item, holt er sich ein Item aus der Kiste.
2. Er dreht sich in die gespeicherte Wurfrichtung und wirft ein Item.
3. Er wartet die eingestellte Zeit (Standard 30 Sek.) und achtet darauf, ob die Lampe angeht.
4. Liegt das Item danach noch herum oder ist die Lampe nie angegangen, ist der Chunk **kaputt**. Der Bot geht dann für die Weg-Zeit (Standard 10 Min.) auf ein anderes GS und kommt zurück.
5. Sonst ist der Chunk **OK**, und er hört auf. Nach dem nächsten Beitritt, Neustart oder `#cb start` testet er wieder.

## Einrichten (einmalig)

1. Den **Zurück-Befehl** selbst eingeben, z. B. `/p h MeinGS`. Der Bot muss genau dort stehen, wo dieser Befehl ihn hinteleportiert.
2. Dort stehen bleiben, **zum Trichter schauen** und `#cb pos` eingeben. Das speichert Position **und** Wurfrichtung.
3. Auf die Lampe schauen und `#cb lampe` eingeben, dann auf die Kiste schauen und `#cb kiste` eingeben.
4. Mit `#cb status` prüfen, dann mit `#cb start` loslegen.

| Befehl | Wirkung |
|---|---|
| `#cb start` / `#cb stop` | Bot an- oder ausschalten |
| `#cb status` | Zustand, Position, Lampe AN/AUS, signiertes Item |
| `#cb pos` | Bot-Position + Wurfrichtung = wo du stehst und hinschaust |
| `#cb lampe` / `#cb kiste` | Koordinaten = Block, auf den du schaust |
| `#cb discord` | Testnachricht an deinen Discord-Webhook |

## Bugfixes und Änderungen

### 1.3.3
- **Schönere Discord-Meldungen:** farbige Karten mit Überschrift, Grund, Uhrzeit und Name des Bots. Grün = OK, Rot = kaputt, Gelb = Test nicht möglich, Blau = neuer Test.

### 1.3.2
- **Discord meldet jetzt jeden bestandenen Test,** auch wenn der Chunk gleich beim ersten Mal OK ist.

### 1.3.1
- **Discord meldet „wieder OK“ jetzt auch dann,** wenn Minecraft neu gestartet wurde, während das Plot gesperrt war.
- **Nach „Chunk OK“ ist Schluss.** Der Bot wirft ein Item, und wenn der Chunk funktioniert, nimmt er keins mehr. Er testet erst wieder nach einem neuen Beitritt, Serverwechsel, Neustart oder `#cb start`. Ist der Chunk kaputt, wiederholt er den Vorgang wie bisher. Geht der Chunk zwischendurch kaputt, merkt er es erst beim nächsten Test.
- **Der Bot nimmt nur noch ein Item aus der Kiste.** Den Rest des Stapels legt er sofort zurück.
- **Farbcodes in der Signatur stören nicht mehr:** `&f&lChunkKontrolle` findet jetzt dasselbe wie `ChunkKontrolle`.

### 1.3.0
- **Neu: Discord-Meldungen.** Webhook-Link im Menü eintragen. Der Bot meldet: Chunk kaputt, wieder zurück, Chunk wieder OK, Kiste leer und andere Probleme. Den Link geheim halten, denn wer ihn hat, kann in den Kanal schreiben.
- **Neu: eigene Befehle bei kaputt und bei wieder OK**, z. B. um das Plot zu sperren und wieder zu öffnen. Mehrere mit `;` trennen, z. B. `/p deny *; /p deny *`. Der Bot merkt sich die Sperre auch über einen Neustart. Stoppst du ihn, solange gesperrt ist, sagt er Bescheid.

### 1.2.1
- **Neu: Item-Name auf Deutsch und Englisch.** Statt einer Signatur geht auch der Item-Name, z. B. `Black Stained Glass`. Der englische Name passt in jeder Spielsprache, der deutsche bei deutschem Minecraft. Achtung: Mit einem Item-Namen nimmt der Bot jedes Item dieser Sorte, auch unsignierte.

### 1.2.0
- **Fix: Bot hat die Kiste geöffnet, aber nichts genommen.** Er hat nur einmal hineingeschaut und ist dann gegangen. Jetzt bleibt die Kiste offen, bis das Item da ist (bis zu 5 Sek.). Er geht erst raus, wenn es sicher im Inventar liegt. Lehnt der Server den Klick ab oder geht die Kiste von selbst zu, versucht er es bis zu dreimal.
- **Fix: „Chunk OK“, obwohl gar nichts geworfen wurde.** Der Bot prüft jetzt, ob der Server den Wurf angenommen hat. Wenn nicht, versucht er es noch zweimal und macht dann 30 Sek. Pause.
- **Fix: „Chunk OK“, obwohl der Bot das Item selbst wieder aufgehoben hat.** Das zählt jetzt als nicht eingesaugt.
- **Fix: Falsches Item geworfen.** Direkt vor dem Wurf prüft der Bot, ob er wirklich ein signiertes Item in der Hand hält.
- **Fix: Urteil trotz Teleport.** Wird der Bot während des Tests wegbewegt, bricht er ab, statt den Chunk zu bewerten.
- **Fix: Alte Items am Boden haben einen Fehlalarm ausgelöst.** Es zählt nur noch, ob nach dem Wurf mehr daliegen als davor.
- **Fix: Bot kam nach einem Minecraft-Neustart nicht zurück.** Die Weg-Zeit wird gespeichert.
- **Fix: Weg-Befehl ging ins Leere.** Steht der Bot nach 20 Sek. noch auf seiner Position, schickt er den Befehl erneut (höchstens dreimal).
- **Fix: Menü zeigte nach `#cb`-Befehlen alte Zahlen.** Die Werte stehen jetzt sofort im Menü.
- Nach der Rückkehr wartet der Bot 3 Sek., bis alles geladen ist. Bei offenem Inventar (Kiste, Handel) macht er nichts.
- **Neu: drei Kisten-Zeiten im Menü** statt einem Kisten-Delay: öffnen (300 ms), Item nehmen (400 ms), schließen (400 ms).
- **Fix: „Chunk OK“ ohne Lampe.** Bei mehreren Trichtern hintereinander entscheidet die Lampe am letzten. Findet der Bot sie nicht, gibt er kein Urteil mehr ab und sagt Bescheid.
- **Neu: Start-Check.** `#cb start` meldet sofort, wenn Lampe, Kiste, Abstand, Wurfrichtung oder GS-Befehle nicht stimmen.
- **Neu: Meldung im Plot-Chat**, wenn der Chunk kaputt ist und wenn es weitergeht. Kommt sie nicht im Plot-Chat an, schreibt der Bot nichts mehr. Befehle und Texte stehen im Menü.
- **Neu: Rückzahlung.** Zahlt jemand, während der Bot weg ist, bekommt er denselben Betrag zurück und eine private Nachricht. Der Bot wartet vorher 8 Sek., ob ein anderes Addon schon zurückzahlt, und zahlt nie zweimal. Bei Spielern mit Zeichen hinter dem Namen oder Nicknamen (`~`) gibt es nur einen Hinweis im eigenen Chat. Im Menü abschaltbar.

### 1.0.4
- **Fix: Bot hat in die falsche Richtung geworfen.** Der Server wirft ein Item immer in die Richtung, in die der Spieler schaut. Nach dem Griff in die Kiste hat der Bot aber zur Kiste geschaut, und nach dem Teleport zurück in die Richtung, die der GS-Home vorgibt. Das Item landete dadurch oft nicht im Trichter, und der Chunk wurde fälschlich als kaputt gemeldet. Jetzt speichert `#cb pos` die Wurfrichtung, und der Bot dreht sich vor jedem Wurf wieder genau dorthin.
- **Fix: Wurf kam zu früh beim Server an.** Slot-Wechsel und Drehung waren eventuell noch nicht beim Server, wenn schon geworfen wurde. Jetzt wartet der Bot 0,3 Sek. vor dem Wurf.
- **Fix: Kisten-Spam bei vollem Inventar.** Passte der Stack nicht ins Inventar, hätte der Bot die Kiste alle paar Sekunden neu geöffnet. Jetzt versucht er es höchstens alle 30 Sek.
- Meldung bei leerer Kiste sagt jetzt, wann der nächste Versuch kommt.

### 1.0.3
- **Fix: Bot konnte keine Items aus der Kiste nehmen.** Er hat im ersten Moment zugegriffen, in dem die Kiste aufging. Da hatte der Server den Kisten-Inhalt oft noch gar nicht geschickt, also fand er nichts. Jetzt wartet er vor dem Öffnen, vor dem Nehmen und vor dem Schließen.
- **Neu: „Kisten-Delay (ms)“ im Menü** (Standard 1000 ms, einstellbar 100 bis 10000). Klappt es mit 1000 nicht, auf 2000 oder 3000 stellen.

### 1.0.2
- **Fix: Lampe wurde vor dem Wurf geprüft.** Der Bot hat die Lampe schon kontrolliert, bevor er das Item geworfen hatte. War sie in dem Moment aus, galt der Chunk sofort als kaputt. Jetzt wirft er zuerst und achtet dann während der ganzen Wartezeit darauf, ob die Lampe angeht. Ein kurzes Aufleuchten reicht.

### 1.0.1
- **Neu: Ingame-Befehle** `#cb start`, `stop`, `status`, `pos`, `lampe` und `kiste`. Damit musst du keine Koordinaten mehr abtippen.
- Versionsnummer eingeführt.

### Build und Technik (seit 1.0)
- **Fix: Zahlenfelder im Menü hätten nicht kompiliert.** Die LabyMod-API hat für Zahlenfelder keinen Konstruktor, der automatisch speichert. Die Felder speichern ihre Werte jetzt selbst.
- **Fix: Build auf GitHub ging nicht mehr.** Das alte ForgeGradle 2.1 ist nicht mehr erreichbar. Der Build läuft jetzt mit Loom, und die .jar wird mit Vanilla-Namen gebaut, sonst lädt LabyMod das Addon nicht.
- Jede neue Version wird automatisch gebaut und hier als Release veröffentlicht.

## Bekannte Grenzen
- Die Kiste darf höchstens etwa 4 Blöcke von der Bot-Position entfernt sein.
- Die Lampe muss beim Bot geladen sein. Steht an den Koordinaten keine Lampe, gibt es kein Urteil (oder „Lampe prüfen“ im Menü ausschalten).
- Ein Anti-Cheat auf dem Server könnte auf das schnelle Drehen und Klicken reagieren.
- Ob Bots auf deinem Server erlaubt sind, prüfst du bitte selbst.
