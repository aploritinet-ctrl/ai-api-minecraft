package com.example.aisteve;

import net.fabricmc.api.ClientModInitializer;

public class AiSteveClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ClientHandler.init();
    }
}
