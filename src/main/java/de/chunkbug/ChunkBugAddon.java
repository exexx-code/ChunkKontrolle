package de.chunkbug;

import net.labymod.api.LabyModAddon;
import net.labymod.api.events.MessageReceiveEvent;
import net.labymod.api.events.MessageSendEvent;
import net.minecraft.util.MovingObjectPosition;
import net.labymod.settings.elements.BooleanElement;
import net.labymod.settings.elements.ControlElement;
import net.labymod.settings.elements.HeaderElement;
import net.labymod.settings.elements.NumberElement;
import net.labymod.settings.elements.SettingsElement;
import net.labymod.settings.elements.StringElement;
import net.labymod.utils.Material;
import net.minecraft.block.Block;
import net.minecraft.block.BlockChest;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.inventory.GuiChest;
import net.minecraft.inventory.ContainerChest;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.Vec3;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import com.google.gson.JsonObject;

import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * Chunkbug-Checker:
 * Bot steht auf seiner Position -> wirft ein signiertes Item aus der Hotbar ->
 * liegt es nach X Sekunden noch rum (Trichter hat es nicht eingesaugt) oder ist die Lampe aus,
 * ist der Chunk kaputt -> Bot geht für Y Minuten auf ein anderes GS und kommt zurück.
 */
public class ChunkBugAddon extends LabyModAddon {

    private static final double SEARCH_RADIUS = 8; // Blöcke um die Bot-Position, in denen nach dem geworfenen Item gesucht wird

    private int posX, posY, posZ, lampX, lampY, lampZ, chestX, chestY, chestZ;
    private String signature, webhook = "";
    private net.minecraft.world.World world;
    private float aimYaw, aimPitch; // Wurfrichtung (zum Trichter)
    private boolean hasAim;
    private final ChunkBot bot = new GameBot();

    @Override
    public void onEnable() {
        getApi().registerForgeListener(this);
        getApi().getEventManager().register((MessageSendEvent) this::onChat);
        getApi().getEventManager().register((MessageReceiveEvent) (formatted, plain) -> { bot.onMessage(formatted, plain); return false; });
    }

    /** #cb-Befehle im Chat. true = Nachricht nicht an den Server schicken. */
    private boolean onChat(String message) {
        String lower = message.trim().toLowerCase();
        if (!lower.equals("#cb") && !lower.startsWith("#cb ")) return false;
        Minecraft mc = Minecraft.getMinecraft();
        EntityPlayerSP p = mc.thePlayer;
        if (p == null) return true;
        String cmd = lower.substring(3).trim();
        BlockPos look = mc.objectMouseOver != null && mc.objectMouseOver.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK
                ? mc.objectMouseOver.getBlockPos() : null;

        switch (cmd) {
            case "start":
                setEnabled(true);
                msg(p, "§aBot gestartet." + (atPos(p) ? "" : " §eDu stehst nicht auf der Bot-Position, er legt erst dort los."));
                checkSetup(p);
                break;
            case "discord":
                if (webhook.trim().isEmpty()) msg(p, "§cTrag zuerst im Menü den Discord-Webhook ein.");
                else { bot.discord("✅ Verbindung steht\nTestnachricht vom ChunkBug-Bot."); msg(p, "Testnachricht geschickt, schau in deinen Discord-Kanal."); }
                break;
            case "stop": setEnabled(false); msg(p, "§cBot gestoppt."); break;
            case "pos":
                BlockPos me = new BlockPos(p);
                setNum("posX", posX = me.getX()); setNum("posY", posY = me.getY()); setNum("posZ", posZ = me.getZ());
                rememberAim(p);
                getConfig().addProperty("yaw", aimYaw); getConfig().addProperty("pitch", aimPitch); saveConfig();
                msg(p, "Bot-Position = " + posX + " " + posY + " " + posZ + " + Wurfrichtung gespeichert (dahin, wo du schaust).");
                break;
            case "lampe":
                if (look == null) { msg(p, "§cSchau auf die Lampe."); break; }
                setNum("lampX", lampX = look.getX()); setNum("lampY", lampY = look.getY()); setNum("lampZ", lampZ = look.getZ());
                msg(p, "Lampe = " + lampX + " " + lampY + " " + lampZ);
                break;
            case "kiste":
                if (look == null) { msg(p, "§cSchau auf die Kiste."); break; }
                setNum("chestX", chestX = look.getX()); setNum("chestY", chestY = look.getY()); setNum("chestZ", chestZ = look.getZ());
                msg(p, "Kiste = " + chestX + " " + chestY + " " + chestZ);
                break;
            case "status":
                Block lamp = mc.theWorld.getBlockState(new BlockPos(lampX, lampY, lampZ)).getBlock();
                int slot = signedSlot(p);
                msg(p, "Aktiv: " + (bot.enabled ? "§aja" : "§cnein") + "§f | Zustand: " + (bot.done ? "§aTest bestanden, fertig§f" : bot.state.toString())
                        + " | Auf Position: " + (atPos(p) ? "§aja" : "§cnein"));
                msg(p, "Lampe: " + (lamp == Blocks.lit_redstone_lamp ? "§aAN" : lamp == Blocks.redstone_lamp ? "§cAUS" : "§ekeine Lampe/nicht geladen")
                        + "§f | Signiertes Item: " + (slot < 0 ? "§cnicht im Inventar" : "§aSlot " + (slot + 1)));
                break;
            default:
                msg(p, "#cb start | stop | status | pos (Standpunkt + Wurfrichtung) | lampe / kiste (Block, auf den du schaust) | discord (Testnachricht)");
        }
        // Menü neu füllen, sonst zeigt es die alten Zahlen und überschreibt damit die neuen
        getSubSettings().clear();
        fillSettings(getSubSettings());
        return true;
    }

    /** Beim Start sagen, was noch falsch eingestellt ist, statt später zu scheitern. */
    private void checkSetup(EntityPlayerSP p) {
        if (!atPos(p)) return; // Kiste und Lampe sind nur vor Ort sicher geladen
        if (bot.checkLamp && bot.lamp() == ChunkBot.LAMP_NONE) msg(p, "§cKeine Lampe an den Koordinaten. Schau auf die Lampe am letzten Trichter: #cb lampe");
        BlockPos chest = new BlockPos(chestX, chestY, chestZ);
        if (!(Minecraft.getMinecraft().theWorld.getBlockState(chest).getBlock() instanceof BlockChest)) msg(p, "§cKeine Kiste an den Koordinaten. Schau auf die Kiste: #cb kiste");
        else if (p.getDistanceSq(chestX + 0.5, chestY + 0.5 - p.getEyeHeight(), chestZ + 0.5) > 4.5 * 4.5) msg(p, "§cKiste ist zu weit weg (max. etwa 4 Blöcke).");
        if (bot.awayCommand.trim().isEmpty() || bot.awayCommand.contains("AnderesGS") || bot.returnCommand.trim().isEmpty() || bot.returnCommand.contains("MeinGS"))
            msg(p, "§cTrag im Menü die Befehle für das andere GS und zurück ein.");
        if (!hasAim) msg(p, "§eKeine Wurfrichtung gespeichert. Schau zum Trichter: #cb pos");
    }

    private void setNum(String key, int v) { getConfig().addProperty(key, v); saveConfig(); }

    private void setEnabled(boolean v) {
        bot.enabled = v;
        bot.reset();
        getConfig().addProperty("enabled", v);
        saveConfig();
    }

    @Override
    public void loadConfig() {
        JsonObject c = getConfig();
        bot.enabled = bool(c, "enabled", false);
        bot.checkLamp = bool(c, "checkLamp", true);
        posX = num(c, "posX", 0);
        posY = num(c, "posY", 64);
        posZ = num(c, "posZ", 0);
        lampX = num(c, "lampX", 0);
        lampY = num(c, "lampY", 60);
        lampZ = num(c, "lampZ", 0);
        chestX = num(c, "chestX", 0);
        chestY = num(c, "chestY", 64);
        chestZ = num(c, "chestZ", 0);
        bot.chestOpenDelay = num(c, "chestOpenDelay", 300);
        bot.chestTakeDelay = num(c, "chestTakeDelay", 400);
        bot.chestCloseDelay = num(c, "chestCloseDelay", 400);
        bot.refund = bool(c, "refund", true);
        bot.plotOn = str(c, "plotOn", "/p chat on");
        bot.plotOff = str(c, "plotOff", "/p chat off");
        bot.textBusy = str(c, "textBusy", "Chunk-Kontrolle ist in Arbeit, einen Moment bitte. Bitte gerade nichts bezahlen!");
        bot.textDone = str(c, "textDone", "Chunk-Kontrolle ist fertig, es geht weiter!");
        bot.textRefund = str(c, "textRefund", "Chunk-Kontrolle ist in Arbeit, du bekommst dein Geld zurück. Versuch es bitte gleich nochmal!");
        bot.waitSeconds = num(c, "waitSeconds", 30);
        bot.awayMinutes = num(c, "awayMinutes", 10);
        signature = str(c, "signature", "");
        webhook = str(c, "webhook", "");
        bot.lockCommands = str(c, "lockCommands", "");
        bot.unlockCommands = str(c, "unlockCommands", "");
        bot.locked = bool(c, "locked", false);
        bot.awayCommand = str(c, "awayCommand", "/p h AnderesGS");
        bot.returnCommand = str(c, "returnCommand", "/p h MeinGS");
        hasAim = c.has("yaw");
        if (hasAim) { aimYaw = c.get("yaw").getAsFloat(); aimPitch = c.get("pitch").getAsFloat(); }
        bot.awayUntil = c.has("awayUntil") ? c.get("awayUntil").getAsLong() : 0;
        bot.resume();
    }

    @Override
    protected void fillSettings(List<SettingsElement> s) {
        s.add(new BooleanElement("Bot aktiv", this, icon(Material.LEVER), "enabled", bot.enabled).addCallback(this::setEnabled));

        s.add(new HeaderElement("Bot-Position (wo er wirft)"));
        s.add(coord("Bot X", "posX", posX, v -> posX = v));
        s.add(coord("Bot Y", "posY", posY, v -> posY = v));
        s.add(coord("Bot Z", "posZ", posZ, v -> posZ = v));

        s.add(new HeaderElement("Lampe (AN = Chunk ok, AUS = kaputt)"));
        s.add(new BooleanElement("Lampe prüfen", this, icon(Material.REDSTONE_LAMP_OFF), "checkLamp", bot.checkLamp).addCallback(v -> bot.checkLamp = v));
        s.add(coord("Lampe X", "lampX", lampX, v -> lampX = v));
        s.add(coord("Lampe Y", "lampY", lampY, v -> lampY = v));
        s.add(coord("Lampe Z", "lampZ", lampZ, v -> lampZ = v));

        s.add(new HeaderElement("Kiste mit signierten Items (max. 4 Blöcke vom Bot)"));
        s.add(coord("Kiste X", "chestX", chestX, v -> chestX = v));
        s.add(coord("Kiste Y", "chestY", chestY, v -> chestY = v));
        s.add(coord("Kiste Z", "chestZ", chestZ, v -> chestZ = v));

        s.add(new HeaderElement("Item & Zeiten"));
        s.add(new StringElement("Signatur oder Item-Name (leer = Bot-Name)", this, icon(Material.NAME_TAG), "signature", signature).addCallback(v -> signature = v));
        s.add(number("Wartezeit (Sek.)", Material.WATCH, "waitSeconds", bot.waitSeconds, v -> bot.waitSeconds = v).setRange(5, 600));
        s.add(number("Weg-Zeit (Min.)", Material.WATCH, "awayMinutes", bot.awayMinutes, v -> bot.awayMinutes = v).setRange(1, 120));
        s.add(number("Kiste öffnen nach (ms)", Material.WATCH, "chestOpenDelay", bot.chestOpenDelay, v -> bot.chestOpenDelay = v).setRange(100, 10_000));
        s.add(number("Item nehmen nach (ms)", Material.WATCH, "chestTakeDelay", bot.chestTakeDelay, v -> bot.chestTakeDelay = v).setRange(100, 10_000));
        s.add(number("Kiste schließen nach (ms)", Material.WATCH, "chestCloseDelay", bot.chestCloseDelay, v -> bot.chestCloseDelay = v).setRange(100, 10_000));

        s.add(new HeaderElement("Befehle"));
        s.add(new StringElement("Befehl: anderes GS", this, icon(Material.ENDER_PEARL), "awayCommand", bot.awayCommand).addCallback(v -> bot.awayCommand = v));
        s.add(new StringElement("Befehl: zurück", this, icon(Material.ENDER_PEARL), "returnCommand", bot.returnCommand).addCallback(v -> bot.returnCommand = v));
        s.add(text("Bei kaputt, vor dem Weggehen (mit ; trennen)", "lockCommands", bot.lockCommands, v -> bot.lockCommands = v).maxLength(250));
        s.add(text("Bei wieder OK (mit ; trennen)", "unlockCommands", bot.unlockCommands, v -> bot.unlockCommands = v).maxLength(250));

        s.add(new HeaderElement("Discord (leer = aus, Test: #cb discord)"));
        s.add(text("Webhook-Link (geheim halten!)", "webhook", webhook, v -> webhook = v).maxLength(250));

        s.add(new HeaderElement("Spieler informieren (Text leer = aus)"));
        s.add(text("Plot-Chat an", "plotOn", bot.plotOn, v -> bot.plotOn = v));
        s.add(text("Plot-Chat aus", "plotOff", bot.plotOff, v -> bot.plotOff = v));
        s.add(text("Text: Kontrolle läuft", "textBusy", bot.textBusy, v -> bot.textBusy = v));
        s.add(text("Text: fertig", "textDone", bot.textDone, v -> bot.textDone = v));
        s.add(new BooleanElement("Zahlungen zurückgeben, wenn der Bot weg ist", this, icon(Material.GOLD_INGOT), "refund", bot.refund).addCallback(v -> bot.refund = v));
        s.add(text("Text: Rückzahlung (/msg)", "textRefund", bot.textRefund, v -> bot.textRefund = v));
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.theWorld != world) { world = mc.theWorld; bot.rejoined(); } // neue Welt = Beitritt, Serverwechsel oder Neustart, nicht /p h
        if (mc.thePlayer != null && mc.theWorld != null) bot.tick();
    }

    private boolean atPos(EntityPlayerSP p) { return p.getDistanceSq(posX + 0.5, posY, posZ + 0.5) < 4; } // max. 2 Blöcke daneben

    /** Verbindet den Ablauf in ChunkBot mit dem Spiel. */
    private class GameBot extends ChunkBot {
        private Minecraft mc() { return Minecraft.getMinecraft(); } // erst beim Benutzen holen: Addons laden evtl. vor dem Spiel

        @Override long now() { return System.currentTimeMillis(); }
        @Override boolean atPos() { return ChunkBugAddon.this.atPos(mc().thePlayer); }
        @Override boolean inventoryFree() { return mc().thePlayer.openContainer == mc().thePlayer.inventoryContainer; }

        @Override int signedCount() {
            int n = 0;
            for (ItemStack stack : mc().thePlayer.inventory.mainInventory) if (isSigned(stack, mc().thePlayer)) n += stack.stackSize;
            return n;
        }

        @Override int lyingCount() {
            AxisAlignedBB box = new AxisAlignedBB(posX - SEARCH_RADIUS, posY - SEARCH_RADIUS, posZ - SEARCH_RADIUS,
                    posX + SEARCH_RADIUS, posY + SEARCH_RADIUS, posZ + SEARCH_RADIUS);
            int n = 0;
            for (EntityItem item : mc().theWorld.getEntitiesWithinAABB(EntityItem.class, box))
                if (isSigned(item.getEntityItem(), mc().thePlayer)) n += item.getEntityItem().stackSize; // zählen, weil liegende Items verschmelzen
            return n;
        }

        @Override void selectSigned() {
            int slot = signedSlot(mc().thePlayer);
            if (slot >= 9) { mc().playerController.windowClick(0, slot, 8, 2, mc().thePlayer); slot = 8; } // in Hotbar-Slot 9 tauschen
            if (slot >= 0) mc().thePlayer.inventory.currentItem = slot; // geht im nächsten Tick an den Server
        }

        @Override boolean holdingSigned() { return isSigned(mc().thePlayer.getHeldItem(), mc().thePlayer); }

        @Override void aim() {
            EntityPlayerSP p = mc().thePlayer;
            if (!hasAim) rememberAim(p);
            p.rotationYaw = aimYaw;
            p.rotationPitch = aimPitch;
        }

        @Override void throwOne() { mc().thePlayer.dropOneItem(false); }

        @Override int lamp() {
            Block b = mc().theWorld.getBlockState(new BlockPos(lampX, lampY, lampZ)).getBlock();
            return b == Blocks.lit_redstone_lamp ? LAMP_ON : b == Blocks.redstone_lamp ? LAMP_OFF : LAMP_NONE;
        }

        @Override void lookAtChest() {
            if (!hasAim) rememberAim(mc().thePlayer); // vor dem Drehen zur Kiste merken
            lookAt(mc().thePlayer, chestX + 0.5, chestY + 0.5, chestZ + 0.5);
        }

        @Override void clickChest() {
            mc().playerController.onPlayerRightClick(mc().thePlayer, mc().theWorld, mc().thePlayer.getHeldItem(), new BlockPos(chestX, chestY, chestZ),
                    EnumFacing.UP, new Vec3(chestX + 0.5, chestY + 1, chestZ + 0.5));
        }

        @Override boolean chestOpen() { return mc().currentScreen instanceof GuiChest && mc().thePlayer.openContainer instanceof ContainerChest; }

        @Override boolean takeFromChest() {
            ContainerChest chest = (ContainerChest) mc().thePlayer.openContainer;
            int size = chest.getLowerChestInventory().getSizeInventory();
            for (int i = 0; i < size; i++) {
                if (!isSigned(chest.getSlot(i).getStack(), mc().thePlayer)) continue;
                int free = chest.inventorySlots.size() - 1;
                while (free >= size && chest.getSlot(free).getHasStack()) free--;
                if (free < size) return true; // Inventar voll: nichts anklicken, ChunkBot meldet es
                click(i, 0);    // Stapel auf den Mauszeiger
                click(free, 1); // Rechtsklick: genau ein Item ablegen
                if (mc().thePlayer.inventory.getItemStack() != null) click(i, 0); // Rest zurück, sonst fällt er beim Schließen auf den Boden
                return true;
            }
            return false;
        }

        private void click(int slot, int button) { mc().playerController.windowClick(mc().thePlayer.openContainer.windowId, slot, button, 0, mc().thePlayer); }

        @Override void closeChest() { mc().thePlayer.closeScreen(); }
        @Override void command(String cmd) { if (mc().thePlayer != null && !cmd.trim().isEmpty()) mc().thePlayer.sendChatMessage(cmd.trim()); }
        @Override void msg(String text) { if (mc().thePlayer != null) ChunkBugAddon.msg(mc().thePlayer, text); }
        @Override void saveState() { getConfig().addProperty("awayUntil", awayUntil); getConfig().addProperty("locked", locked); saveConfig(); }
        @Override void discord(String text) {
            String url = webhook.trim();
            if (url.isEmpty()) return;
            if (!url.matches("https://(\\w+\\.)?discord(app)?\\.com/api/webhooks/\\d+/[\\w-]+")) { msg("§cDer Discord-Webhook-Link im Menü stimmt nicht."); return; }
            String footer = "ChunkBug Checker" + (mc().thePlayer == null ? "" : " • " + mc().thePlayer.getName());
            Thread t = new Thread(() -> { // nicht im Spiel-Thread, sonst ruckelt es
                String error = post(url, text, footer);
                if (error != null) mc().addScheduledTask(() -> msg("§cDiscord-Nachricht kam nicht an (" + error + ")."));
            }, "ChunkBug-Discord");
            t.setDaemon(true);
            t.start();
        }
    }

    /** null = angekommen, sonst kurzer Grund. Nie den Link ausgeben: wer ihn hat, kann in den Kanal schreiben. */
    static String post(String url, String text, String footer) {
        try {
            JsonObject none = new JsonObject(), body = new JsonObject(), card = new JsonObject(), foot = new JsonObject();
            com.google.gson.JsonArray cards = new com.google.gson.JsonArray();
            String[] parts = text.split("\n", 2);
            none.add("parse", new com.google.gson.JsonArray()); // niemanden anpingen
            card.addProperty("title", parts[0]);
            card.addProperty("description", parts.length > 1 ? parts[1] : "");
            card.addProperty("color", text.startsWith("✅") ? 0x2ECC71 : text.startsWith("🚨") ? 0xE74C3C : text.startsWith("⚠") ? 0xF1C40F : 0x3498DB);
            card.addProperty("timestamp", java.time.Instant.now().toString());
            foot.addProperty("text", footer);
            card.add("footer", foot);
            cards.add(card);
            body.add("embeds", cards);
            body.add("allowed_mentions", none);
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(10_000);
            c.setReadTimeout(10_000);
            c.setRequestMethod("POST");
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            c.setRequestProperty("User-Agent", "ChunkBugAddon");
            c.setDoOutput(true);
            c.getOutputStream().write(body.toString().getBytes(StandardCharsets.UTF_8));
            int code = c.getResponseCode();
            c.disconnect();
            return code / 100 == 2 ? null : "Code " + code;
        } catch (java.io.IOException e) { return e.getClass().getSimpleName(); }
    }

    private void rememberAim(EntityPlayerSP p) { aimYaw = p.rotationYaw; aimPitch = p.rotationPitch; hasAim = true; }

    /** 0-8 = Hotbar, 9-35 = Inventar (gleich der Slot-Nummer im Spieler-Container). */
    private int signedSlot(EntityPlayerSP p) {
        for (int i = 0; i < 36; i++) if (isSigned(p.inventory.mainInventory[i], p)) return i;
        return -1;
    }

    private static void lookAt(EntityPlayerSP p, double x, double y, double z) {
        double dx = x - p.posX, dy = y - (p.posY + p.getEyeHeight()), dz = z - p.posZ;
        p.rotationYaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90);
        p.rotationPitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
    }

    /** Passt = Name oder Lore enthält den Signatur-Text (leer = Name des Bots), oder er ist der englische Item-Name, egal in welcher Spielsprache. */
    private boolean isSigned(ItemStack stack, EntityPlayerSP p) {
        if (stack == null) return false;
        StringBuilder text = new StringBuilder(stack.getDisplayName());
        if (stack.hasTagCompound()) {
            NBTTagList lore = stack.getTagCompound().getCompoundTag("display").getTagList("Lore", 8);
            for (int i = 0; i < lore.tagCount(); i++) text.append('\n').append(lore.getStringTagAt(i));
        }
        String needle = signature.replaceAll("(?i)[&§][0-9A-FK-OR]", "").trim(); // Farbcodes stehen nicht im sichtbaren Text
        if (needle.isEmpty()) needle = p.getName();
        if (StatCollector.translateToFallback(stack.getUnlocalizedName() + ".name").equalsIgnoreCase(needle)) return true;
        return EnumChatFormatting.getTextWithoutFormattingCodes(text.toString()).toLowerCase().contains(needle.toLowerCase());
    }

    private static void msg(EntityPlayerSP p, String s) { p.addChatMessage(new ChatComponentText("§6[ChunkBug] §f" + s)); }

    // NumberElement hat keinen Auto-Speichern-Konstruktor -> selbst in die Config schreiben
    private NumberElement number(String name, Material m, String key, int value, IntConsumer set) {
        return new NumberElement(name, icon(m), value).addCallback(v -> { set.accept(v); getConfig().addProperty(key, v); saveConfig(); });
    }

    private NumberElement coord(String name, String key, int value, IntConsumer set) {
        return number(name, Material.COMPASS, key, value, set).setRange(-30_000_000, 30_000_000);
    }

    private StringElement text(String name, String key, String value, net.labymod.utils.Consumer<String> set) {
        return new StringElement(name, this, icon(Material.PAPER), key, value).maxLength(100).addCallback(set);
    }

    private static ControlElement.IconData icon(Material m) { return new ControlElement.IconData(m); }

    private static boolean bool(JsonObject c, String k, boolean d) { return c.has(k) ? c.get(k).getAsBoolean() : d; }
    private static int num(JsonObject c, String k, int d) { return c.has(k) ? c.get(k).getAsInt() : d; }
    private static String str(JsonObject c, String k, String d) { return c.has(k) ? c.get(k).getAsString() : d; }
}
