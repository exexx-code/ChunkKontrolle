package de.chunkbug;

import java.util.ArrayList;
import java.util.List;

/** Spielt den Bot-Ablauf in einer simulierten Welt durch (1 Tick = 50 ms, Server antwortet verzögert). Start: gradle check */
public class ChunkBotTest {

    static class Sim extends ChunkBot {
        long time = 1_000_000;
        boolean atPos = true, hopper = true, lampWired = true, lampExists = true, serverDrops = true, pickup, chestReachable = true, invFull, tpWorks = true;
        boolean open, holding, otherAddonSwitchesSlot;
        int mostInv, inv, lying, chest = 64, thrown, wrongThrown, lampTicks, tps, clicks;
        long contentDelay, openedAt, clickLag = 300; int rejectClicks, autoClose, stolen; // Kiste: Inhalt kommt später, Server lehnt Klicks ab, Kiste geht von selbst zu
        long tpAt = -1; boolean tpTo;
        final List<long[]> queue = new ArrayList<>(); // {Zeitpunkt, Aktion}
        final List<String> log = new ArrayList<>();

        Sim() { enabled = checkLamp = true; waitSeconds = 30; awayMinutes = 10; chestOpenDelay = 300; chestTakeDelay = chestCloseDelay = 400; awayCommand = "/weg"; returnCommand = "/zurück";
            refund = true; plotOn = "/p chat on"; plotOff = "/p chat off"; textBusy = "Kontrolle laeuft"; textDone = "Kontrolle fertig"; textRefund = "Geld zurueck"; }

        void run(double seconds) {
            for (long end = time + (long) (seconds * 1000); time < end; time += 50) {
                for (long[] q : new ArrayList<>(queue)) if (time >= q[0]) { queue.remove(q); server((int) q[1]); }
                if (tpAt >= 0 && time >= tpAt) { atPos = tpTo; tpAt = -1; }
                if (lampTicks > 0) lampTicks--;
                if (otherAddonSwitchesSlot) holding = false;
                tick();
            }
        }
        void server(int action) {
            if (action == 0) { // Wurf kommt an
                if (!serverDrops) return;
                inv--; lying++;
                queue.add(new long[]{time + 1000, 1});
                if (pickup) queue.add(new long[]{time + 2000, 2});
            } else if (action == 1 && hopper) { lying--; if (lampWired) lampTicks = 4; }
            else if (action == 2 && lying > 0) { lying--; inv++; }
            else if (action == 3) { open = true; openedAt = time; if (autoClose > 0) { autoClose--; queue.add(new long[]{time + 400, 4}); } }
            else if (action == 4) open = false;
            else if (action == 5) { inv -= stolen; chest += stolen; }
        }
        long count(String text) { return log.stream().filter(l -> l.contains(text)).count(); }

        long now() { return time; }
        boolean atPos() { return atPos; }
        boolean inventoryFree() { return !open; }
        int signedCount() { return inv; }
        int lyingCount() { return lying; }
        void selectSigned() { holding = inv > 0; }
        boolean holdingSigned() { return holding && inv > 0; }
        void aim() { }
        void throwOne() { if (holdingSigned()) { thrown++; queue.add(new long[]{time + 150, 0}); } else wrongThrown++; }
        int lamp() { return !lampExists ? LAMP_NONE : lampTicks > 0 ? LAMP_ON : LAMP_OFF; }
        void lookAtChest() { }
        void clickChest() { clicks++; if (chestReachable) queue.add(new long[]{time + 200, 3}); }
        boolean chestOpen() { return open; }
        boolean takeFromChest() { 
            if (chest == 0 || time - openedAt < contentDelay) return false;
            if (invFull) return true;
            inv++; stolen = 1; chest--; mostInv = Math.max(mostInv, inv); // Client zeigt es sofort, der Server kann es zurücknehmen
            if (rejectClicks > 0) { rejectClicks--; queue.add(new long[]{time + clickLag, 5}); }
            return true;
        }
        void closeChest() { open = false; }
        boolean plot, plotWorks = true, payEcho = true; int plotMsgs, globalMsgs, plotAway; long lastCmd = -9999; boolean tooFast;
        void command(String c) {
            log.add("CMD " + c);
            if (time - lastCmd < 2000) tooFast = true;
            lastCmd = time;
            if (c.equals("/weg") || c.equals("/zurück")) { tps++; if (tpWorks) { tpAt = time + 3000; tpTo = c.equals("/zurück"); } }
            else if (c.startsWith("/p chat")) plot = plotWorks && c.endsWith("on");
            else if (c.startsWith("/pay ") && payEcho) { String[] a = c.split(" "); onMessage("", "Du hast Supreme ┃ " + a[1] + " $" + a[2] + " gegeben."); }
            else if (!c.startsWith("/")) { if (!plot) globalMsgs++; else { plotMsgs++; if (!atPos) plotAway++; onMessage("", "[Plot-Chat][5;9] Supreme ┃ BotMax : " + c); } }
        }
        void pay(String line) { onMessage("§r§6Supreme§r§8 ┃ §r§6X §r§ahat dir $1 gegeben.§r", line); }
        boolean again = true; // für Dauerläufe: nach jedem OK so tun, als wäre der Bot neu beigetreten
        void msg(String t) { log.add(t); if (again && t.contains("Chunk OK")) rejoined(); }
        void saveState() { }
        final List<String> dc = new ArrayList<>();
        void discord(String t) { dc.add(t); }
    }

    static int tests;
    static void check(boolean ok, String name, Sim s) {
        tests++;
        if (!ok) throw new AssertionError(name + "\nZustand " + s.state + ", Discord " + s.dc + ", " + s.log);
    }

    public static void main(String[] args) {
        Sim s = new Sim(); s.run(300);
        check(s.count("Chunk OK") >= 8 && s.count("KAPUTT") == 0 && s.clicks == s.count("genommen") && s.count("Lampe ging an") >= 8, "Normalbetrieb: Kiste, werfen, OK", s);

        s = new Sim(); s.hopper = false; s.run(60);
        check(s.count("nicht eingesaugt") == 1 && s.count("CMD /weg") == 1 && !s.atPos, "Trichter kaputt -> weg", s);
        s.hopper = true; s.lying = 0; s.run(9 * 60); check(!s.atPos, "vor Ablauf der Weg-Zeit nicht zurück", s);
        s.run(150); check(s.atPos && s.count("CMD /zurück") == 1 && s.count("Chunk OK") >= 1, "nach 10 Min. zurück und weiter", s);

        s = new Sim(); s.serverDrops = false; s.run(60);
        check(s.count("Chunk OK") == 0 && s.count("KAPUTT") == 0 && s.count("nicht werfen") >= 1, "abgelehnter Wurf ist kein OK", s);

        s = new Sim(); s.hopper = false; s.pickup = true; s.run(60);
        check(s.count("Chunk OK") == 0 && s.count("wieder aufgehoben") == 1, "selbst aufgehobenes Item ist kein OK", s);

        s = new Sim(); s.otherAddonSwitchesSlot = true; s.run(60);
        check(s.wrongThrown == 0 && s.thrown == 0, "nie ein falsches Item werfen", s);
        s.otherAddonSwitchesSlot = false; s.run(60); check(s.count("Chunk OK") >= 1, "läuft danach weiter", s);

        s = new Sim(); s.run(20); check(s.state == ChunkBot.State.WAITING, "wartet", s);
        s.atPos = false; s.run(60);
        check(s.count("Chunk OK") == 0 && s.count("KAPUTT") == 0 && s.count("abgebrochen") == 1 && s.tps == 0, "wegteleportiert: kein Urteil", s);
        s.atPos = true; s.run(60); check(s.count("Chunk OK") >= 1, "zurück auf Position: weiter", s);

        s = new Sim(); s.lampWired = false; s.run(60); check(s.count("Lampe ist nach dem Wurf nicht") == 1, "Lampe bleibt aus -> kaputt", s);
        s = new Sim(); s.lampWired = false; s.checkLamp = false; s.run(60); check(s.count("Chunk OK") >= 1, "Lampenprüfung aus", s);
        s = new Sim(); s.lampExists = false; s.run(200);
        check(s.count("Keine Lampe") >= 2 && s.count("Chunk OK") == 0 && s.tps == 0, "keine Lampe gefunden: kein OK und kein Weggehen", s);

        s = new Sim(); s.lying = 5; s.run(120); check(s.count("Chunk OK") >= 2 && s.count("KAPUTT") == 0, "alte Items am Boden stören nicht", s);
        s = new Sim(); s.lying = 5; s.hopper = false; s.run(60); check(s.count("KAPUTT") == 1, "kaputt trotz alter Items erkannt", s);

        s = new Sim(); s.chest = 0; s.run(100); check(s.count("Keine signierten") >= 2 && s.clicks <= 4 && !s.open, "leere Kiste: Pause, Kiste zu", s);
        s.chest = 10; s.run(90); check(s.count("Chunk OK") >= 1, "Kiste nachgefüllt", s);
        s = new Sim(); s.invFull = true; s.run(100); check(s.count("ist es voll") >= 2 && s.clicks <= 4, "volles Inventar: kein Kisten-Spam", s);
        s = new Sim(); s.again = false; s.contentDelay = 4000; s.run(60);
        check(s.clicks == 1 && s.count("Keine signierten") == 0 && s.count("Chunk OK") >= 1, "Inhalt kommt spät: Kiste bleibt offen, Item wird genommen", s);
        s = new Sim(); s.again = false; s.rejectClicks = 2; s.run(60);
        check(s.clicks == 1 && s.count("aus der Kiste genommen") == 1 && s.count("Chunk OK") >= 1, "Server lehnt Klick ab: in derselben Kiste nochmal nehmen", s);
        s = new Sim(); s.again = false; s.autoClose = 2; s.run(60);
        check(s.clicks == 3 && s.count("aus der Kiste genommen") == 1 && s.count("Chunk OK") >= 1, "Kiste geht von selbst zu: gleich nochmal öffnen", s);
        s = new Sim(); s.chestReachable = false; s.run(100); check(s.count("ging nicht auf") >= 2 && s.clicks <= 4, "Kiste zu weit weg", s);
        s = new Sim(); s.inv = 5; s.open = true; s.run(60); check(s.thrown == 0, "offenes Inventar: nichts tun", s);

        s = new Sim(); s.hopper = false; s.tpWorks = false; s.run(300);
        check(s.count("CMD /weg") == 3 && s.count("KAPUTT") == 1, "Weg-Befehl höchstens dreimal", s);
        s = new Sim(); s.hopper = false; s.run(60); s.tpWorks = false; s.run(700); long tries = s.count("CMD /zurück"); s.tpWorks = true; s.run(90);
        check(tries >= 2 && s.atPos, "Zurück-Befehl wird wiederholt", s);

        Sim old = new Sim(); old.hopper = false; old.run(60);
        s = new Sim(); s.time = old.time; s.atPos = false; s.awayUntil = old.awayUntil; s.resume(); s.run(500);
        check(s.tps == 0, "Neustart während der Weg-Zeit: wartet weiter", s);
        s.run(200); check(s.atPos && s.count("Chunk OK") >= 1, "Neustart während der Weg-Zeit: kommt zurück", s);

        s = new Sim(); s.hopper = false; s.run(60); s.enabled = false; s.reset(); s.run(1000); check(s.tps == 1 && s.awayUntil == 0, "Stop: kein Teleport mehr", s);
        s = new Sim(); s.atPos = false; s.run(1000); check(s.log.isEmpty() && s.clicks == 0, "nicht auf Position: nichts tun", s);

        // Plot-Chat
        s = new Sim(); s.hopper = false; s.run(60);
        check(s.plotMsgs == 1 && s.globalMsgs == 0 && s.plotAway == 0 && !s.plot && !s.tooFast, "Plot-Chat: Meldung vor dem Teleport, danach wieder aus", s);
        s.hopper = true; s.lying = 0; s.run(700); check(s.plotMsgs == 2 && s.count("CMD Kontrolle fertig") == 1 && s.plotAway == 0, "Plot-Chat: genau eine Fertig-Meldung", s);
        s = new Sim(); s.run(3600); check(s.plotMsgs == 0, "läuft alles, schreibt der Bot nichts", s);
        s = new Sim(); s.hopper = false; s.plotWorks = false; s.run(60); s.hopper = true; s.lying = 0; s.run(900); check(s.count("Chunk OK") >= 1 && s.globalMsgs == 1 && s.count("nicht im Plot-Chat an") == 1, "falscher Plot-Chat-Befehl: nach einer Nachricht Schluss", s);

        // Rückzahlung
        String zahlt = "Supreme ┃ Max_1 hat dir $1,234,567.50 gegeben.";
        s = new Sim(); s.hopper = false; s.run(60); s.pay(zahlt); s.run(5); check(s.count("CMD /pay") == 0, "Rückzahlung wartet auf Velociraptor", s);
        s.run(90); check(s.count("CMD /pay Max_1 1234567.50") == 1 && s.count("CMD /pay") == 1 && s.count("CMD /msg Max_1 Geld") == 1 && s.count("nicht bestätigt") == 0, "genau einmal zurückgezahlt, genauer Betrag", s);
        s = new Sim(); s.hopper = false; s.run(60); s.pay(zahlt); s.run(3); s.onMessage("", "Du hast Supreme ┃ Max_1 $1,234,567.5 gegeben."); s.run(120); check(s.count("CMD /pay") == 0, "Velociraptor hat schon gezahlt: nicht doppelt", s);
        s = new Sim(); s.hopper = false; s.payEcho = false; s.run(60); s.pay(zahlt); s.run(200); check(s.count("CMD /pay") == 1 && s.count("nicht bestätigt") == 1, "ohne Bestätigung melden, nie nochmal zahlen", s);
        s = new Sim(); s.run(20); s.pay(zahlt); s.run(60); check(s.count("CMD /pay") == 0, "auf Position: Velociraptor macht das", s);
        s = new Sim(); s.hopper = false; s.tpWorks = false; s.run(60); s.pay(zahlt); s.run(60);
        check(s.state == ChunkBot.State.AWAY && s.count("CMD /pay") == 0, "Teleport klappt nicht, Bot steht noch da: keine Rückzahlung", s);
        s = new Sim(); s.hopper = false; s.refund = false; s.run(60); s.pay(zahlt); s.run(60); check(s.count("CMD /pay") == 0, "Rückzahlung ausgeschaltet", s);
        s = new Sim(); s.hopper = false; s.run(60);
        for (String f : new String[]{"Supreme ┃ Evil » hat dir $1,000 gegeben.", "[Plot-Chat][5;9] Supreme ┃ Evil : hat dir $1,000 gegeben.", "[Supreme ┃ Evil -> mir] hat dir $1,000 gegeben.",
                "@[CB1] Supreme ┃ Evil » Supreme ┃ Evil hat dir $1,000 gegeben.", "Supreme ┃ Evil ➥ hat dir $1,000 gegeben.", "[Clan] Supreme ┃ Evil hat dir $1,000 gegeben.", "Supreme ┃ Evil hat dir $1,000 gegeben. oder"}) s.pay(f);
        s.onMessage("§r§6Supreme§r§8 ┃ §r§6Evil§r§f hat dir $1,000 gegeben.", "Supreme ┃ Evil hat dir $1,000 gegeben.");
        s.run(60); check(s.count("CMD /pay") == 0, "gefälschte Zahlungen", s);
        s = new Sim(); s.hopper = false; s.run(60); for (int i = 0; i < 20; i++) s.pay("Hero ┃ Spieler" + i + " hat dir $5 gegeben.§r§a [✔]§r");
        s.run(200); check(s.count("CMD /pay") == 20 && !s.tooFast && s.count("nicht bestätigt") == 0, "20 Zahlungen: alle einmal, kein Spam", s);

        // Plot sperren und Discord
        String sperren = "/p deny *; /p deny *", frei = "/p undeny *;/p undeny *; /p undeny * ;/p trust Bot_1; huhu";
        s = new Sim(); s.hopper = false; s.lockCommands = sperren; s.unlockCommands = frei; s.run(100);
        check(s.count("CMD /p deny *") == 2 && s.tps == 1 && s.locked && !s.tooFast && s.log.indexOf("CMD /p deny *") > s.log.indexOf("CMD Kontrolle laeuft")
                && s.log.lastIndexOf("CMD /p deny *") < s.log.indexOf("CMD /weg"), "sperrt zweimal: nach der Meldung, vor dem Teleport", s);
        check(s.count("undeny") == 0 && s.dc.size() == 1 && s.dc.get(0).contains("kaputt"), "solange kaputt: bleibt gesperrt, eine Discord-Meldung", s);
        s.run(600); check(s.count("CMD /p deny *") == 2 && s.count("undeny") == 0 && s.count("KAPUTT") == 2, "wieder kaputt: nicht nochmal sperren", s);
        s.hopper = true; s.lying = 0; s.run(700);
        check(s.count("CMD /p undeny *") == 3 && s.count("CMD /p trust Bot_1") == 1 && s.count("huhu") == 0 && !s.locked && !s.tooFast
                && s.log.lastIndexOf("CMD /p undeny *") < s.log.indexOf("CMD /p trust Bot_1") && s.log.indexOf("CMD /p undeny *") > s.log.indexOf("CMD /zurück"), "wieder OK: dreimal entsperren, dann trust", s);
        check(s.dc.stream().filter(l -> l.contains("wieder OK")).count() == 1, "Discord: einmal wieder OK", s);
        s = new Sim(); s.hopper = false; s.lockCommands = "/a;/b;/c;/d;/e;/f;/g;/h;/i;/j"; s.run(150); check(s.tps == 1, "lange Befehlsliste: Weg-Befehl nur einmal", s);
        old = new Sim(); old.hopper = false; old.lockCommands = sperren; old.run(100);
        s = new Sim(); s.time = old.time; s.atPos = false; s.awayUntil = old.awayUntil; s.locked = old.locked; s.unlockCommands = frei; s.resume(); s.run(700);
        check(s.dc.stream().filter(l -> l.contains("wieder OK")).count() == 1, "Discord: wieder OK auch nach Neustart", s);
        check(s.count("CMD /p undeny *") == 3 && !s.locked, "nach Neustart trotzdem entsperren", s);
        s = new Sim(); s.locked = true; s.unlockCommands = frei; while (s.locked && s.time < 1_100_000) s.run(0.05); check(!s.locked, "Entsperren eingereiht", s); s.enabled = false; s.reset();
        check(s.locked && s.count("evtl. noch gesperrt") == 1, "Stop mitten im Entsperren: merken und melden", s);
        s = new Sim(); s.chest = 0; s.run(400); check(s.count("Keine signierten Items") > 3 && s.dc.size() == 1, "Kiste leer: Discord nur einmal", s);
        s = new Sim(); s.again = false; s.run(1500); check(s.dc.size() == 1 && s.dc.get(0).contains("Chunk OK"), "gleich OK: genau eine Discord-Meldung", s);

        s = new Sim(); s.again = false; s.run(3600); check(s.count("Chunk OK") == 1 && s.thrown == 1 && s.chest == 63 && s.inv == 0, "OK: genau ein Item, dann Schluss", s);
        s.rejoined(); s.run(600); check(s.count("Chunk OK") == 2 && s.thrown == 2, "neuer Beitritt: genau ein neuer Test", s);
        s.reset(); s.run(600); check(s.count("Chunk OK") == 3 && s.thrown == 3, "#cb start: genau ein neuer Test", s);
        s = new Sim(); s.again = false; s.hopper = false; s.run(1500); long kaputt = s.count("KAPUTT"); check(kaputt >= 2 && s.thrown == kaputt, "kaputt: Vorgang wiederholt sich", s);
        s.hopper = true; s.lying = 0; s.run(1500); check(s.count("Chunk OK") == 1 && s.thrown == s.count("KAPUTT") + 1, "danach OK: ein Item, dann Schluss", s);
        s = new Sim(); s.run(300); check(s.mostInv == 1 && s.thrown >= 5 && s.chest + s.inv + s.thrown == 64, "nimmt immer nur ein Item", s);
        s = new Sim(); s.chest = 1000; s.run(8 * 3600); check(s.count("KAPUTT") == 0 && s.thrown == s.count("Chunk OK") + (s.state == ChunkBot.State.WAITING || s.state == ChunkBot.State.THROWN ? 1 : 0), "8 Stunden am Stück: jeder Wurf hat ein Urteil", s);
        System.out.println(tests + " Prüfungen OK");
    }
}
