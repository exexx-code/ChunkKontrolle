package de.chunkbug;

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
    private static final long PAUSE = 30_000;        // Pause nach einem Fehler (Kiste leer, Wurf geht nicht)
    private static final long TP_CHECK = 20_000;     // solange darf der Teleport weg vom GS dauern
    private static final long RETURN_RETRY = 60_000;
    private static final int MAX_TRIES = 3;

    boolean enabled, checkLamp;
    int waitSeconds, awayMinutes, chestDelay;
    String awayCommand = "", returnCommand = "";
    long awayUntil; // > 0: Bot ist weg oder auf dem Rückweg. Wird gespeichert, damit er auch nach einem Neustart zurückkommt.

    State state = State.IDLE;
    private long stateSince, arrivedAt = -1, pauseUntil;
    private int throwTries, awayTries, signedBefore, lyingBefore;
    private boolean lampSeenOn, lampSeenOff, lampWarned;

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
    abstract void saveAwayUntil();

    /** Nach Start/Stop: alles auf Anfang. */
    void reset() {
        set(State.IDLE);
        pauseUntil = 0;
        throwTries = 0;
        lampWarned = false;
        setAwayUntil(0);
    }

    /** Nach dem Laden der Einstellungen: war der Bot beim Beenden weg, macht er dort weiter. */
    void resume() {
        awayTries = MAX_TRIES; // Weg-Befehl nicht noch einmal schicken
        set(awayUntil > 0 ? State.AWAY : State.IDLE);
    }

    void tick() {
        if (!enabled) return;
        long now = now(), since = now - stateSince;
        boolean atPos = atPos();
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
                if (!atPos || now - arrivedAt < SETTLE || now < pauseUntil || !inventoryFree()) return;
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
                    msg("§cItem lässt sich nicht werfen (Server lehnt es ab). Nächster Versuch in 30s.");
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
                    if (!atPos) { msg("Gehe zurück zur Bot-Position."); command(returnCommand); }
                    set(State.RETURNING);
                } else if (atPos && awayTries < MAX_TRIES && since >= TP_CHECK) {
                    awayTries++;
                    msg("§eNoch auf der Bot-Position – schicke den Weg-Befehl nochmal.");
                    command(awayCommand);
                    set(State.AWAY);
                }
                return;

            case RETURNING:
                if (atPos) { msg("Zurück – teste weiter."); setAwayUntil(0); set(State.IDLE); }
                else if (since >= RETURN_RETRY) { command(returnCommand); set(State.RETURNING); }
                return;

            case CHEST_LOOK:
                lookAtChest();
                if (since < chestDelay) return;
                if (!inventoryFree()) { set(State.IDLE); return; }
                clickChest();
                set(State.CHEST_OPEN);
                return;

            case CHEST_OPEN:
                if (chestOpen()) set(State.CHEST_TAKE);
                else if (since > 5_000 + chestDelay) chestFailed("Kiste ging nicht auf – Koordinaten/Abstand prüfen.");
                return;

            case CHEST_TAKE: // warten, bis der Server den Inhalt geschickt hat
                if (since < chestDelay) return;
                if (!chestOpen()) { chestFailed("Kiste wurde vorzeitig geschlossen."); return; }
                if (!takeFromChest()) { closeChest(); chestFailed("Keine signierten Items mehr in der Kiste!"); return; }
                set(State.CHEST_CLOSE);
                return;

            case CHEST_CLOSE:
                if (since < chestDelay) return;
                if (chestOpen()) closeChest();
                if (signedCount() == 0) { chestFailed("Item kam nicht im Inventar an – ist es voll?"); return; }
                msg("Signierte Items aus der Kiste genommen.");
                set(State.IDLE);
        }
    }

    private void judge() {
        if (lyingCount() > lyingBefore) { broken("Item nach " + waitSeconds + "s nicht eingesaugt"); return; }
        if (signedCount() >= signedBefore) { broken("Item nicht eingesaugt, Bot hat es wieder aufgehoben"); return; }
        if (checkLamp && !lampSeenOn && lampSeenOff) { broken("Lampe ist nach dem Wurf nicht angegangen"); return; }
        if (checkLamp && !lampSeenOn && !lampWarned) {
            lampWarned = true;
            msg("§eKeine Lampe an den Koordinaten gefunden – prüfe nur den Trichter.");
        }
        msg("§aChunk OK – Item eingesaugt" + (lampSeenOn ? ", Lampe ging an." : "."));
        set(State.IDLE);
    }

    private void broken(String reason) {
        msg("§cChunk KAPUTT (" + reason + ") – gehe " + awayMinutes + " Min. weg.");
        command(awayCommand);
        awayTries = 1;
        setAwayUntil(now() + awayMinutes * 60_000L);
        set(State.AWAY);
    }

    private void chestFailed(String reason) {
        msg("§c" + reason + " Nächster Versuch in 30s.");
        pauseUntil = now() + PAUSE;
        set(State.IDLE);
    }

    private void watchLamp() {
        int l = lamp();
        if (l == LAMP_ON) lampSeenOn = true;
        else if (l == LAMP_OFF) lampSeenOff = true;
    }

    private void setAwayUntil(long t) {
        if (awayUntil == t) return;
        awayUntil = t;
        saveAwayUntil();
    }

    private void set(State s) { state = s; stateSince = now(); }
}
