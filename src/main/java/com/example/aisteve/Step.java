package com.example.aisteve;

import com.google.gson.JsonObject;

/** Один шаг плана. */
public class Step {
    public String type;
    public double x, y, z;
    public String block = "";
    public String target = "";
    public int count = 1;
    public int sec = 1;
    public String text = "";
    // служебные поля выполнения
    public int ticks = 0;
    public int done = 0;
    public int stuck = 0;

    public static Step from(JsonObject o) {
        Step s = new Step();
        s.type = str(o, "do", "stay").toLowerCase();
        s.x = num(o, "x"); s.y = num(o, "y"); s.z = num(o, "z");
        s.block = str(o, "block", "");
        s.target = str(o, "target", "");
        s.text = str(o, "text", "");
        s.count = (int) Math.max(1, num(o, "count", 1));
        s.sec = (int) Math.max(0, num(o, "sec", 1));
        return s;
    }

    static String str(JsonObject o, String k, String def) {
        try { return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : def; } catch (Exception e) { return def; }
    }
    static double num(JsonObject o, String k) { return num(o, k, 0); }
    static double num(JsonObject o, String k, double def) {
        try { return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsDouble() : def; } catch (Exception e) { return def; }
    }
}
