package de.chunkbug;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ablauf des Bots, ohne Minecraft-Klassen, damit er ohne Spiel testbar ist (siehe ChunkBotTest).
 * Alles, was das Spiel betrifft, liefert ChunkBugAddon über die abstrakten Methoden.
 */
abstract class ChunkBot {

    enum State { IDLE, SELECTED, THROWN, WAITING, AWAY, RETURNING, CHEST_LOOK, CHEST_OPEN, CHEST_TAKE, CHEST_CLOSE }

    static final int LAMP_NONE = -1, LAMP_OFF = 0, LAMP_ON = 1;

    private static final long SETTLE = 3_000;        // nach der Ankunft warten, bis Blöcke und Items geladen sind
    private static final long AIM = 300;             // Slot und Drehung müssen vor dem Wurf beim Server sein
    private static final long THROW_CONFIRM = 5_000;
    private static final long CHEST_WAIT = 5_000;    // solange bleibt die Kiste zusätzlich offen, bis ein signiertes Item auftaucht
    private static final long PAUSE = 30_000;        // Pause nach einem Fehler (Kiste leer, Wurf geht nicht)
    private static final long TP_CHECK = 20_000;     // solange darf der Teleport weg vom GS dauern
    private static final long RETURN_RETRY = 60_000;
    private static final int MAX_TRIES = 3;
    private static final long SEND_GAP = 2_500;      // Abstand zwischen Befehlen, damit es nicht als Spam gilt
    private static final long REFUND_WAIT = 8_000;   // erst abwarten, ob ein anderes Addon (Velociraptor) selbst zurückzahlt
    private static final long REFUND_CONFIRM = 60_000;
    private static final long PLOT_CONFIRM = 5_000;

    // Nur die echte Server-Zeile: beginnt direkt mit "Rang ┃ Name". Chat-Zeilen haben davor oder dazwischen » : [ ] und fallen durch.
    private static final Pattern PAID = Pattern.compile("^\\S+ ┃ (!?\\w{2,16}) hat dir \\$([\\d,]+(?:\\.\\d{1,2})?) gegeben\\.[\\s\\[\\]✔]*$");
    private static final Pattern PAID_COLOR = Pattern.compile("(?<!§f) §r§ahat dir \\$");
    private static final Pattern SENT = Pattern.compile("^Du hast \\S+ ┃ (!?\\w{2,16}) \\$([\\d,]+(?:\\.\\d{1,2})?) gegeben\\.");

    private static class Refund {
        final String name, amount, cmd; final long at; boolean queued; long sentAt;
        Refund(String name, String amount, long at) { this.name = name; this.amount = amount; this.at = at; cmd = "/pay " + name + " " + amount; }
    }

    boolean enabled, checkLamp, refund;
    int waitSeconds, awayMinutes, chestOpenDelay, chestTakeDelay, chestCloseDelay;
    String awayCommand = "", returnCommand = "", plotOn = "", plotOff = "", textBusy = "", textDone = "", textRefund = "", lockCommands = "", unlockCommands = "";
    long awayUntil; // > 0: Bot ist weg oder auf dem Rückweg. Wird gespeichert, damit er auch nach einem Neustart zurückkommt.
    boolean locked; // Plot ist gesperrt. Wird auch gespeichert, sonst bliebe es nach einem Neustart zu.

    State state = State.IDLE;
    private long stateSince, arrivedAt = -1, pauseUntil;
    boolean done; // Test bestanden: nichts mehr werfen bis zum nächsten Beitritt oder #cb start
    private int chestTries, throwTries, awayTries, signedBefore, lyingBefore;
    private boolean lampSeenOn, lampSeenOff;
    private final Deque<String> outbox = new ArrayDeque<>();
    private final List<Refund> refunds = new ArrayList<>();
    private long nextSend, plotSentAt;
    private String plotText;               // wartet darauf, im Plot-Chat zu erscheinen
    private boolean plotActive, plotBroken, busyAnnounced, problemReported;

    abstract long now();
    abstract boolean atPos();
    /** false, solange eine Kiste oder ein anderes Inventar offen ist. */
    abstract boolean inventoryFree();
    /** Anzahl signierter Items im Inventar. */
    abstract int signedCount();
    /** Anzahl signierter Items, die rund um die Bot-Position am Boden liegen. */
    abstract int lyingCount();
    /** Signiertes Item in die Hand nehmen. */
    abstract void selectSigned();
    abstract boolean holdingSigned();
    abstract void aim();
    abstract void throwOne();
    abstract int lamp();
    abstract void lookAtChest();
    abstract void clickChest();
    abstract boolean chestOpen();
    /** Einen signierten Stack nehmen. false = keiner in der Kiste. */
    abstract boolean takeFromChest();
    abstract void closeChest();
    abstract void command(String cmd);
    abstract void msg(String text);
    /** Erste Zeile = Überschrift der Karte, ihr Symbol bestimmt die Farbe, der Rest ist der Text. */
    abstract void discord(String text);
    abstract void saveState();

    /** Nach Start/Stop: alles auf Anfang. */
    void reset() {
        set(State.IDLE);
        pauseUntil = 0;
        done = false;
        chestTries = throwTries = 0;
        for (String c : commands(unlockCommands)) if (outbox.contains(c)) locked = true; // Entsperren war noch nicht fertig
        if (locked) msg("§eDas Plot ist evtl. noch gesperrt. Der Bot entsperrt es beim nächsten „Chunk OK“, oder du machst es selbst: " + unlockCommands);
        outbox.clear();
        if (plotActive) command(plotOff);
        plotActive = plotBroken = busyAnnounced = problemReported = false;
        plotText = null;
        for (Refund r : refunds) if (r.sentAt == 0) msg("§cNicht zurückgezahlt: " + r.name + " $" + r.amount);
        refunds.clear();
        setAwayUntil(0);
    }

    /** Neu beigetreten, Server gewechselt oder neu gestartet: der Chunk kann jetzt kaputt sein, also wieder testen. */
    void rejoined() { done = false; }

    /** Nach dem Laden der Einstellungen: war der Bot beim Beenden weg, macht er dort weiter. */
    void resume() {
        awayTries = MAX_TRIES; // Weg-Befehl nicht noch einmal schicken
        set(awayUntil > 0 ? State.AWAY : State.IDLE);
    }

    void tick() {
        if (!enabled) return;
        long now = now(), since = now - stateSince;
        boolean atPos = atPos();
        handleRefunds(now);
        flush(now);
        if (!atPos) arrivedAt = -1;
        else if (arrivedAt < 0) arrivedAt = now;

        if (!atPos && state != State.IDLE && state != State.AWAY && state != State.RETURNING) {
            // weggeschubst, teleportiert oder Server-Neustart: kein Urteil über den Chunk möglich
            if (chestOpen()) closeChest();
            msg("§eNicht mehr auf der Bot-Position – Test abgebrochen.");
            set(State.IDLE);
            return;
        }

        switch (state) {
            case IDLE:
                if (done || !atPos || now - arrivedAt < SETTLE || now < pauseUntil || !inventoryFree()) return;
                if (signedCount() == 0) { set(State.CHEST_LOOK); return; }
                selectSigned();
                aim();
                set(State.SELECTED);
                return;

            case SELECTED:
                aim(); // jeden Tick, falls Maus oder anderes Addon dazwischenfunkt
                if (since < AIM) return;
                if (!inventoryFree() || !holdingSigned()) { set(State.IDLE); return; } // nie ein anderes Item werfen
                signedBefore = signedCount();
                lyingBefore = lyingCount();
                lampSeenOn = lampSeenOff = false;
                throwOne();
                set(State.THROWN);
                return;

            case THROWN: // erst wenn der Server das Item aus dem Inventar genommen hat, zählt der Wurf
                watchLamp();
                if (signedCount() < signedBefore) { throwTries = 0; set(State.WAITING); return; }
                if (since < THROW_CONFIRM) return;
                if (++throwTries >= MAX_TRIES) {
                    throwTries = 0;
                    problem("Item lässt sich nicht werfen (Server lehnt es ab).");
                    pauseUntil = now + PAUSE;
                }
                set(State.IDLE);
                return;

            case WAITING:
                watchLamp();
                if (since < waitSeconds * 1000L) return;
                judge();
                return;

            case AWAY:
                if (now >= awayUntil) {
                    if (!atPos) { msg("Gehe zurück zur Bot-Position."); outbox.addFirst(returnCommand); }
                    set(State.RETURNING);
                } else if (atPos && awayTries < MAX_TRIES && !outbox.contains(awayCommand) && now - stateSince >= TP_CHECK) {
                    awayTries++;
                    msg("§eNoch auf der Bot-Position – schicke den Weg-Befehl nochmal.");
                    outbox.addFirst(awayCommand);
                    set(State.AWAY);
                }
                return;

            case RETURNING:
                if (atPos) { msg("Zurück – teste weiter."); discord("🔄 Neuer Test\nBot ist zurück auf seiner Position und testet den Chunk noch einmal."); setAwayUntil(0); set(State.IDLE); }
                else if (since >= RETURN_RETRY) { outbox.addFirst(returnCommand); set(State.RETURNING); }
                return;

            case CHEST_LOOK:
                lookAtChest();
                if (since < chestOpenDelay) return;
                if (!inventoryFree()) { set(State.IDLE); return; }
                clickChest();
                set(State.CHEST_OPEN);
                return;

            case CHEST_OPEN:
                if (chestOpen()) set(State.CHEST_TAKE);
                else if (since > CHEST_WAIT) chestFailed("Kiste ging nicht auf – Koordinaten/Abstand prüfen.");
                return;

            case CHEST_TAKE: // offen lassen und weiterschauen, bis der Server den Inhalt geschickt hat
                if (since < chestTakeDelay) return;
                if (!chestOpen()) {
                    if (++chestTries < MAX_TRIES) set(State.IDLE); // gleich nochmal öffnen
                    else chestFailed("Kiste geht immer wieder von selbst zu.");
                } else if (takeFromChest()) set(State.CHEST_CLOSE);
                else if (since >= chestTakeDelay + CHEST_WAIT) chestFailed("Keine signierten Items mehr in der Kiste!");
                return;

            case CHEST_CLOSE:
                if (since < chestCloseDelay) return;
                if (signedCount() == 0) { // Server hat den Klick abgelehnt und das Item zurückgelegt
                    if (++chestTries < MAX_TRIES) set(chestOpen() ? State.CHEST_TAKE : State.IDLE);
                    else chestFailed("Item kam nicht im Inventar an – ist es voll?");
                    return;
                }
                chestTries = 0;
                if (chestOpen()) closeChest(); // erst raus, wenn das Item sicher da ist
                msg("Ein signiertes Item aus der Kiste genommen.");
                set(State.IDLE);
        }
    }

    private void judge() {
        if (lyingCount() > lyingBefore) { broken("Item nach " + waitSeconds + "s nicht eingesaugt"); return; }
        if (signedCount() >= signedBefore) { broken("Item nicht eingesaugt, Bot hat es wieder aufgehoben"); return; }
        if (checkLamp && !lampSeenOn && lampSeenOff) { broken("Lampe ist nach dem Wurf nicht angegangen"); return; }
        if (checkLamp && !lampSeenOn) { // die Lampe am letzten Trichter entscheidet, der erste Trichter allein beweist nichts
            problem("Keine Lampe an den Koordinaten gefunden – kein Urteil möglich. Setz sie mit #cb lampe.");
            pauseUntil = now() + PAUSE;
            set(State.IDLE);
            return;
        }
        done = true;
        msg("§aChunk OK – Item eingesaugt" + (lampSeenOn ? ", Lampe ging an." : ".") + " Nächster Test nach dem nächsten Beitritt oder #cb start.");
        boolean wasLocked = locked; // gespeichert, busyAnnounced nicht: nach einem Neustart weiß nur das noch, dass der Chunk kaputt war
        if (locked) { outbox.addAll(commands(unlockCommands)); locked = false; saveState(); }
        boolean wasBusy = busyAnnounced;
        if (busyAnnounced) {
            busyAnnounced = false;
            plotChat(textDone);
        }
        if (wasBusy || wasLocked) discord("✅ Chunk ist wieder OK\nTest bestanden, es geht normal weiter.");
        else discord(problemReported ? "✅ Problem behoben\nTest bestanden, der Chunk ist OK." : "✅ Chunk OK\nTest bestanden, der Chunk funktioniert.");
        problemReported = false;
        set(State.IDLE);
    }

    private void broken(String reason) {
        msg("§cChunk KAPUTT (" + reason + ") – gehe " + awayMinutes + " Min. weg.");
        discord("🚨 Chunk ist kaputt\n**Grund:** " + reason + "\n**Nächster Test:** in " + awayMinutes + " Minuten");
        if (!busyAnnounced) { busyAnnounced = true; plotChat(textBusy); } // vor dem Teleport, sonst landet es auf dem anderen GS
        List<String> lock = commands(lockCommands);
        if (!locked && !lock.isEmpty()) { outbox.addAll(lock); locked = true; }
        outbox.add(awayCommand);
        awayTries = 1;
        setAwayUntil(now() + awayMinutes * 60_000L);
        set(State.AWAY);
    }

    /** Meldet im Chat jedes Mal, auf Discord nur einmal bis zum nächsten OK. */
    private void problem(String reason) {
        msg("§c" + reason + " Nächster Versuch in 30s.");
        if (!problemReported) { problemReported = true; discord("⚠️ Test nicht möglich\n" + reason); }
    }

    /** "/a; /b" -> [/a, /b]. Alles ohne / fällt weg, sonst landet es im Chat. */
    static List<String> commands(String list) {
        List<String> result = new ArrayList<>();
        for (String c : list.split(";")) if (c.trim().startsWith("/")) result.add(c.trim());
        return result;
    }

    private void chestFailed(String reason) {
        chestTries = 0;
        if (chestOpen()) closeChest();
        problem(reason);
        pauseUntil = now() + PAUSE;
        set(State.IDLE);
    }

    /** Alle eingehenden Chat-Zeilen. formatted = mit Farbcodes. */
    void onMessage(String formatted, String plain) {
        plain = plain.replaceAll("§.", ""); // andere Addons hängen Text mit Farbcodes an
        if (plotText != null && plain.startsWith("[Plot-Chat]") && plain.contains(plotText)) plotText = null;
        if (!enabled) return;
        Matcher sent = SENT.matcher(plain);
        if (sent.find()) { // von uns oder von Velociraptor zurückgezahlt: erledigt
            for (Iterator<Refund> i = refunds.iterator(); i.hasNext(); ) {
                Refund r = i.next();
                if (r.name.equals(sent.group(1)) && sameAmount(r.amount, sent.group(2))) {
                    if (r.sentAt == 0) outbox.remove(r.cmd);
                    i.remove();
                    break;
                }
            }
            return;
        }
        // Nur wenn der Bot weg ist: auf seiner Position kann Velociraptor die Zahlung gerade normal bearbeiten
        if (!refund || atPos() || (state != State.AWAY && state != State.RETURNING)) return;
        if (!plain.contains(" hat dir $") || !PAID_COLOR.matcher(formatted).find()) return;
        Matcher paid = PAID.matcher(plain);
        if (paid.find()) refunds.add(new Refund(paid.group(1), paid.group(2).replace(",", ""), now()));
        else msg("§cZahlung nicht sicher erkannt, bitte selbst prüfen: " + plain);
    }

    private static boolean sameAmount(String a, String b) {
        return new java.math.BigDecimal(a).compareTo(new java.math.BigDecimal(b.replace(",", ""))) == 0;
    }

    private void handleRefunds(long now) {
        for (Iterator<Refund> i = refunds.iterator(); i.hasNext(); ) {
            Refund r = i.next();
            if (!r.queued && now - r.at >= REFUND_WAIT) {
                r.queued = true;
                outbox.add(r.cmd);
                if (!textRefund.trim().isEmpty()) outbox.add("/msg " + r.name + " " + textRefund.trim());
            } else if (r.sentAt > 0 && now - r.sentAt >= REFUND_CONFIRM) { // nie nochmal zahlen, nur melden
                i.remove();
                msg("§cRückzahlung an " + r.name + " ($" + r.amount + ") wurde nicht bestätigt, bitte prüfen.");
            }
        }
    }

    private void plotChat(String text) {
        text = text.trim();
        if (plotBroken || text.isEmpty() || text.startsWith("/") || plotOn.trim().isEmpty()) return;
        outbox.add(plotOn);
        outbox.add(text);
        outbox.add(plotOff);
    }

    /** Schickt höchstens alle 2,5s einen Befehl. */
    private void flush(long now) {
        if (plotText != null && now - plotSentAt >= PLOT_CONFIRM) {
            plotText = null;
            plotBroken = true;
            msg("§cNachricht kam nicht im Plot-Chat an. Schreibe nichts mehr, bis du #cb start eingibst – Plot-Chat-Befehl im Menü prüfen.");
        }
        if (outbox.isEmpty() || now < nextSend) return;
        String cmd = outbox.poll();
        nextSend = now + SEND_GAP;
        if (state == State.AWAY && cmd.equals(awayCommand)) stateSince = now; // ab jetzt auf den Teleport warten, nicht ab dem Einreihen
        if (cmd.equals(plotOn)) plotActive = true;
        else if (cmd.equals(plotOff)) plotActive = false;
        else if (cmd.startsWith("/pay ")) {
            for (Refund r : refunds) if (r.sentAt == 0 && r.cmd.equals(cmd)) { r.sentAt = now; break; }
        } else if (!cmd.startsWith("/")) { plotText = cmd; plotSentAt = now; }
        command(cmd);
    }

    private void watchLamp() {
        int l = lamp();
        if (l == LAMP_ON) lampSeenOn = true;
        else if (l == LAMP_OFF) lampSeenOff = true;
    }

    private void setAwayUntil(long t) {
        if (awayUntil == t) return;
        awayUntil = t;
        saveState();
    }

    private void set(State s) { state = s; stateSince = now(); }
}
