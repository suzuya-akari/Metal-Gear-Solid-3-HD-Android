package com.nvidia.forge;
import android.content.Context;
import java.io.*;
import java.util.*;

public final class SaveMissionReader {
    private static final byte[] KEY = "3MetalSolidSnakeEaterGear".getBytes();
    private static final String DEFAULT = "Virtuous Mission\nOperation Snake Eater";
    private static final HashMap<String, String> AREAS = new HashMap<>();
    static {
        AREAS.put("v000", "Dremuchij South"); AREAS.put("v001", "Dremuchij South");
        AREAS.put("v003", "Dremuchij Swampland"); AREAS.put("v004", "Dremuchij North");
        AREAS.put("v005", "Dolinovodno"); AREAS.put("v006", "Rassvet");
        AREAS.put("v007", "Dolinovodno Riverbank");
        AREAS.put("s001", "Dremuchij South"); AREAS.put("s002", "Dremuchij East");
        AREAS.put("s003", "Dremuchij Swampland"); AREAS.put("s004", "Dremuchij North");
        AREAS.put("s005", "Dolinovodno"); AREAS.put("s006", "Rassvet");
        AREAS.put("s012", "Chyornyj Prud");
        AREAS.put("s021", "Bolshaya Past South"); AREAS.put("s022", "Bolshaya Past Base");
        AREAS.put("s023", "Bolshaya Past Crevice");
        AREAS.put("s031", "Chyornaya Peschera Branch"); AREAS.put("s032", "Chyornaya Peschera Cave");
        AREAS.put("s033", "Chyornaya Peschera Entrance");
        AREAS.put("s041", "Ponizovje South"); AREAS.put("s042", "Ponizovje West");
        AREAS.put("s043", "Ponizovje Warehouse Ext."); AREAS.put("s044", "Ponizovje Warehouse");
        AREAS.put("s045", "Svyatogornyj South");
        AREAS.put("s051", "Graniny Gorki South"); AREAS.put("s052", "Graniny Gorki Exterior");
        AREAS.put("s053", "Graniny Gorki Lab 1F/2F"); AREAS.put("s055", "Graniny Gorki Lab B1 East");
        AREAS.put("s056", "Graniny Gorki Lab B1 West");
        AREAS.put("s061", "Svyatogornyj West"); AREAS.put("s062", "Svyatogornyj East");
        AREAS.put("s063", "Sokrovenno South"); AREAS.put("s064", "Sokrovenno West");
        AREAS.put("s065", "Sokrovenno North"); AREAS.put("s066", "Krasnogorje Tunnel");
        AREAS.put("s071", "Krasnogorje Mountain Base"); AREAS.put("s072", "Krasnogorje Mountainside");
        AREAS.put("s073", "Krasnogorje Mountaintop"); AREAS.put("s074", "Krasnogorje Ruins");
        AREAS.put("s075", "Behind Ruins");
        AREAS.put("s081", "Groznyj Grad Tunnel");
        AREAS.put("s091", "Groznyj Grad Southwest"); AREAS.put("s092", "Groznyj Grad Northwest");
        AREAS.put("s093", "Groznyj Grad Northeast"); AREAS.put("s094", "Groznyj Grad Southeast");
        AREAS.put("s101", "Weapons Lab: East Wing"); AREAS.put("s111", "Weapons Lab: West Wing");
        AREAS.put("s112", "Torture Room"); AREAS.put("s113", "Groznyj Grad Sewers");
        AREAS.put("s121", "Weapons Lab: Main Wing"); AREAS.put("s122", "Weapons Lab: Main Wing B1");
        AREAS.put("s141", "The Sorrow's River"); AREAS.put("s151", "Tikhogornyj");
        AREAS.put("s152", "Behind Waterfall"); AREAS.put("s161", "Groznyj Grad");
        AREAS.put("s162", "Runway South"); AREAS.put("s163", "Groznyj Grad Runway");
        AREAS.put("s171", "Rail Bridge"); AREAS.put("s181", "Rail Bridge North");
        AREAS.put("s182", "Lazorevo South"); AREAS.put("s183", "Lazorevo North");
        AREAS.put("s191", "Zaozyorje West"); AREAS.put("s192", "Zaozyorje East");
        AREAS.put("s201", "Rokovoj Bereg"); AREAS.put("s211", "WIG: Interior");
    }

    public static String ler(Context c) {
        try {
            File root = new File(c.getExternalFilesDir(null), "saveData/Documents/mgs3_savedata");
            File[] slots = root.isDirectory() ? root.listFiles() : null;
            if (slots == null) return DEFAULT;
            File newest = null;
            long bestTime = -1;
            for (File s : slots) {
                File[] fs = s.isDirectory() ? s.listFiles() : null;
                if (fs == null) continue;
                for (File f : fs) {
                    if (f.isFile() && f.length() >= 1024 && f.lastModified() > bestTime) {
                        bestTime = f.lastModified();
                        newest = f;
                    }
                }
            }
            if (newest == null) return DEFAULT;
            byte[] b = new byte[64];
            FileInputStream in = new FileInputStream(newest);
            int n = in.read(b); in.close();
            if (n < 0x2c) return DEFAULT;
            for (int i = n - 1; i > 0; i--) b[i] = (byte)((b[i] - KEY[i % KEY.length] - b[i - 1]) & 0xFF);
            b[0] = (byte)((b[0] - KEY[0]) & 0xFF);
            StringBuilder sb = new StringBuilder();
            for (int i = 0x24; i < n && b[i] != 0; i++) {
                char ch = (char)(b[i] & 0xFF);
                if (ch >= 32 && ch <= 126) sb.append(ch);
            }
            String code = sb.toString().toLowerCase();
            if (code.length() < 4) return DEFAULT;
            String k = code.substring(0, 4);
            String mission = k.startsWith("v") ? "Virtuous Mission" : "Operation Snake Eater";
            String area = AREAS.get(k);
            return area != null ? (mission + "\n" + area) : (mission + "\n" + code);
        } catch (Throwable ignored) {
            return DEFAULT;
        }
    }
}
