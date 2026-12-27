![Valcoba CPI Store and Forward](docs/images/banner.png)

# Valcoba CPI Store and Forward

[English](README.md) | Deutsch

Der Empfänger ist 20 Minuten weg, und jemand muss alle Nachrichten von Hand noch einmal schicken. Dieses Paket für die SAP Cloud Integration nimmt euch das ab: Euer Flow gibt die Nachricht ab und ist fertig. Das Paket speichert sie, stellt sie zu, versucht es bei Bedarf erneut und parkt sie, wenn nichts mehr hilft.

- **Euer Flow wartet nicht:** Er ist fertig, sobald die Nachricht gespeichert ist.
- **Versucht es erneut, aber nicht ewig:** Nach 1, 2, 4 ... Minuten, höchstens alle 60 Minuten. Nach einer Grenze, die ihr festlegt, wird die Nachricht geparkt und schlägt endgültig fehl. So merkt es auch euer Alerting.
- **Merkt, wenn Wiederholen nichts bringt:** Lehnt der Empfänger die Nachricht selbst ab, zum Beispiel mit Status 422, wird sie sofort geparkt.
- **Nichts muss neu erzeugt werden:** Ursache beheben, einen Flow deployen, und alle geparkten Nachrichten gehen raus.
- **Ein Paket für alle Empfänger:** Pro Empfänger braucht es nur einen winzigen Ziel-Flow. Eine Vorlage für HTTP ist dabei.
- **Keine JMS-Queues nötig.** Der Data Store der Cloud Integration reicht.

## So funktioniert es

| Schritt | Flow | Was passiert |
| --- | --- | --- |
| 1 | Euer Flow | Setzt den Header `ForwardTo` und ruft `/valcoba/forward` auf |
| 2 | Valcoba Store and Forward | Speichert die Nachricht, stellt sie zu, wiederholt, parkt |
| 3 | Ziel-Flow, zum Beispiel Valcoba Forward to HTTP | Schickt die Nachricht an den Empfänger |
| bei Bedarf | Valcoba Forward Resend | Stellt die geparkten Nachrichten zu |

## Einrichten

1. Legt in der Cloud Integration ein Paket an und fügt [die ZIP-Dateien](package) über **Add > Script Collection** oder **Integration Flow** und **Upload** hinzu. Voraussetzung ist **Scripts 2.x**.
2. Deployt die Script Collection `Valcoba_CPI_Forward`, danach **Valcoba Store and Forward**.
3. Tragt in **Valcoba Forward to HTTP** über **Configure** die Adresse und die Zugangsdaten eures Empfängers ein und deployt den Flow. Für weitere Empfänger kopiert ihr ihn und gebt jeder Kopie eine eigene `address`, zum Beispiel `/forward/crm`. Andere Anmeldearten wählt ihr im HTTP-Kanal aus.
4. Setzt in eurem Flow den Header `ForwardTo` in einem Content Modifier auf diese Adresse und ruft `/valcoba/forward` mit einem **ProcessDirect**-Empfänger auf.

Ihr könnt auch einen eigenen Flow als Ziel nehmen. Er braucht nur einen ProcessDirect-Sender. **Wichtig:** Hat er einen Exception Subprocess mit normalem Ende, denkt das Paket, alles sei gut. Nehmt dort ein Error End Event.

## Ausprobieren

Im Ordner [demo](demo) liegen ein Empfänger, den ihr absichtlich kaputt machen könnt, und ein Sender.

1. Tragt in **Valcoba Forward to HTTP** eure eigene Runtime als Adresse ein: `https://<runtime>/http/valcoba/forward-demo`, dazu Client-ID und Client-Secret eines Service Keys (Plan **integration-flow**) als User Credentials.
2. Deployt **Valcoba Forward Demo Receiver**. Er antwortet mit Status 503, ist also gerade weg.
3. Deployt **Valcoba Forward Demo Sender**. Er schickt pro Deployment eine Bestellung. Die Zustellung steht auf **Retry**.
4. Setzt beim Empfänger den Parameter `status` auf `200` und deployt ihn. Mit der nächsten Wiederholung kommt die Bestellung an.
5. Setzt `status` auf `422` und deployt Empfänger und Sender noch einmal. Diese Bestellung wird sofort geparkt.

## Wenn etwas schiefgeht

| Fall | Was passiert |
| --- | --- |
| Header `ForwardTo` fehlt oder ist falsch | Euer Flow bekommt den Fehler sofort |
| Empfänger nicht erreichbar, Status 503, 429, 404 ... | Klarer Fehler, neuer Versuch |
| Kein Ziel-Flow | Klarer Fehler, neuer Versuch. Flow deployen, und die Nachricht wird zugestellt. |
| Status 400, 413, 415 oder 422 | Wird sofort geparkt. Die Liste ändert ihr mit `parkOnStatus`. |
| Nach `parkAfter` Minuten (24 Stunden) noch nicht zugestellt | Original-Nachricht im Data Store `VALCOBA_FORWARD_PARKED`, Status der Nachricht **Failed**, mit dem Grund als Anhang |

### Geparkte Nachrichten zustellen

1. Behebt die Ursache.
2. Deployt **Valcoba Forward Resend**.
3. Ist der Data Store leer, nehmt den Flow wieder weg (Undeploy). Sonst schickt er neu geparkte Nachrichten sofort weiter, auch wenn sie noch niemand angeschaut hat.

**Geparkte Nachrichten werden nach 30 Tagen gelöscht.** Sorgt dafür, dass jemand den Alarm bekommt.

[Alle Einstellungen (Englisch)](docs/reference.md)

## Gut zu wissen

- **Nicht für Frage und Antwort.** Braucht euer Flow die Antwort des Empfängers, muss er darauf warten. Da hilft kein Speicher.
- **Beim Abholen von Dateien braucht ihr das meist nicht.** Bei SFTP- und SMB-Sendern bleibt eine Datei normalerweise auf dem Server liegen, wenn die Verarbeitung scheitert. Dieses Paket ist für den Weg zum Empfänger.
- **Die Reihenfolge ist nicht garantiert.** Muss eine Nachricht warten, überholen sie die späteren.
- **Dieselbe Nachricht kann zweimal ankommen,** zum Beispiel wenn der Empfänger sie verarbeitet, aber die Antwort verloren geht. Deshalb schickt jeder Versuch denselben `Idempotency-Key` im HTTP-Header mit. Prüfen muss ihn der Empfänger.
- **Ein langsamer Empfänger bremst die anderen,** weil die Nachrichten nacheinander zugestellt werden. Gebt ihm eine eigene Kopie des Flows mit eigenem `entry` und eigenen Data Stores.
- **Richtet euer Alerting auf Valcoba Store and Forward ein, nicht auf den Ziel-Flow.** Der Ziel-Flow steht nach jedem einzelnen Versuch auf **Failed**. Store and Forward bleibt auf **Retry** und geht erst auf **Failed**, wenn die Nachricht geparkt ist.
- **Für grosse Mengen nehmt JMS-Queues,** wenn eure Edition sie enthält. Der Data Store ist in der Grösse begrenzt.
- Für IDocs und ABAP-Proxys: siehe [Valcoba CPI Routing](https://github.com/valcoba/valcoba-cpi-routing).
- Das Script wird automatisch mit unserem [CPI Groovy Tester](https://github.com/valcoba/v-cpi-groovy-tester) getestet. Die Flows liefen mit der Demo auf der SAP Cloud Integration.

## Support

Eröffnet ein Issue oder schreibt an sap.services@valcoba.com. Eure Schnittstellen klingeln nachts jemanden aus dem Bett? [Valcoba](https://valcoba.com) hilft euch, das zu ändern.

## Lizenz

[Apache License 2.0](LICENSE), Copyright 2026 Valcoba AG. Ohne Gewährleistung. Bitte vor dem produktiven Einsatz testen.
