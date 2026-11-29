package com.example.aisteve;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.List;

public class ApiKeyScreen extends Screen {
    private EditBox key, model, url, skinBox;
    private String skinText = ClientHandler.skinPath;
    private String status = "";
    private int statusColor = 0xFFFFFF55;
    private int top;

    public ApiKeyScreen() { super(Component.literal("AI Steve")); }

    @Override protected void init() {
        int cx = width / 2, x = cx - 150, w = 300;
        top = Math.max(4, (height - 216) / 2);

        addRenderableWidget(Button.builder(Component.literal(ClientHandler.provider.label), b -> {
            ClientHandler.apiKey = key.getValue().trim();
            skinText = skinBox.getValue();
            ClientHandler.provider = ClientHandler.provider.next();
            ClientHandler.model = ClientHandler.provider.defaultModel;
            ClientHandler.baseUrl = ClientHandler.provider.defaultUrl;
            rebuildWidgets();
        }).bounds(x, top + 24, w, 18).build());

        key = new EditBox(font, x, top + 56, w, 18, Component.literal("API key"));
        key.setMaxLength(512);
        key.setValue(ClientHandler.apiKey);
        addRenderableWidget(key);

        model = new EditBox(font, x, top + 88, w, 18, Component.literal("model"));
        model.setMaxLength(128);
        model.setValue(ClientHandler.model);
        addRenderableWidget(model);

        url = new EditBox(font, x, top + 120, w, 18, Component.literal("url"));
        url.setMaxLength(256);
        url.setValue(ClientHandler.baseUrl);
        addRenderableWidget(url);

        skinBox = new EditBox(font, x, top + 152, w, 18, Component.literal("skin"));
        skinBox.setMaxLength(512);
        skinBox.setValue(skinText);
        addRenderableWidget(skinBox);

        addRenderableWidget(Button.builder(Component.literal("Подтвердить и заспавнить"), b -> confirm())
                .bounds(x, top + 178, 190, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Убрать Стива"), b -> {
            ClientHandler.removeSteve();
            onClose();
        }).bounds(x + 196, top + 178, 104, 18).build());
    }

    private void confirm() {
        ClientHandler.apiKey = key.getValue().trim();
        ClientHandler.model = model.getValue().trim();
        ClientHandler.baseUrl = url.getValue().trim();
        String sk = skinBox.getValue().trim();
        String err = null;
        if (sk.isEmpty()) {
            ClientHandler.skin = null;
            ClientHandler.skinPath = "";
        } else if (!sk.equals(ClientHandler.skinPath)) {
            err = ClientHandler.loadSkin(sk);
        }
        ClientHandler.saveConfig();
        ClientHandler.spawn();
        if (err != null) {
            status = err;
            statusColor = 0xFFFF5555;
        } else {
            onClose();
        }
    }

    @Override public void onFilesDrop(List<Path> paths) {
        for (Path p : paths) {
            if (p.toString().toLowerCase().endsWith(".png")) {
                skinBox.setValue(p.toString());
                status = "Скин выбран, нажми «Подтвердить и заспавнить»";
                statusColor = 0xFF55FF55;
                return;
            }
        }
        status = "Нужен файл .png";
        statusColor = 0xFFFF5555;
    }

    private void label(GuiGraphics g, String s, int x, int y) {
        g.drawString(font, s, x, y, 0xFFFFFFFF);
    }

    @Override public void render(GuiGraphics g, int mx, int my, float pt) {
        super.render(g, mx, my, pt);
        int cx = width / 2, x = cx - 150;
        String title = "AI Steve — настройки";
        g.drawString(font, title, cx - font.width(title) / 2, top + 4, 0xFFFFFF55);
        label(g, "ИИ-провайдер (нажми на кнопку, чтобы сменить):", x, top + 14);
        label(g, "API-ключ (вставь через Ctrl+V):", x, top + 46);
        label(g, "Модель ИИ:", x, top + 78);
        label(g, "Адрес API (Base URL):", x, top + 110);
        label(g, "Скин: путь к PNG 64x64 или перетащи файл в окно:", x, top + 142);
        if (!status.isEmpty()) g.drawString(font, status, x, top + 202, statusColor);
    }
}
