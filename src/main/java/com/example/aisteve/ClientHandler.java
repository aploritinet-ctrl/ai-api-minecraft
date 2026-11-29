package com.example.aisteve;

import com.google.gson.*;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public class ClientHandler {
    public static Provider provider = Provider.GEMINI;
    public static String apiKey = "";   // ключ хранится только в памяти, на диск не пишется
    public static String model = provider.defaultModel;
    public static String baseUrl = provider.defaultUrl;
    public static Identifier skin = null;
    public static String skinPath = "";
    static volatile UUID steveId = null;
    static final List<String[]> history = Collections.synchronizedList(new ArrayList<>());
    static KeyMapping OPEN;
    static int linkTimer = 0;

    public static void init() {
        loadConfig();
        if (!skinPath.isEmpty()) {
            String err = loadSkin(skinPath);
            if (err != null) skinPath = "";
        }
        OPEN = new KeyMapping("key.aisteve.open", InputConstants.KEY_Q, KeyMapping.Category.MISC);
        net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper.registerKeyBinding(OPEN);
        net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry.register(AiSteveMod.AI_STEVE, AiSteveRenderer::new);
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (OPEN.consumeClick())
                if (client.screen == null) client.setScreen(new ApiKeyScreen());
            if (++linkTimer >= 40) { linkTimer = 0; relink(); }
        });
        // Когда Стив есть — сообщение уходит ему (false = не отправлять в обычный чат)
        net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents.ALLOW_CHAT.register(message -> {
            if (steveId == null) return true;
            onChat(message);
            return false;
        });
    }

    // ---------------------------------------------------------------- настройки и скин

    static Path cfg() { return Minecraft.getInstance().gameDirectory.toPath().resolve("config/aisteve.json"); }

    static void loadConfig() {
        try {
            JsonObject o = JsonParser.parseString(Files.readString(cfg())).getAsJsonObject();
            provider = Provider.valueOf(o.get("provider").getAsString());
            model = o.get("model").getAsString();
            baseUrl = o.get("baseUrl").getAsString();
            if (o.has("skin")) skinPath = o.get("skin").getAsString();
        } catch (Exception ignored) {}
    }

    public static void saveConfig() {
        try {
            JsonObject o = new JsonObject();
            o.addProperty("provider", provider.name());
            o.addProperty("model", model);
            o.addProperty("baseUrl", baseUrl);
            o.addProperty("skin", skinPath);
            Files.createDirectories(cfg().getParent());
            Files.writeString(cfg(), o.toString());
        } catch (Exception ignored) {}
    }

    /** Загружает PNG-скин 64x64. Возвращает null при успехе или текст ошибки. */
    public static String loadSkin(String path) {
        try {
            Path pth = Path.of(path.trim().replace("\"", ""));
            if (!Files.exists(pth)) return "Файл не найден: " + pth;
            NativeImage img;
            try (InputStream in = Files.newInputStream(pth)) {
                img = NativeImage.read(in);
            }
            if (img.getWidth() != 64 || img.getHeight() != 64) {
                int w = img.getWidth(), h = img.getHeight();
                img.close();
                return "Скин должен быть 64x64, а у файла " + w + "x" + h;
            }
            Identifier id = Identifier.fromNamespaceAndPath(AiSteveMod.ID, "custom_skin");
            final NativeImage image = img;
            Minecraft mc = Minecraft.getInstance();
            mc.execute(() -> {
                mc.getTextureManager().register(id, new DynamicTexture(() -> "aisteve_skin", image));
                skin = id;
            });
            skinPath = pth.toString();
            return null;
        } catch (Exception e) {
            return "Не удалось загрузить скин: " + e.getMessage();
        }
    }

    // ---------------------------------------------------------------- Стив

    static void chat(String s) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> mc.gui.getChat().addMessage(Component.literal(s)));
    }

    /** Находит уже существующего Стива (например, после перезахода в мир). */
    static void relink() {
        Minecraft mc = Minecraft.getInstance();
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null) { steveId = null; return; }
        if (steveId != null) return;
        server.execute(() -> {
            for (ServerLevel lvl : server.getAllLevels())
                for (Entity e : lvl.getAllEntities())
                    if (e instanceof AiSteveEntity s) { steveId = s.getUUID(); return; }
        });
    }

    static void discardAll(MinecraftServer server) {
        for (ServerLevel lvl : server.getAllLevels()) {
            List<Entity> old = new ArrayList<>();
            for (Entity e : lvl.getAllEntities()) if (e instanceof AiSteveEntity) old.add(e);
            for (Entity e : old) e.discard();
        }
    }

    public static void removeSteve() {
        Minecraft mc = Minecraft.getInstance();
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null) return;
        server.execute(() -> discardAll(server));
        steveId = null;
        chat("Стив убран.");
    }

    public static void spawn() {
        Minecraft mc = Minecraft.getInstance();
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) { chat("AI Steve работает только в одиночной игре."); return; }
        UUID pid = mc.player.getUUID();
        history.clear();
        server.execute(() -> {
            discardAll(server); // старый Стив убирается, чтобы не было двойников
            var p = server.getPlayerList().getPlayer(pid);
            var level = p.level();
            var s = AiSteveMod.AI_STEVE.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            s.setPos(p.getX() + 2, p.getY(), p.getZ());
            level.addFreshEntity(s);
            steveId = s.getUUID();
        });
        chat("Стив заспавнен. Пиши в чат: «набери 10 дерева и принеси», «иди за мной», «убей мобов», «убей меня»...");
    }

    static AiSteveEntity findSteve(MinecraftServer server) {
        UUID id = steveId;
        if (id == null) return null;
        for (ServerLevel lvl : server.getAllLevels()) {
            Entity en = lvl.getEntity(id);
            if (en instanceof AiSteveEntity s && s.isAlive()) return s;
        }
        return null;
    }

    static void onChat(String text) {
        Minecraft mc = Minecraft.getInstance();
        chat("<Ты> " + text);
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null) return;
        if (apiKey.isEmpty() && provider != Provider.OPENAI) { chat("Сначала введи API-ключ (клавиша Q)."); return; }
        UUID pid = mc.player.getUUID();
        server.execute(() -> {
            AiSteveEntity s = findSteve(server);
            if (s == null) { chat("Стива нет. Нажми Q и заспавни его."); steveId = null; return; }
            var pl = server.getPlayerList().getPlayer(pid);
            String ctx = s.describeWorld((ServerLevel) s.level(), pl);
            history.add(new String[]{"user", text});
            while (history.size() > 12) history.remove(0);
            var cfg = new LlmClient.Config(provider, apiKey, model, baseUrl);
            chat("<AI Steve> думаю...");
            LlmClient.ask(cfg, new ArrayList<>(history), ctx).thenAccept(json -> {
                try {
                    String say = (json.has("say") && json.get("say").isJsonPrimitive()) ? json.get("say").getAsString() : "...";
                    history.add(new String[]{"assistant", json.toString()});
                    chat("<AI Steve> " + say);
                    List<Step> plan = new ArrayList<>();
                    if (json.has("plan") && json.get("plan").isJsonArray())
                        for (JsonElement el : json.getAsJsonArray("plan"))
                            if (el.isJsonObject()) plan.add(Step.from(el.getAsJsonObject()));
                    if (plan.isEmpty()) return;
                    server.execute(() -> { AiSteveEntity st = findSteve(server); if (st != null) st.setPlan(plan); });
                } catch (Exception ex) {
                    chat("Ошибка мода: " + ex);
                }
            }).exceptionally(ex -> { chat("Ошибка: " + ex); return null; });
        });
    }
}
