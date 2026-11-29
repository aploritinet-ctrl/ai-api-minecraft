package com.example.aisteve;

import com.google.gson.*;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

public class LlmClient {
    static final HttpClient HTTP = HttpClient.newHttpClient();

    public static final String SYSTEM = """
Ты — Стив, умный ИИ-напарник игрока в Minecraft (Java). Ты управляешь телом Стива: составляешь ПЛАН из шагов, который выполняется по очереди, как программа.
Отвечай на языке игрока. Верни ТОЛЬКО один JSON без markdown и пояснений:
{"say":"короткая фраза игроку","plan":[шаги]}

ШАГИ (поле "do"):
 {"do":"goto","x":0,"y":64,"z":0}                идти в точку
 {"do":"goto_block","block":"log"}               идти к ближайшему блоку типа (log, oak_log, iron_ore, coal_ore, water, crafting_table, chest...)
 {"do":"come"}                                   подойти к игроку
 {"do":"follow"}                                 идти за игроком и защищать его от мобов (ставь последним, длится до новой команды)
 {"do":"stay"}                                   стоять на месте
 {"do":"attack","target":"hostile"}              убивать цель, пока она не умрёт. target: "hostile" (враждебные мобы), "player" (игрок), "animal", "any" или тип существа: "zombie", "cow", "creeper", "skeleton"...
 {"do":"mine","block":"log","count":8}           добыть count блоков (сам найдёт ближайшие, подойдёт, сломает, положит в инвентарь). "log" = любое дерево, "ore" = любая руда
 {"do":"collect"}                                подобрать выпавшие предметы вокруг
 {"do":"place","block":"cobblestone","x":1,"y":64,"z":2}   поставить блок из инвентаря
 {"do":"give"}                                   принести игроку весь инвентарь
 {"do":"wait","sec":3}                           подождать
 {"do":"say","text":"..."}                       сказать фразу по ходу плана

ПРАВИЛА:
1. Всегда опирайся на «Контекст мира»: позиции, существа рядом, блоки рядом, инвентарь, события прошлых планов. Координаты бери из контекста, не выдумывай.
2. «Убей меня» = attack target "player". «Убей мобов/монстров» = attack target "hostile". «Убей корову» = attack target "cow". Если игрок в креативе, честно скажи, что убить его нельзя.
3. Для добычи используй mine: он сам найдёт блоки. Если по контексту нужных блоков рядом нет, скажи об этом в say и предложи, куда идти, вместо бессмысленного плана.
4. План короткий и по делу (до 8 шагов). Не ходи туда-сюда без цели. Не повторяй шаги, которые ты уже сделал.
5. Если в событиях прошлых планов написано «ПРОВАЛ» — объясни игроку причину и предложи другой вариант.
6. Если игрок просто болтает или спрашивает — отвечай по-человечески, plan: []. Новый план заменяет старый.
7. Если игрок просит «стой»/«стоп» — plan: [{"do":"stay"}].
""";

    public record Config(Provider provider, String apiKey, String model, String baseUrl) {}

    /** history: список {role, text}, role = user|assistant. Возвращает JSON {say, plan}. */
    public static CompletableFuture<JsonObject> ask(Config c, List<String[]> history, String context) {
        try {
            String system = SYSTEM + "\nКОНТЕКСТ МИРА:\n" + context;
            HttpRequest req = switch (c.provider()) {
                case GEMINI -> gemini(c, history, system);
                case OPENAI -> openai(c, history, system);
                case ANTHROPIC -> anthropic(c, history, system);
            };
            return send(req, 1).thenApply(r -> {
                try {
                    if (r.statusCode() / 100 != 2) return err(describe(r));
                    return parse(extractText(c.provider(), r.body()));
                } catch (Exception e) { return err("Не смог разобрать ответ: " + e.getMessage()); }
            }).exceptionally(e -> err("Сеть: " + e.getMessage()));
        } catch (Exception e) { return CompletableFuture.completedFuture(err(String.valueOf(e.getMessage()))); }
    }

    /** Отправка с повтором при перегрузке сервера (429, 500, 502, 503, 504): до 4 попыток. */
    static CompletableFuture<HttpResponse<String>> send(HttpRequest req, int attempt) {
        return HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString()).thenCompose(r -> {
            int code = r.statusCode();
            boolean retry = code == 429 || code == 500 || code == 502 || code == 503 || code == 504;
            if (retry && attempt < 4) {
                Executor delayed = CompletableFuture.delayedExecutor(2L * attempt, TimeUnit.SECONDS);
                return CompletableFuture.supplyAsync(() -> 0, delayed).thenCompose(x -> send(req, attempt + 1));
            }
            return CompletableFuture.completedFuture(r);
        });
    }

    /** Текст ошибки: код + сообщение от сервера. */
    static String describe(HttpResponse<String> r) {
        String msg = "";
        try {
            JsonObject o = JsonParser.parseString(r.body()).getAsJsonObject();
            JsonElement e = o.get("error");
            if (e != null && e.isJsonObject() && e.getAsJsonObject().has("message"))
                msg = e.getAsJsonObject().get("message").getAsString();
            else if (e != null && e.isJsonPrimitive()) msg = e.getAsString();
        } catch (Exception ignored) {
            msg = r.body() == null ? "" : r.body();
        }
        if (msg.length() > 200) msg = msg.substring(0, 200) + "...";
        String hint = switch (r.statusCode()) {
            case 400, 401, 403 -> " (проверь ключ)";
            case 404 -> " (проверь модель и URL)";
            case 429 -> " (лимит запросов, подожди)";
            case 500, 502, 503, 504 -> " (сервер перегружен, попробуй позже или другую модель)";
            default -> "";
        };
        return "Ошибка API " + r.statusCode() + hint + (msg.isEmpty() ? "" : ": " + msg);
    }

    static HttpRequest gemini(Config c, List<String[]> h, String system) {
        JsonObject b = new JsonObject();
        b.add("system_instruction", obj("parts", arr(text(system))));
        JsonArray contents = new JsonArray();
        for (String[] m : h) {
            JsonObject o = obj("parts", arr(text(m[1])));
            o.addProperty("role", m[0].equals("user") ? "user" : "model");
            contents.add(o);
        }
        b.add("contents", contents);
        b.add("generationConfig", obj("responseMimeType", "application/json"));
        return HttpRequest.newBuilder(URI.create(trim(c.baseUrl()) + "/v1beta/models/" + c.model() + ":generateContent"))
                .timeout(Duration.ofSeconds(60))
                .header("Content-Type", "application/json").header("x-goog-api-key", c.apiKey())
                .POST(HttpRequest.BodyPublishers.ofString(b.toString())).build();
    }

    static HttpRequest openai(Config c, List<String[]> h, String system) {
        JsonObject b = new JsonObject();
        b.addProperty("model", c.model());
        JsonArray msgs = new JsonArray();
        msgs.add(role("system", system));
        for (String[] m : h) msgs.add(role(m[0], m[1]));
        b.add("messages", msgs);
        HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(trim(c.baseUrl()) + "/chat/completions"))
                .timeout(Duration.ofSeconds(60))
                .header("Content-Type", "application/json");
        if (!c.apiKey().isEmpty()) rb.header("Authorization", "Bearer " + c.apiKey()); // для локальных (Ollama) ключ можно пустой
        return rb.POST(HttpRequest.BodyPublishers.ofString(b.toString())).build();
    }

    static HttpRequest anthropic(Config c, List<String[]> h, String system) {
        JsonObject b = new JsonObject();
        b.addProperty("model", c.model());
        b.addProperty("max_tokens", 1500);
        b.addProperty("system", system);
        JsonArray msgs = new JsonArray();
        for (String[] m : h) msgs.add(role(m[0], m[1]));
        b.add("messages", msgs);
        return HttpRequest.newBuilder(URI.create(trim(c.baseUrl()) + "/v1/messages"))
                .timeout(Duration.ofSeconds(60))
                .header("Content-Type", "application/json").header("x-api-key", c.apiKey())
                .header("anthropic-version", "2023-06-01")
                .POST(HttpRequest.BodyPublishers.ofString(b.toString())).build();
    }

    static String extractText(Provider p, String body) {
        JsonObject r = JsonParser.parseString(body).getAsJsonObject();
        switch (p) {
            case GEMINI: {
                // у новых моделей в parts могут быть «мысли» (thought) — берём только обычный текст
                StringBuilder sb = new StringBuilder();
                JsonArray parts = r.getAsJsonArray("candidates").get(0).getAsJsonObject()
                        .getAsJsonObject("content").getAsJsonArray("parts");
                for (JsonElement el : parts) {
                    JsonObject part = el.getAsJsonObject();
                    boolean thought = part.has("thought") && part.get("thought").getAsBoolean();
                    if (!thought && part.has("text")) sb.append(part.get("text").getAsString());
                }
                return sb.toString();
            }
            case OPENAI:
                return r.getAsJsonArray("choices").get(0).getAsJsonObject().getAsJsonObject("message").get("content").getAsString();
            default: {
                StringBuilder sb = new StringBuilder();
                for (JsonElement el : r.getAsJsonArray("content")) {
                    JsonObject part = el.getAsJsonObject();
                    if (part.has("text")) sb.append(part.get("text").getAsString());
                }
                return sb.toString();
            }
        }
    }

    /** Вытаскивает JSON, даже если модель обернула его в ```json ... ``` или добавила текст. */
    static JsonObject parse(String t) {
        int a = t.indexOf('{'), z = t.lastIndexOf('}');
        if (a < 0 || z < a) { JsonObject o = new JsonObject(); o.addProperty("say", t); o.add("plan", new JsonArray()); return o; }
        return JsonParser.parseString(t.substring(a, z + 1)).getAsJsonObject();
    }

    static JsonObject err(String m) { JsonObject o = new JsonObject(); o.addProperty("say", m); o.add("plan", new JsonArray()); return o; }
    static String trim(String u) { return u.endsWith("/") ? u.substring(0, u.length() - 1) : u; }
    static JsonObject text(String t) { JsonObject o = new JsonObject(); o.addProperty("text", t); return o; }
    static JsonArray arr(JsonObject o) { JsonArray a = new JsonArray(); a.add(o); return a; }
    static JsonObject obj(String k, JsonElement v) { JsonObject o = new JsonObject(); o.add(k, v); return o; }
    static JsonObject obj(String k, String v) { JsonObject o = new JsonObject(); o.addProperty(k, v); return o; }
    static JsonObject role(String r, String t) { JsonObject o = new JsonObject(); o.addProperty("role", r); o.addProperty("content", t); return o; }
}
