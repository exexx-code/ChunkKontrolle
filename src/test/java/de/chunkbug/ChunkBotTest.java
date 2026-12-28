package de.chunkbug;

import java.util.ArrayList;
import java.util.List;

/** Spielt den Bot-Ablauf in einer simulierten Welt durch (1 Tick = 50 ms, Server antwortet verzögert). Start: gradle check */
public class ChunkBotTest {

    static class Sim extends ChunkBot {
        long time = 1_000_000;
        boolean atPos = true, hopper = true, lampWired = true, lampExists = true, serverDrops = true, pickup, chestReachable = true, invFull, tpWorks = true;
        boolean open, holding, otherAddonSwitchesSlot;
        int inv, lying, chest = 64, thrown, wrongThrown, lampTicks, tps, clicks;
        long tpAt = -1; boolean tpTo;
        final List<long[]> queue = new ArrayList<>(); // {Zeitpunkt, Aktion}
        final List<String> log = new ArrayList<>();

        Sim() { enabled = checkLamp = true; waitSeconds = 30; awayMinutes = 10; chestDelay = 1000; awayCommand = "weg"; returnCommand = "zurück"; }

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
            else if (action == 3) open = true;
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
        boolean takeFromChest() { if (chest == 0) return false; if (!invFull) { inv += chest; chest = 0; } return true; }
        void closeChest() { open = false; }
        void command(String c) { log.add("CMD " + c); tps++; if (tpWorks) { tpAt = time + 3000; tpTo = c.equals("zurück"); } }
        void msg(String t) { log.add(t); }
        void saveAwayUntil() { }
    }

    static int tests;
    static void check(boolean ok, String name, Sim s) {
        tests++;
        if (!ok) throw new AssertionError(name + "\nZustand " + s.state + ", " + s.log);
    }

    public static void main(String[] args) {
        Sim s = new Sim(); s.run(300);
        check(s.count("Chunk OK") >= 8 && s.count("KAPUTT") == 0 && s.clicks == 1 && s.count("Lampe ging an") >= 8, "Normalbetrieb: Kiste, werfen, OK", s);

        s = new Sim(); s.hopper = false; s.run(60);
        check(s.count("nicht eingesaugt") == 1 && s.count("CMD weg") == 1 && !s.atPos, "Trichter kaputt -> weg", s);
        s.hopper = true; s.lying = 0; s.run(9 * 60); check(!s.atPos, "vor Ablauf der Weg-Zeit nicht zurück", s);
        s.run(150); check(s.atPos && s.count("CMD zurück") == 1 && s.count("Chunk OK") >= 1, "nach 10 Min. zurück und weiter", s);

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
        s = new Sim(); s.lampExists = false; s.run(200); check(s.count("Keine Lampe") == 1 && s.count("Chunk OK") >= 4, "keine Lampe: einmal warnen", s);

        s = new Sim(); s.lying = 5; s.run(120); check(s.count("Chunk OK") >= 2 && s.count("KAPUTT") == 0, "alte Items am Boden stören nicht", s);
        s = new Sim(); s.lying = 5; s.hopper = false; s.run(60); check(s.count("KAPUTT") == 1, "kaputt trotz alter Items erkannt", s);

        s = new Sim(); s.chest = 0; s.run(100); check(s.count("Keine signierten") >= 2 && s.clicks <= 4 && !s.open, "leere Kiste: Pause, Kiste zu", s);
        s.chest = 10; s.run(90); check(s.count("Chunk OK") >= 1, "Kiste nachgefüllt", s);
        s = new Sim(); s.invFull = true; s.run(100); check(s.count("ist es voll") >= 2 && s.clicks <= 4, "volles Inventar: kein Kisten-Spam", s);
        s = new Sim(); s.chestReachable = false; s.run(100); check(s.count("ging nicht auf") >= 2 && s.clicks <= 4, "Kiste zu weit weg", s);
        s = new Sim(); s.inv = 5; s.open = true; s.run(60); check(s.thrown == 0, "offenes Inventar: nichts tun", s);

        s = new Sim(); s.hopper = false; s.tpWorks = false; s.run(300);
        check(s.count("CMD weg") == 3 && s.count("KAPUTT") == 1, "Weg-Befehl höchstens dreimal", s);
        s = new Sim(); s.hopper = false; s.run(60); s.tpWorks = false; s.run(700); long tries = s.count("CMD zurück"); s.tpWorks = true; s.run(90);
        check(tries >= 2 && s.atPos, "Zurück-Befehl wird wiederholt", s);

        Sim old = new Sim(); old.hopper = false; old.run(60);
        s = new Sim(); s.time = old.time; s.atPos = false; s.awayUntil = old.awayUntil; s.resume(); s.run(500);
        check(s.tps == 0, "Neustart während der Weg-Zeit: wartet weiter", s);
        s.run(200); check(s.atPos && s.count("Chunk OK") >= 1, "Neustart während der Weg-Zeit: kommt zurück", s);

        s = new Sim(); s.hopper = false; s.run(60); s.enabled = false; s.reset(); s.run(1000); check(s.tps == 1 && s.awayUntil == 0, "Stop: kein Teleport mehr", s);
        s = new Sim(); s.atPos = false; s.run(1000); check(s.log.isEmpty() && s.clicks == 0, "nicht auf Position: nichts tun", s);

        s = new Sim(); s.chest = 1000; s.run(8 * 3600); check(s.count("KAPUTT") == 0 && s.thrown == s.count("Chunk OK") + (s.state == ChunkBot.State.WAITING || s.state == ChunkBot.State.THROWN ? 1 : 0), "8 Stunden am Stück: jeder Wurf hat ein Urteil", s);
        System.out.println(tests + " Prüfungen OK");
    }
}
