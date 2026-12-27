package com.nvidia.forge;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.io.FileOutputStream;

/**
 * Ajustes do usuario. Ficam em SharedPreferences e os que o runtime nativo usa
 * (limite de quadros) sao gravados tambem em
 * files/mgs3_ajustes.txt da pasta externa (runtime/ajustes.c le no arranque).
 */
public final class AjustesMGS3 {
    public static final String CONTROLES_AUTO = "auto", CONTROLES_SEMPRE = "sempre", CONTROLES_NUNCA = "nunca";
    public static final String HUD_STATIC = "static", HUD_DYNAMIC = "dynamic";
    public static final String HUD_DYNAMIC_2 = "dynamic2";

    private AjustesMGS3() { }

    public static SharedPreferences de(Context c) {
        return c.getSharedPreferences("mgs3_ajustes", Context.MODE_PRIVATE);
    }

    /** limite de quadros: 30, 60 ou 0 (sem limite). O jogo foi feito para 60. */
    public static int fps(Context c) { return de(c).getInt("fps", 60); }
    /** logic steps per second. 20, 40 and 120 are always true (the game logic runs at that rate);
     *  30 is true only with constant speed off; everything else runs at 60. */
    public static int passos(Context c) {
        int f = fps(c);
        return f == 20 || f == 40 || f == 120 || (f == 30 && !pulo(c)) ? f : 60;
    }
    public static String controles(Context c) { return de(c).getString("controles", CONTROLES_AUTO); }
    public static boolean vibrar(Context c) { return de(c).getBoolean("vibrar", true); }
    /** velocidade constante: a logica anda a 60 e quadros deixam de ser desenhados quando
     *  o aparelho nao acompanha ou o limite pede (runtime/pulo.c) */
    public static boolean pulo(Context c) { return de(c).getBoolean("pulo", true); }
    /** imagem esticada para a tela inteira (padrao: 16:9 original com faixas pretas) */
    public static boolean esticar(Context c) { return de(c).getBoolean("esticar", false); }
    public static boolean ultrawide(Context c) { return de(c).getBoolean("ultrawide", false); }
    /** 4:3 classico: faixas pretas nos lados */
    public static boolean tela43(Context c) { return de(c).getBoolean("tela43", false); }
    public static String resolucao(Context c) { return de(c).getString("resolucao", "1280x720"); }
    public static boolean vertical(Context c) { return false; }
    /** visual do menu do launcher: 0 = classico (menu do jogo), 1 = Xbox 360 */
    public static final int ESTILO_CLASSICO = 0, ESTILO_X360 = 1;
    public static int estiloLauncher(Context c) { return de(c).getInt("estilo_launcher", ESTILO_CLASSICO); }
    public static void setEstiloLauncher(Context c, int v) { de(c).edit().putInt("estilo_launcher", v).apply(); }
    public static String hudModo(Context c) { return de(c).getString("hud_modo", HUD_DYNAMIC); }
    public static void setHudModo(Context c, String m) { de(c).edit().putString("hud_modo", m).apply(); }
    public static boolean hudDynamic(Context c) { return HUD_DYNAMIC.equals(hudModo(c)); }
    public static boolean hudDynamic2(Context c) { return HUD_DYNAMIC_2.equals(hudModo(c)); }
    public static final String[] SKIN2_IDS = { "tigerstripe", "leaf", "chocolatechip", "splitter", "sneaking" };
    public static final String[] SKIN2_NOMES = { "Tiger Stripe", "Leaf", "Chocolate Chip", "Splitter", "Sneaking Suit" };
    public static String skin2(Context c) {
        String s = de(c).getString("hud_skin2", "tigerstripe");
        for (String id : SKIN2_IDS) if (id.equals(s)) return s;
        return "tigerstripe";
    }
    public static void setSkin2(Context c, String s) { de(c).edit().putString("hud_skin2", s).apply(); }
    public static final String[] SKIN_IDS = { "default", "tigerstripe", "leaf", "chocolatechip", "splitter", "sneaking" };
    public static final String[] SKIN_NOMES = { "Default", "Tiger Stripe", "Leaf", "Chocolate Chip", "Splitter", "Sneaking Suit" };
    public static String skin(Context c) {
        String s = de(c).getString("hud_skin", "default");
        for (String id : SKIN_IDS) if (id.equals(s)) return s;
        return "default";
    }
    public static void setSkin(Context c, String s) { de(c).edit().putString("hud_skin", s).apply(); }
    /** camera swipe speed (right stick). Default 14x; installs from before the faster camera get a one-time bump to it. */
    public static float hudSens(Context c) {
        SharedPreferences sp = de(c);
        if (!sp.getBoolean("cam_feel_v2", false)) sp.edit().putFloat("hud_sens", 14.0f).putBoolean("cam_feel_v2", true).apply();
        return sp.getFloat("hud_sens", 14.0f);
    }
    public static void setHudSens(Context c, float s) { de(c).edit().putFloat("hud_sens", Math.max(0.5f, Math.min(20.0f, s))).apply(); }
    public static float hudSensAim(Context c) { return de(c).getFloat("hud_sens_aim", 8.0f); }
    public static void setHudSensAim(Context c, float s) { de(c).edit().putFloat("hud_sens_aim", Math.max(0.5f, Math.min(20.0f, s))).apply(); }
    /** geracao de quadros LSFG: 0 desligada, 1 = 2x (um quadro gerado por quadro do jogo) */
    public static int lsfg(Context c) { return de(c).getInt("lsfg", 0); }
    /** medidor de FPS (jogo / tela) no canto da tela durante o jogo */
    public static boolean medidorFps(Context c) { return de(c).getBoolean("medidor_fps", true); }
    /** escala do fluxo optico em %: menor = mais leve para a GPU, menos preciso */
    public static int lsfgFluxo(Context c) { return de(c).getInt("lsfg_fluxo", 100); }

    /** onde o runtime le os shaders do Lossless Scaling (o Lossless.dll do usuario) */
    public static File arquivoDll(Context c) {
        File d = c.getExternalFilesDir(null);
        return d == null ? null : new File(d, "Lossless.dll");
    }
    public static boolean temDll(Context c) {
        File f = arquivoDll(c);
        return f != null && f.isFile() && f.length() > 1024 * 1024;
    }

    /** taxa que a tela deve usar: com a geracao, o limite do jogo vezes (geracoes + 1) */
    public static int taxaTela(Context c) {
        int f = fps(c);
        if (f > 0 && lsfg(c) > 0 && temDll(c)) return f * (lsfg(c) + 1);
        return f;
    }


    public static boolean modsEnabled(Context c) { return de(c).getBoolean("mods_enabled", true); }
    public static void setModsEnabled(Context c, boolean v) { de(c).edit().putBoolean("mods_enabled", v).apply(); gravaNativo(c); }
    public static boolean crouchWalk(Context c) { return de(c).getBoolean("crouch_walk", false); }
    public static void setCrouchWalk(Context c, boolean v) { de(c).edit().putBoolean("crouch_walk", v).apply(); gravaNativo(c); }


    /** campo de visao em %: 100 = original (70..150). Sem escolha salva, adota o do arquivo. */
    public static int fov(Context c) {
        SharedPreferences sp = de(c);
        int v = 100;
        if (sp.contains("fov")) v = sp.getInt("fov", 100);
        else {
            File d = c.getExternalFilesDir(null);
            if (d != null) v = inteiroDoArquivo(new File(d, "mgs3_ajustes.txt"), "fov", 100);
        }
        return Math.max(70, Math.min(150, v));
    }
    public static void setFov(Context c, int v) { de(c).edit().putInt("fov", Math.max(70, Math.min(150, v))).apply(); gravaNativo(c); }

    /** cheats: chave = cheat_health, cheat_stamina, cheat_ammo ou cheat_battery. Sem escolha salva, adota o arquivo. */
    public static boolean cheat(Context c, String chave) {
        SharedPreferences sp = de(c);
        if (sp.contains(chave)) return sp.getBoolean(chave, false);
        File d = c.getExternalFilesDir(null);
        return d != null && inteiroDoArquivo(new File(d, "mgs3_ajustes.txt"), chave, 0) == 1;
    }
    public static void setCheat(Context c, String chave, boolean v) { de(c).edit().putBoolean(chave, v).apply(); gravaNativo(c); }

    public static boolean bilinear(Context c) { return de(c).getBoolean("bilinear", true); }
    /** antisserrilhado multiamostra do jogo (desligar alivia GPUs fracas) */
    public static boolean msaa(Context c) { return de(c).getBoolean("msaa", true); }
    /** valor de msaa a gravar: a escolha feita nos menus; se nunca escolheu, mantem o que ja esta no arquivo (edicao manual); senao 1 */
    private static int msaaParaArquivo(Context c, File arq) {
        if (de(c).contains("msaa")) return msaa(c) ? 1 : 0;
        java.io.BufferedReader r = null;
        try {
            if (arq.exists()) {
                r = new java.io.BufferedReader(new java.io.InputStreamReader(new java.io.FileInputStream(arq), "UTF-8"));
                String l;
                while ((l = r.readLine()) != null) {
                    l = l.trim();
                    if (l.startsWith("msaa=")) return l.substring(5).trim().equals("0") ? 0 : 1;
                }
            }
        } catch (Exception e) {
        } finally {
            try { if (r != null) r.close(); } catch (Exception e) {}
        }
        return 1;
    }
    /** Transcodificacao das texturas DXT/RGTC em GPU sem S3TC: 0 = desligada (RGBA8 na CPU),
     *  1 = ETC2/EAC, 2 = ASTC 4x4 para DXT1 (+ ETC2/EAC para o resto). Grava dxt_etc2 e dxt_astc.
     *  Sem escolha salva, adota o que ja estiver no arquivo (edicao manual). */
    public static int dxtTranscode(Context c) {
        SharedPreferences sp = de(c);
        if (sp.contains("dxt_transcode")) return Math.max(0, Math.min(2, sp.getInt("dxt_transcode", 0)));
        File d = c.getExternalFilesDir(null);
        if (d == null) return 0;
        File arq = new File(d, "mgs3_ajustes.txt");
        if (inteiroDoArquivo(arq, "dxt_astc", 0) != 0) return 2;
        return inteiroDoArquivo(arq, "dxt_etc2", 0) != 0 ? 1 : 0;
    }
    public static void setDxtTranscode(Context c, int modo) { de(c).edit().putInt("dxt_transcode", Math.max(0, Math.min(2, modo))).apply(); gravaNativo(c); }
    private static int inteiroDoArquivo(File arq, String chave, int padrao) {
        java.io.BufferedReader r = null;
        try {
            if (!arq.exists()) return padrao;
            r = new java.io.BufferedReader(new java.io.InputStreamReader(new java.io.FileInputStream(arq), "UTF-8"));
            String l;
            while ((l = r.readLine()) != null) {
                l = l.trim();
                if (l.startsWith(chave + "=")) return Integer.parseInt(l.substring(chave.length() + 1).trim());
            }
        } catch (Exception e) {
        } finally {
            try { if (r != null) r.close(); } catch (Exception e) {}
        }
        return padrao;
    }
    public static void setMsaa(Context c, boolean v) { de(c).edit().putBoolean("msaa", v).apply(); gravaNativo(c); }
    public static boolean aniso(Context c) { return de(c).getBoolean("aniso", true); }
    public static void setAniso(Context c, boolean v) { de(c).edit().putBoolean("aniso", v).apply(); gravaNativo(c); }
    public static void setBilinear(Context c, boolean v) { de(c).edit().putBoolean("bilinear", v).apply(); gravaNativo(c); }
    public static boolean crt(Context c) { return de(c).getBoolean("crt", false); }
    public static void setCrt(Context c, boolean v) { de(c).edit().putBoolean("crt", v).apply(); }

    /** Linhas chave=valor que ja estao no arquivo e que esta tela nao gerencia (mediump,
     *  shader_cache, dxt_cpu...): sao mantidas, senao cada abertura do app as apagaria. */
    private static String chavesExtras(File arq, String novo) {
        StringBuilder extra = new StringBuilder();
        java.io.BufferedReader r = null;
        try {
            if (!arq.exists()) return "";
            java.util.HashSet<String> conhecidas = new java.util.HashSet<String>();
            for (String l : novo.split("\n")) { int i = l.indexOf('='); if (i > 0) conhecidas.add(l.substring(0, i).trim()); }
            r = new java.io.BufferedReader(new java.io.InputStreamReader(new java.io.FileInputStream(arq), "UTF-8"));
            String l;
            while ((l = r.readLine()) != null) {
                int i = l.indexOf('=');
                if (i <= 0) continue;
                String k = l.substring(0, i).trim();
                if (!conhecidas.contains(k) && k.matches("[A-Za-z0-9_]+")) { extra.append(l.trim()).append("\n"); conhecidas.add(k); }
            }
        } catch (Exception e) {
            android.util.Log.w("MGS3-Ajustes", "nao leu chaves extras: " + e);
        } finally {
            try { if (r != null) r.close(); } catch (Exception ignore) { }
        }
        return extra.toString();
    }

    /** Modo em segundo plano: true = Sleep (congela o render), false = Live (segue rodando mudo). */
    public static boolean sleepBg(Context c) { return de(c).getBoolean("sleep_bg", true); }
    public static void setSleepBg(Context c, boolean on) { de(c).edit().putBoolean("sleep_bg", on).apply(); }

    public static void gravaNativo(Context c) {
        try {
            File d = c.getExternalFilesDir(null);
            if (d == null) return;
            android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
            android.view.WindowManager wm = (android.view.WindowManager) c.getSystemService(android.content.Context.WINDOW_SERVICE);
            if (wm != null && wm.getDefaultDisplay() != null) wm.getDefaultDisplay().getRealMetrics(dm);
            else dm = c.getResources().getDisplayMetrics();
            int dw = Math.max(dm.widthPixels, dm.heightPixels), dh = Math.min(dm.widthPixels, dm.heightPixels);
            String txt = "fps=" + fps(c) + "\nesticar=" + (esticar(c) ? 1 : 0)
                    + "\nlsfg=" + lsfg(c) + "\nlsfg_fluxo=" + lsfgFluxo(c) + "\npulo=" + (pulo(c) ? 1 : 0) + "\nresolucao=" + resolucao(c) + "\nultrawide=" + (ultrawide(c) ? 1 : 0) + "\ntela43=" + (tela43(c) ? 1 : 0) + "\ndisplay_w=" + dw + "\ndisplay_h=" + dh + "\n";
            txt += "mods_enabled=" + (modsEnabled(c) ? 1 : 0) + "\ncrouch_walk=" + (crouchWalk(c) ? 1 : 0) + "\n";
            txt += "bilinear=" + (bilinear(c) ? 1 : 0) + "\n";
            txt += "aniso=" + (aniso(c) ? 16 : 1) + "\n";
            txt += "msaa=" + msaaParaArquivo(c, new File(d, "mgs3_ajustes.txt")) + "\n";
            txt += "crt=" + (crt(c) ? 1 : 0) + "\n";
            txt += "fov=" + fov(c) + "\n";
            for (String k : new String[] { "cheat_health", "cheat_stamina", "cheat_ammo", "cheat_battery" })
                txt += k + "=" + (cheat(c, k) ? 1 : 0) + "\n";
            int dxt = dxtTranscode(c);
            txt += "dxt_etc2=" + (dxt >= 1 ? 1 : 0) + "\ndxt_astc=" + (dxt == 2 ? 1 : 0) + "\n";
            txt += chavesExtras(new File(d, "mgs3_ajustes.txt"), txt);
            FileOutputStream o = new FileOutputStream(new File(d, "mgs3_ajustes.txt"));
            o.write(txt.getBytes("UTF-8"));
            o.close();
        } catch (Exception e) {
            android.util.Log.w("MGS3-Ajustes", "nao gravou mgs3_ajustes.txt: " + e);
        }
    }
}
