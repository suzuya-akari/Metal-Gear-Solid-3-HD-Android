package com.nvidia.forge;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

/**
 * Dynamic HUD for MGS3 HD Android:
 * - 5 automatic game-state profiles driven by MedidorFps.estadoJogo()
 * - 2 secondary sub-overlays (Item Sub on LT, Weapon Sub on RT)
 * - Mobile-game swipe look (invisible analog): right-half drag -> Right Stick
 * - In first person (RB) the swipe works from either half
 * - Per-button Add/Remove, Size, Opacity, and Toggle (RB defaults ON)
 */
public class DynamicHudView2 extends View {

    public static final int P_FREE = 0, P_ARMED = 1, P_FPS = 2, P_CODEC = 3, P_CUT = 4, P_SUB_ITEM = 5, P_SUB_WEP = 6;
    public static final int PROFILE_COUNT = 7;
    /** bump when the default layout/art changes, so saved layouts from older builds are reset */
    private static final int LAYOUT_VERSION = 5;
    public static final String[] PROFILE_NAMES = {
            "Free play", "Armed", "First person", "Codec / Menu", "Cutscenes", "Item Sub", "Wep Sub"
    };

    public static final class BtnDef {
        public final String id, label, icon, iconPressed;
        public final int bit;
        public final int special; // 0=bit, 1=LT, 2=RT, 3=LT+RT, 4=STICK_L, 5=DPAD
        public final float defCx, defCy, defSize;
        public final boolean defToggle;
        public final float aspect; // w/h ratio

        BtnDef(String id, String label, String icon, int bit, int special,
               float cx, float cy, float size, boolean toggle, float aspect) {
            this.id = id; this.label = label; this.icon = icon;
            this.iconPressed = icon + "_pressed";
            this.bit = bit; this.special = special;
            this.defCx = cx; this.defCy = cy; this.defSize = size;
            this.defToggle = toggle; this.aspect = aspect;
        }
    }

    // Art: java_tela/arte -> gerar_botoes_mgs3.py -> assets/controles/mgs3_*.png (circles, aspect 1)
    public static final BtnDef[] CATALOG = {
        new BtnDef("STICK_L",    "Left Stick",  "mgs3_stick_range", 0, 4, 0.14f, 0.70f, 0.32f, false, 1f),
        new BtnDef("DPAD",       "D-Pad",       "mgs3_dpad",        0, 5, 0.16f, 0.66f, 0.34f, false, 1f),
        new BtnDef("X_FIRE",     "Fire (X)",    "mgs3_fire",        ControleMGS3.X, 0, 0.905f, 0.74f, 0.21f, false, 1f),
        new BtnDef("B_CQC",      "CQC (B)",     "mgs3_cqc",         ControleMGS3.B, 0, 0.905f, 0.77f, 0.20f, false, 1f),
        new BtnDef("B_GRAB",     "Grab (B)",    "mgs3_cqc",         ControleMGS3.B, 0, 0.905f, 0.77f, 0.20f, false, 1f),
        new BtnDef("B_OK",       "OK (A)",      "mgs3_ok",          ControleMGS3.A, 0, 0.72f, 0.74f, 0.18f, false, 1f),
        new BtnDef("A_BACK",     "Back (B)",    "mgs3_back",        ControleMGS3.B, 0, 0.88f, 0.74f, 0.18f, false, 1f),
        new BtnDef("A_CROUCH",   "Crouch / Prone (A)", "mgs3_stance", ControleMGS3.A, 0, 0.915f, 0.48f, 0.15f, false, 1f),
        new BtnDef("Y_ACTION",   "Action (Y)",  "mgs3_action",      ControleMGS3.Y, 0, 0.765f, 0.83f, 0.15f, false, 1f),
        new BtnDef("Y_CLIMB",    "Climb (Y)",   "mgs3_action",      ControleMGS3.Y, 0, 0.765f, 0.83f, 0.15f, false, 1f),
        new BtnDef("L3_LOWER",   "Lower (L3)",  "mgs3_lower",       ControleMGS3.ANALOG_E, 0, 0.74f, 0.84f, 0.13f, false, 1f),
        new BtnDef("RB_FPS",     "First person (RB)", "mgs3_camera", ControleMGS3.RB, 0, 0.775f, 0.58f, 0.14f, true, 1f),
        new BtnDef("RB_EXIT",    "Exit first person (RB)", "mgs3_fps_plate", ControleMGS3.RB, 0, 0.745f, 0.60f, 0.17f, true, 1f),
        new BtnDef("LB_STALK",   "Stalk (LB)",  "mgs3_stalk",       ControleMGS3.LB, 0, 0.075f, 0.38f, 0.14f, true, 1f),
        new BtnDef("LT_ITEM",    "Item (LT)",   "mgs3_item",        0, 1, 0.075f, 0.17f, 0.14f, false, 1f),
        new BtnDef("RT_WEP",     "Weapon (RT)", "mgs3_weapon",      0, 2, 0.925f, 0.17f, 0.14f, false, 1f),
        new BtnDef("LT_PEEK",    "Peek L (LT)", "mgs3_peek_l",      0, 1, 0.075f, 0.20f, 0.14f, false, 1f),
        new BtnDef("RT_PEEK",    "Peek R (RT)", "mgs3_peek_r",      0, 2, 0.925f, 0.20f, 0.14f, false, 1f),
        new BtnDef("LTRT_UP",    "Peek Up (LT+RT)", "mgs3_peek_up", 0, 3, 0.50f, 0.13f, 0.14f, false, 1f),
        new BtnDef("R3_ZOOM",    "Zoom (R3)",   "mgs3_zoom",        ControleMGS3.ANALOG_D, 0, 0.925f, 0.42f, 0.12f, false, 1f),
        new BtnDef("BACK_CODEC", "Codec (BACK)","mgs3_codec",       ControleMGS3.BACK, 0, 0.445f, 0.10f, 0.12f, false, 1f),
        new BtnDef("START_PAUSE","Survival Editor (START)", "mgs3_survival", ControleMGS3.START, 0, 0.555f, 0.10f, 0.12f, false, 1f),
        new BtnDef("Y_CODEC_FF", "Fast forward codec (Y)", "mgs3_codec_ff", ControleMGS3.Y, 0, 0.80f, 0.50f, 0.16f, false, 1f),
        new BtnDef("SKIP_CUT",   "Skip (START)","mgs3_skip",        ControleMGS3.START, 0, 0.915f, 0.84f, 0.15f, false, 1f),
        new BtnDef("ITEM_UP",    "Item Up",     "mgs3_item_up",     ControleMGS3.CIMA, 0, 0.24f, 0.15f, 0.13f, false, 1f),
        new BtnDef("ITEM_DOWN",  "Item Down",   "mgs3_item_down",   ControleMGS3.BAIXO, 0, 0.24f, 0.33f, 0.13f, false, 1f),
        new BtnDef("WEP_UP",     "Wep Up",      "mgs3_wep_up",      ControleMGS3.CIMA, 0, 0.76f, 0.15f, 0.13f, false, 1f),
        new BtnDef("WEP_DOWN",   "Wep Down",    "mgs3_wep_down",    ControleMGS3.BAIXO, 0, 0.76f, 0.33f, 0.13f, false, 1f),
    };

    private static final HashMap<String, BtnDef> DEF_MAP = new HashMap<>();
    static { for (BtnDef d : CATALOG) DEF_MAP.put(d.id, d); }

    public static final class Placement {
        public final String id;
        public float cx, cy, size;
        public int alpha; // 15..100
        public boolean toggle;
        public final RectF rect = new RectF();
        int pointer = -1; // -1 free, -2 latched toggle
        Placement(String id, float cx, float cy, float size, int alpha, boolean toggle) {
            this.id = id; this.cx = cx; this.cy = cy; this.size = size; this.alpha = alpha; this.toggle = toggle;
        }
        Placement copy() { return new Placement(id, cx, cy, size, alpha, toggle); }
    }

    public interface OnSelect { void onSelect(Placement p); }
    public OnSelect onSelect;

    public final boolean editando;
    private int profile = P_FREE;
    private final List<List<Placement>> profiles = new ArrayList<>();
    private final HashMap<String, Bitmap> bmCache = new HashMap<>();
    private Bitmap stickThumb, stickThumbP, dpadUp, dpadDown, dpadLeft, dpadRight;
    private final HashSet<String> activeToggles = new HashSet<>();

    private float W, H, dens;
    private float sens, sensAim;
    private boolean vibrar;
    private volatile String skin = "default";
    private boolean subItemOpen, subWepOpen;
    private int dpadFace = 0;

    // Touch state
    private int stickPtr = -1;
    private float stickOriginX, stickOriginY, stickDx, stickDy;
    private int camPtr = -1;
    private float camLastX, camLastY;
    private float camPendX, camPendY; // finger travel (dp) not yet turned into camera motion
    private static final float CAM_DEAD = 0.24f;  // smallest output, to get past the game's dead zone
    private static final float CAM_FULL = 1.2f;   // dp/ms for full tilt at sensitivity 1.0
    private static final long CAM_TICK_MS = 16;   // one output step per frame at 60 fps
    private static final int CAM_CARRY = 6;       // a flick carries over at most this many frames, then the camera stops
    private static final float CAM_CURVE = 0.8f;  // <1 = small swipes turn the camera more (direct, mobile-game feel)
    private int dpadPtr = -1;

    // Editor state
    private String selectedId;
    private int dragPtr = -1;
    private float dragOx, dragOy;
    private boolean pinching;
    private float pinchD0 = 1f, pinchS0 = 0.1f;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pm = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean polling;

    // raw game flags -> stable layout (see HudEstado: slow to leave gameplay, quick to return)
    private final HudEstado estado = new HudEstado();
    // reused every frame instead of allocating (keeps the GC quiet during play)
    private final RectF tmp = new RectF();
    private final ArrayList<Placement> activeBuf = new ArrayList<>();
    private volatile boolean destroyed;

    private final Runnable pollTask = new Runnable() {
        @Override public void run() {
            if (!polling || editando) return;
            try {
                // the game's own first-person and armed flags are not used: only the player's RB opens
                // that layout. The filter ignores short blips of the codec/menu flag (see HudEstado).
                int st = estado.update(MedidorFps.estadoJogo(), SystemClock.uptimeMillis(), fingersBusy());
                if ((st == P_CUT || st == P_CODEC) && activeToggles.remove("RB_FPS")) {
                    ControleMGS3.botao(ControleMGS3.RB, false); // do not come back stuck in first person
                }
                if ((st == P_FREE || st == P_ARMED) && rbDown()) st = P_FPS;

                if (st != profile) {
                    profile = st;
                    // Clear non-persistent pointer holds when switching state
                    if (st == P_CUT || st == P_CODEC) {
                        subItemOpen = false;
                        subWepOpen = false;
                    }
                    invalidate();
                }
            } catch (Throwable ignored) { }
            handler.postDelayed(this, 120);
        }
    };

    /** A finger is driving gameplay right now: stick, camera swipe or a gameplay button. */
    private boolean fingersBusy() {
        if (stickPtr >= 0 || camPtr >= 0) return true;
        for (List<Placement> list : profiles) {
            for (int i = 0; i < list.size(); i++) {
                Placement pl = list.get(i);
                if (pl.pointer >= 0 && !pl.id.equals("BACK_CODEC") && !pl.id.equals("START_PAUSE")
                        && !pl.id.equals("SKIP_CUT")) return true;
            }
        }
        return false;
    }

    /** RB latched by its toggle, or held by a finger. */
    private boolean rbDown() {
        if (activeToggles.contains("RB_FPS")) return true;
        for (List<Placement> list : profiles) {
            for (Placement pl : list) {
                if (pl.id.startsWith("RB_") && pl.pointer >= 0) return true;
            }
        }
        return false;
    }

    public DynamicHudView2(Context ctx, boolean editando) {
        super(ctx);
        this.editando = editando;
        dens = getResources().getDisplayMetrics().density;
        p.setFilterBitmap(true);
        vibrar = AjustesMGS3.vibrar(ctx);
        skin = AjustesMGS3.skin2(ctx);
        sens = AjustesMGS3.hudSens(ctx);
        sensAim = AjustesMGS3.hudSensAim(ctx);
        stickThumb = loadBm("mgs3_stick_thumb");
        stickThumbP = loadBm("mgs3_stick_thumb_pressed");
        dpadUp = loadBm("mgs3_dpad_up");
        dpadDown = loadBm("mgs3_dpad_down");
        dpadLeft = loadBm("mgs3_dpad_left");
        dpadRight = loadBm("mgs3_dpad_right");
        for (int i = 0; i < PROFILE_COUNT; i++) profiles.add(new ArrayList<Placement>());
        loadAll();
        preloadAsync();
    }

    /** Decode every button image the layouts use once, off the main thread, so the first
     *  switch to a layout does not hitch the game while PNGs are read and decoded. */
    private void preloadAsync() {
        final ArrayList<String> names = new ArrayList<>();
        for (List<Placement> list : profiles) {
            for (Placement pl : list) {
                BtnDef d = DEF_MAP.get(pl.id);
                if (d == null) continue;
                if (!names.contains(d.icon)) names.add(d.icon);
                if (!names.contains(d.iconPressed)) names.add(d.iconPressed);
            }
        }
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                for (String n : names) {
                    if (destroyed) return;
                    try { loadBm(n); } catch (Throwable ignored) { }
                }
            }
        }, "hud-preload");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        destroyed = false;
        if (!editando) startPolling();
    }

    @Override protected void onDetachedFromWindow() {
        destroyed = true;
        stopPolling();
        releaseCam();
        super.onDetachedFromWindow();
    }

    /** No polling or camera ticks while the app is in the background. */
    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (editando) return;
        if (visibility == View.VISIBLE) { if (isAttachedToWindow()) startPolling(); }
        else { stopPolling(); releaseCam(); }
    }

    private void startPolling() {
        if (polling) return;
        polling = true;
        handler.post(pollTask);
    }

    private void stopPolling() {
        polling = false;
        handler.removeCallbacks(pollTask);
    }

    public void reloadSkin() {
        skin = AjustesMGS3.skin2(getContext());
        synchronized (bmCache) { bmCache.clear(); }
        stickThumb = loadBm("mgs3_stick_thumb");
        stickThumbP = loadBm("mgs3_stick_thumb_pressed");
        dpadUp = loadBm("mgs3_dpad_up");
        dpadDown = loadBm("mgs3_dpad_down");
        dpadLeft = loadBm("mgs3_dpad_left");
        dpadRight = loadBm("mgs3_dpad_right");
        invalidate();
    }

    private Bitmap loadBm(String name) {
        synchronized (bmCache) { if (bmCache.containsKey(name)) return bmCache.get(name); }
        final String skin = this.skin; // the skin this decode belongs to (shadows the field on purpose)
        Bitmap b = null;
        // skin escolhida em Ajustes (pasta controles/skins/<id>/); sem ela, cai no visual padrao
        if (!"default".equals(skin)) {
            try {
                InputStream in = getContext().getAssets().open("controles/skins/" + skin + "/" + name + ".png");
                b = BitmapFactory.decodeStream(in);
                in.close();
            } catch (Exception ignored) { }
        }
        if (b == null) try {
            InputStream in = getContext().getAssets().open("controles/" + name + ".png");
            b = BitmapFactory.decodeStream(in);
            in.close();
        } catch (Exception ignored) { }
        synchronized (bmCache) {
            if (!skin.equals(this.skin)) return b;                        // skin changed meanwhile: do not cache
            if (bmCache.containsKey(name)) return bmCache.get(name);      // the other thread got there first
            bmCache.put(name, b);
        }
        return b;
    }

    private float dp(float v) { return v * dens; }

    private void addDef(int prof, String id, float cx, float cy, float size) { addDef(prof, id, cx, cy, size, 75); }

    private void addDef(int prof, String id, float cx, float cy, float size, int alpha) {
        BtnDef d = DEF_MAP.get(id);
        if (d == null) return;
        profiles.get(prof).add(new Placement(id, cx, cy, size, alpha, d.defToggle));
    }

    // Where the right thumb rests (bottom-right). The big button of every layout sits here, so the
    // thumb never has to relearn where it is; the others fan out around it on an arc.
    private static final float THUMB_X = 0.905f, THUMB_Y = 0.765f;
    // Screen shape the arcs are drawn for (a phone held sideways, 20:9). Arc positions are worked out
    // in pixels and turned into fractions, so the arc stays round on 19.5:9 to 21:9 screens.
    private static final float REF_ASPECT = 2.2f;

    /** A button on the thumb arc: r = distance from the big button (in screen heights), deg = 0 right, 90 up, 180 left. */
    private void addArc(int prof, String id, float r, float deg, float size, int alpha) {
        double a = Math.toRadians(deg);
        float cx = THUMB_X + (float) (r * Math.cos(a)) / REF_ASPECT;
        float cy = THUMB_Y - (float) (r * Math.sin(a));
        addDef(prof, id, cx, cy, size, alpha);
    }

    private void loadDefaults(int prof) {
        List<Placement> l = profiles.get(prof);
        l.clear();
        // Phone-shooter layout. Left thumb: stick. Right thumb: the big button where it rests, the rest
        // fanned out on an arc around it (most used = closest). Quick slots sit in the top corners, Codec
        // and Survival Editor small at top-centre. The middle-right stays empty so camera swipes have room.
        // Idle buttons are see-through (50-85%) and light up to 100% while touched, like most mobile games.
        // Sizes are fractions of the screen height; alpha is the idle opacity in %.
        if (prof == P_FREE || prof == P_ARMED) {
            addDef(prof, "STICK_L",     0.130f, 0.720f, 0.300f, 50);
            addDef(prof, "LT_ITEM",     0.070f, 0.150f, 0.125f, 65);
            addDef(prof, "LB_STALK",    0.070f, 0.320f, 0.115f, 65);
            addDef(prof, "RT_WEP",      0.930f, 0.150f, 0.125f, 65);
            addDef(prof, "BACK_CODEC",  0.455f, 0.085f, 0.095f, 50);
            addDef(prof, "START_PAUSE", 0.545f, 0.085f, 0.095f, 50);
            addDef(prof, "X_FIRE",      THUMB_X, THUMB_Y, 0.210f, 85);
            addArc(prof, "B_CQC",       0.235f, 178f, 0.160f, 80);
            addArc(prof, "Y_ACTION",    0.235f, 128f, 0.140f, 75);
            addArc(prof, "A_CROUCH",    0.235f,  80f, 0.140f, 75);
            addArc(prof, "RB_FPS",      0.430f, 152f, 0.115f, 65);
            addArc(prof, "L3_LOWER",    0.430f, 190f, 0.110f, 60);
        } else if (prof == P_FPS) {
            addDef(prof, "LT_PEEK",     0.070f, 0.170f, 0.125f, 65);
            addDef(prof, "RT_PEEK",     0.930f, 0.170f, 0.125f, 65);
            addDef(prof, "LTRT_UP",     0.500f, 0.120f, 0.115f, 55);
            addDef(prof, "X_FIRE",      THUMB_X, THUMB_Y, 0.220f, 85);
            addArc(prof, "L3_LOWER",    0.240f, 178f, 0.120f, 70);
            addArc(prof, "RB_EXIT",     0.240f, 130f, 0.140f, 75);
            addArc(prof, "R3_ZOOM",     0.240f,  82f, 0.130f, 75);
        } else if (prof == P_CODEC) {
            addDef(prof, "DPAD",        0.160f, 0.660f, 0.340f, 70);
            addDef(prof, "BACK_CODEC",  0.455f, 0.085f, 0.095f, 55);
            addDef(prof, "START_PAUSE", 0.545f, 0.085f, 0.095f, 55);
            addDef(prof, "B_OK",        THUMB_X, THUMB_Y, 0.180f, 85);
            addArc(prof, "A_BACK",      0.230f, 175f, 0.140f, 75);
            addArc(prof, "Y_CODEC_FF",  0.230f, 100f, 0.130f, 70);
        } else if (prof == P_CUT) {
            addDef(prof, "START_PAUSE", 0.500f, 0.085f, 0.100f, 55);
            addDef(prof, "SKIP_CUT",    THUMB_X, THUMB_Y, 0.150f, 80);
            addArc(prof, "RB_FPS",      0.200f, 100f, 0.115f, 60);
            addArc(prof, "B_OK",        0.230f, 175f, 0.140f, 75);
        }
        // P_SUB_ITEM & P_SUB_WEP default empty (user preferred joystick scrolling; optional in editor!)
    }

    private void loadAll() {
        SharedPreferences sp = AjustesMGS3.de(getContext());
        // New button art + arrangement: drop layouts saved by older versions once.
        boolean fresh = sp.getInt("dyn2_layout_v", 0) < LAYOUT_VERSION;
        if (fresh) {
            SharedPreferences.Editor ed = sp.edit();
            for (int i = 0; i < PROFILE_COUNT; i++) ed.remove("dyn2_p_" + i);
            ed.putInt("dyn2_layout_v", LAYOUT_VERSION).apply();
        }
        for (int i = 0; i < PROFILE_COUNT; i++) {
            String raw = fresh ? null : sp.getString("dyn2_p_" + i, null);
            if (raw == null) { loadDefaults(i); continue; }
            List<Placement> l = profiles.get(i);
            l.clear();
            if (!raw.isEmpty()) {
                for (String item : raw.split("\\|")) {
                    String[] parts = item.split(",");
                    if (parts.length < 6) continue;
                    String id = parts[0];
                    if (!DEF_MAP.containsKey(id)) continue;
                    try {
                        float cx = Float.parseFloat(parts[1]);
                        float cy = Float.parseFloat(parts[2]);
                        float sz = Float.parseFloat(parts[3]);
                        int al = Integer.parseInt(parts[4]);
                        boolean tg = "1".equals(parts[5]);
                        l.add(new Placement(id, cx, cy, sz, al, tg));
                    } catch (Exception ignored) { }
                }
            }
        }
        // layouts saved before the codec fast-forward (Y) button existed: add it once
        if (!fresh && !sp.getBoolean("codec_ff_added", false)) {
            List<Placement> cl = profiles.get(P_CODEC);
            boolean has = false;
            for (Placement pl : cl) if (pl.id.equals("Y_CODEC_FF")) has = true;
            if (!has) {
                BtnDef d = DEF_MAP.get("Y_CODEC_FF");
                if (d != null) cl.add(new Placement(d.id, d.defCx, d.defCy, d.defSize, 75, false));
            }
            sp.edit().putBoolean("codec_ff_added", true).apply();
        }
        // the save prompt and some codec calls come up while the cutscene flag is still set: that layout
        // needs an A button too. Added once to layouts saved before it existed.
        if (!sp.getBoolean("dyn2_cut_ok_added", false)) {
            boolean has = false;
            for (Placement pl : profiles.get(P_CUT)) if (pl.id.equals("B_OK")) has = true;
            if (!has) addArc(P_CUT, "B_OK", 0.230f, 175f, 0.140f, 75);
            sp.edit().putBoolean("dyn2_cut_ok_added", true).apply();
        }
        layoutAll();
    }

    public void saveAll() {
        SharedPreferences.Editor ed = AjustesMGS3.de(getContext()).edit();
        for (int i = 0; i < PROFILE_COUNT; i++) {
            StringBuilder sb = new StringBuilder();
            for (Placement pl : profiles.get(i)) {
                if (sb.length() > 0) sb.append('|');
                sb.append(pl.id).append(',')
                  .append(pl.cx).append(',').append(pl.cy).append(',')
                  .append(pl.size).append(',').append(pl.alpha).append(',')
                  .append(pl.toggle ? '1' : '0');
            }
            ed.putString("dyn2_p_" + i, sb.toString());
        }
        ed.putFloat("hud_sens", sens);
        ed.putFloat("hud_sens_aim", sensAim);
        ed.apply();
    }

    public void resetProfile() {
        loadDefaults(profile);
        selectedId = null;
        if (onSelect != null) onSelect.onSelect(null);
        layoutAll();
        invalidate();
    }

    public void setProfile(int p) {
        profile = Math.max(0, Math.min(PROFILE_COUNT - 1, p));
        selectedId = null;
        if (onSelect != null) onSelect.onSelect(null);
        layoutAll();
        invalidate();
    }

    public int getProfile() { return profile; }
    public float getSensitivity() { return sens; }
    public void setSensitivity(float s) { sens = Math.max(0.5f, Math.min(20.0f, s)); }
    public float getSensitivityAim() { return sensAim; }
    public void setSensitivityAim(float s) { sensAim = Math.max(0.5f, Math.min(20.0f, s)); }

    public Placement getSelected() {
        if (selectedId == null) return null;
        for (Placement pl : profiles.get(profile)) if (pl.id.equals(selectedId)) return pl;
        return null;
    }

    public void addButton(String id) {
        BtnDef d = DEF_MAP.get(id);
        if (d == null) return;
        for (Placement pl : profiles.get(profile)) {
            if (pl.id.equals(id)) {
                selectedId = id;
                if (onSelect != null) onSelect.onSelect(pl);
                invalidate();
                return;
            }
        }
        Placement np = new Placement(id, d.defCx, d.defCy, d.defSize, 75, d.defToggle);
        profiles.get(profile).add(np);
        selectedId = id;
        layoutAll();
        if (onSelect != null) onSelect.onSelect(np);
        invalidate();
    }

    public void removeSelected() {
        if (selectedId == null) return;
        List<Placement> l = profiles.get(profile);
        for (int i = l.size() - 1; i >= 0; i--) {
            if (l.get(i).id.equals(selectedId)) l.remove(i);
        }
        selectedId = null;
        if (onSelect != null) onSelect.onSelect(null);
        invalidate();
    }

    public void updateSelected(float size, int alpha, boolean toggle) {
        Placement pl = getSelected();
        if (pl == null) return;
        pl.size = Math.max(0.05f, Math.min(0.45f, size));
        pl.alpha = Math.max(15, Math.min(100, alpha));
        pl.toggle = toggle;
        layoutAll();
        invalidate();
    }

    private void layoutAll() {
        if (W <= 0 || H <= 0) return;
        for (List<Placement> list : profiles) {
            for (Placement pl : list) {
                BtnDef d = DEF_MAP.get(pl.id);
                if (d == null) continue;
                float bh = pl.size * H;
                float bw = bh * d.aspect;
                float cx = Math.max(bw / 2f, Math.min(W - bw / 2f, pl.cx * W));
                float cy = Math.max(bh / 2f, Math.min(H - bh / 2f, pl.cy * H));
                pl.rect.set(cx - bw / 2f, cy - bh / 2f, cx + bw / 2f, cy + bh / 2f);
            }
        }
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        W = w; H = h;
        layoutAll();
    }

    /** Buttons on screen now. The list is reused: valid until the next call, do not keep it. */
    private List<Placement> activeButtons() {
        ArrayList<Placement> out = activeBuf;
        out.clear();
        out.addAll(profiles.get(profile));
        if (!editando) {
            if (subItemOpen) out.addAll(profiles.get(P_SUB_ITEM));
            if (subWepOpen) out.addAll(profiles.get(P_SUB_WEP));
        }
        return out;
    }

    private void drawBtn(Canvas c, Placement pl) {
        BtnDef d = DEF_MAP.get(pl.id);
        if (d == null) return;
        boolean pressed = pl.pointer >= 0 || pl.pointer == -2 || activeToggles.contains(pl.id);
        int a = pressed ? 255 : (pl.alpha * 255 / 100);
        p.setAlpha(a);

        if (d.special == 4) { // Left stick
            Bitmap ring = loadBm("mgs3_stick_range");
            if (ring != null) c.drawBitmap(ring, null, pl.rect, p);
            float r = pl.rect.width() * 0.24f;
            float tx = pl.rect.centerX() + stickDx * pl.rect.width() * 0.26f;
            float ty = pl.rect.centerY() + stickDy * pl.rect.height() * 0.26f;
            Bitmap th = (stickPtr >= 0) ? stickThumbP : stickThumb;
            if (th != null) { tmp.set(tx - r, ty - r, tx + r, ty + r); c.drawBitmap(th, null, tmp, p); }
            return;
        }
        if (d.special == 5) { // D-pad
            Bitmap b = dpadFace == 1 ? dpadUp : dpadFace == 2 ? dpadDown : dpadFace == 3 ? dpadLeft : dpadFace == 4 ? dpadRight : loadBm("mgs3_dpad");
            if (b != null) c.drawBitmap(b, null, pl.rect, p);
            return;
        }

        Bitmap bm = loadBm(pressed ? d.iconPressed : d.icon);
        if (bm == null) bm = loadBm(d.icon);
        if (bm != null) {
            float shrink = pressed ? pl.rect.width() * 0.04f : 0f;
            tmp.set(pl.rect.left + shrink, pl.rect.top + shrink, pl.rect.right - shrink, pl.rect.bottom - shrink);
            c.drawBitmap(bm, null, tmp, p);
        }
        if (activeToggles.contains(pl.id) && !editando) {
            pm.setStyle(Paint.Style.STROKE);
            pm.setStrokeWidth(dp(2f));
            pm.setColor(0xFFBDBE9F);
            if (d.aspect > 1.1f) c.drawRoundRect(pl.rect, dp(8f), dp(8f), pm);
            else c.drawCircle(pl.rect.centerX(), pl.rect.centerY(), pl.rect.width() / 2f, pm);
        }
    }

    @Override protected void onDraw(Canvas c) {
        for (Placement pl : activeButtons()) {
            drawBtn(c, pl);
            if (editando) {
                boolean sel = pl.id.equals(selectedId);
                pm.setStyle(Paint.Style.STROKE);
                pm.setStrokeWidth(dp(sel ? 2.5f : 1f));
                pm.setColor(sel ? 0xFF8DC149 : 0x66FFFFFF);
                c.drawRoundRect(pl.rect, dp(6f), dp(6f), pm);
                if (sel) {
                    BtnDef d = DEF_MAP.get(pl.id);
                    pm.setStyle(Paint.Style.FILL);
                    pm.setTextSize(dp(11f));
                    pm.setTextAlign(Paint.Align.CENTER);
                    String txt = (d == null ? pl.id : d.label) + (pl.toggle ? " [T]" : "");
                    float ty = pl.rect.top > dp(20f) ? pl.rect.top - dp(5f) : pl.rect.bottom + dp(13f);
                    c.drawText(txt, pl.rect.centerX(), ty, pm);
                }
            }
        }
    }

    private boolean hit(RectF r, float x, float y) {
        float pad = dp(8f);
        return x >= r.left - pad && x <= r.right + pad && y >= r.top - pad && y <= r.bottom + pad;
    }

    /** Round buttons are hit-tested as circles, so two neighbours on a thumb arc never steal each other's corners. */
    private boolean hitBtn(Placement pl, BtnDef d, float x, float y) {
        if (d.aspect > 1.1f) return hit(pl.rect, x, y);
        float r = pl.rect.width() / 2f + dp(8f);
        float dx = x - pl.rect.centerX(), dy = y - pl.rect.centerY();
        return dx * dx + dy * dy <= r * r;
    }

    private void haptic() { if (vibrar) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); }

    private void sendAction(BtnDef d, boolean down) {
        if (d.special == 1) { ControleMGS3.gatilho(true, down ? 1f : 0f); subItemOpen = down; }
        else if (d.special == 2) { ControleMGS3.gatilho(false, down ? 1f : 0f); subWepOpen = down; }
        else if (d.special == 3) { ControleMGS3.gatilho(true, down ? 1f : 0f); ControleMGS3.gatilho(false, down ? 1f : 0f); }
        else if (d.bit != 0) {
            // pressing the on-screen Codec button is proof the player wants the codec layout, so let it switch quickly
            if (down && d.bit == ControleMGS3.BACK) estado.intentCodec(SystemClock.uptimeMillis());
            ControleMGS3.botao(d.bit, down);
        }
    }

    private boolean handleEdit(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                Placement found = null;
                List<Placement> list = profiles.get(profile);
                for (int i = list.size() - 1; i >= 0; i--) {
                    if (hit(list.get(i).rect, e.getX(), e.getY())) { found = list.get(i); break; }
                }
                selectedId = found == null ? null : found.id;
                if (found != null) {
                    dragPtr = e.getPointerId(0);
                    dragOx = found.rect.centerX() - e.getX();
                    dragOy = found.rect.centerY() - e.getY();
                }
                if (onSelect != null) onSelect.onSelect(found);
                break;
            }
            case MotionEvent.ACTION_POINTER_DOWN:
                if (getSelected() != null && e.getPointerCount() == 2) {
                    pinching = true;
                    pinchD0 = Math.max(1f, (float) Math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)));
                    pinchS0 = getSelected().size;
                }
                break;
            case MotionEvent.ACTION_MOVE: {
                Placement sel = getSelected();
                if (sel == null) return true;
                if (pinching && e.getPointerCount() >= 2) {
                    float d = (float) Math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1));
                    sel.size = Math.max(0.05f, Math.min(0.45f, pinchS0 * d / pinchD0));
                    layoutAll();
                    if (onSelect != null) onSelect.onSelect(sel);
                } else if (!pinching && dragPtr >= 0) {
                    int idx = e.findPointerIndex(dragPtr);
                    if (idx >= 0 && W > 0 && H > 0) {
                        sel.cx = Math.max(0f, Math.min(1f, (e.getX(idx) + dragOx) / W));
                        sel.cy = Math.max(0f, Math.min(1f, (e.getY(idx) + dragOy) / H));
                        layoutAll();
                    }
                }
                break;
            }
            case MotionEvent.ACTION_POINTER_UP:
                if (e.getPointerCount() - 1 < 2) { pinching = false; dragPtr = -1; }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                pinching = false; dragPtr = -1;
                break;
        }
        invalidate();
        return true;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (editando) return handleEdit(e);
        int act = e.getActionMasked();
        boolean repaint = true;
        if (act == MotionEvent.ACTION_DOWN || act == MotionEvent.ACTION_POINTER_DOWN) {
            int i = e.getActionIndex();
            int pid = e.getPointerId(i);
            float x = e.getX(i), y = e.getY(i);
            // 1. Check buttons first
            List<Placement> active = activeButtons();
            for (int k = active.size() - 1; k >= 0; k--) {
                Placement pl = active.get(k);
                BtnDef d = DEF_MAP.get(pl.id);
                if (d == null || !hitBtn(pl, d, x, y)) continue;
                if (d.special == 4) {
                    stickPtr = pid;
                    stickOriginX = pl.rect.centerX();
                    stickOriginY = pl.rect.centerY();
                    updateStick(x, y, pl.rect.width() * 0.42f);
                    return true;
                }
                if (d.special == 5) {
                    dpadPtr = pid;
                    updateDpad(pl.rect, x, y);
                    haptic();
                    return true;
                }
                if (pl.toggle) {
                    boolean nowOn = !activeToggles.contains(pl.id);
                    // Sync RB_FPS / RB_EXIT toggle cleanly
                    if (pl.id.equals("RB_FPS") || pl.id.equals("RB_EXIT")) {
                        if (pl.id.equals("RB_EXIT")) {
                            activeToggles.remove("RB_FPS");
                            activeToggles.remove("RB_EXIT");
                            sendAction(d, false);
                            profile = P_FREE;
                        } else if (nowOn) {
                            activeToggles.add("RB_FPS");
                            sendAction(d, true);
                            profile = P_FPS;
                        } else {
                            activeToggles.remove("RB_FPS");
                            sendAction(d, false);
                            profile = P_FREE;
                        }
                    } else {
                        if (nowOn) activeToggles.add(pl.id);
                        else activeToggles.remove(pl.id);
                        sendAction(d, nowOn);
                    }
                    haptic();
                    invalidate();
                    return true;
                }
                if (pl.pointer < 0) {
                    pl.pointer = pid;
                    sendAction(d, true);
                    haptic();
                    invalidate();
                    return true;
                }
            }
            // 2. Empty screen touch -> swipe look (right half; anywhere in first person)
            if (camPtr < 0 && (x >= W * 0.5f || firstPerson())) {
                camPtr = pid;
                camLastX = x;
                camLastY = y;
                camPendX = camPendY = 0;
            }
        } else if (act == MotionEvent.ACTION_MOVE) {
            repaint = false; // a camera swipe changes nothing on screen: skip the redraw
            for (int i = 0; i < e.getPointerCount(); i++) {
                int pid = e.getPointerId(i);
                float x = e.getX(i), y = e.getY(i);
                if (pid == stickPtr) {
                    Placement sp = findById("STICK_L");
                    updateStick(x, y, sp != null ? sp.rect.width() * 0.42f : dp(50f));
                    repaint = true;
                } else if (pid == dpadPtr) {
                    Placement dp = findById("DPAD");
                    if (dp != null) { updateDpad(dp.rect, x, y); repaint = true; }
                } else if (pid == camPtr) {
                    moveCam(x, y);
                }
            }
        } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_POINTER_UP || act == MotionEvent.ACTION_CANCEL) {
            int i = e.getActionIndex();
            int pid = e.getPointerId(i);
            if (pid == stickPtr) {
                stickPtr = -1; stickDx = 0; stickDy = 0;
                ControleMGS3.analogico(true, 0, 0);
            }
            if (pid == dpadPtr) {
                dpadPtr = -1; dpadFace = 0;
                ControleMGS3.botao(ControleMGS3.ESQUERDA, false);
                ControleMGS3.botao(ControleMGS3.DIREITA, false);
                ControleMGS3.botao(ControleMGS3.CIMA, false);
                ControleMGS3.botao(ControleMGS3.BAIXO, false);
            }
            if (pid == camPtr) releaseCam();
            for (List<Placement> list : profiles) {
                for (Placement pl : list) {
                    if (pl.pointer == pid) {
                        pl.pointer = -1;
                        BtnDef d = DEF_MAP.get(pl.id);
                        if (d != null) sendAction(d, false);
                    }
                }
            }
            if (act == MotionEvent.ACTION_CANCEL) {
                activeToggles.clear();
                subItemOpen = false;
                subWepOpen = false;
                releaseCam();
                stickPtr = -1; stickDx = 0; stickDy = 0;
                ControleMGS3.solta();
            }
        }
        if (repaint) invalidate();
        return true;
    }

    /** True while the game is (or is about to be) in first person. */
    private boolean firstPerson() {
        if (profile == P_FPS) return true;
        if (profile != P_FREE && profile != P_ARMED) return false;
        if (activeToggles.contains("RB_FPS")) return true;
        for (Placement pl : profiles.get(profile)) {
            if (pl.id.startsWith("RB_") && pl.pointer >= 0) return true;
        }
        return false;
    }

    /** Camera follows finger travel: each swipe is stored, then paid out frame by frame. */
    private void moveCam(float x, float y) {
        camPendX += (x - camLastX) / dens;
        camPendY += (y - camLastY) / dens;
        camLastX = x; camLastY = y;
        float max = Math.max(4f, camStep(CAM_TICK_MS) * CAM_CARRY); // little stored travel: stops soon after the finger
        float len = (float) Math.hypot(camPendX, camPendY);
        if (len > max) { camPendX *= max / len; camPendY *= max / len; }
        if (!camRunning) { camRunning = true; camLastNs = 0; camIdle = 0; Choreographer.getInstance().postFrameCallback(camTick); }
    }

    /** Finger travel (dp) that one frame at full tilt stands for. */
    private boolean xFireDown() { for (List<Placement> l : profiles) for (Placement pl : l) if ("X_FIRE".equals(pl.id) && pl.pointer >= 0) return true; return false; }
    private boolean isAiming() { return firstPerson() || xFireDown(); }
    private float camStep(float dtMs) { float active = isAiming() ? sensAim : sens; return CAM_FULL * dtMs / active; }

    private boolean camRunning, camStickLeft;
    private long camLastNs;
    private int camIdle;
    // One step per display frame (vsync), right after that frame's touch events, so the camera follows
    // the finger at the screen's own rate (60/90/120 Hz) instead of a fixed 16 ms timer.
    private final Choreographer.FrameCallback camTick = new Choreographer.FrameCallback() {
        @Override public void doFrame(long frameTimeNanos) {
            float dtMs = camLastNs == 0 ? CAM_TICK_MS : Math.max(4f, Math.min(34f, (frameTimeNanos - camLastNs) / 1e6f));
            camLastNs = frameTimeNanos;
            if (camPtr < 0) { camRunning = false; return; }
            float len = (float) Math.hypot(camPendX, camPendY);
            if (len < 0.02f) {
                // finger is still: stop the camera at once, and sleep after half a second
                if (camIdle == 0) ControleMGS3.analogico(camStickLeft, 0, 0);
                if (++camIdle > 30) { camRunning = false; return; }
                Choreographer.getInstance().postFrameCallback(this);
                return;
            }
            camIdle = 0;
            float step = camStep(dtMs);
            // pay out everything the finger moved this frame (up to full tilt): no trailing lag
            float use = Math.min(step, len);
            // slightly above linear, so small swipes still turn the camera (feels direct, not like a stick)
            float tilt = CAM_DEAD + (1f - CAM_DEAD) * (float) Math.pow(use / step, CAM_CURVE);
            boolean useLeft = isAiming();
            if (useLeft != camStickLeft) {
                ControleMGS3.analogico(camStickLeft, 0, 0);
                camStickLeft = useLeft;
            }
            ControleMGS3.analogico(useLeft, camPendX / len * tilt, camPendY / len * tilt);
            camPendX -= camPendX / len * use;
            camPendY -= camPendY / len * use;
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    private void releaseCam() {
        if (camPtr < 0) return;
        Choreographer.getInstance().removeFrameCallback(camTick);
        camRunning = false;
        camPtr = -1;
        camPendX = camPendY = 0;
        ControleMGS3.analogico(camStickLeft, 0, 0);
        camStickLeft = false;
    }

    private Placement findById(String id) {
        List<Placement> l = profiles.get(profile);
        for (int i = 0; i < l.size(); i++) if (l.get(i).id.equals(id)) return l.get(i);
        if (!editando) {
            if (subItemOpen) { l = profiles.get(P_SUB_ITEM); for (int i = 0; i < l.size(); i++) if (l.get(i).id.equals(id)) return l.get(i); }
            if (subWepOpen)  { l = profiles.get(P_SUB_WEP);  for (int i = 0; i < l.size(); i++) if (l.get(i).id.equals(id)) return l.get(i); }
        }
        return null;
    }

    private static float clamp(float v) { return Math.max(-1f, Math.min(1f, v)); }

    private void updateStick(float x, float y, float maxR) {
        float dx = clamp((x - stickOriginX) / Math.max(1f, maxR));
        float dy = clamp((y - stickOriginY) / Math.max(1f, maxR));
        float m = (float) Math.hypot(dx, dy);
        if (m > 1f) { dx /= m; dy /= m; }
        stickDx = dx; stickDy = dy;
        ControleMGS3.analogico(true, dx, dy);
    }

    private void updateDpad(RectF r, float x, float y) {
        float fx = (x - r.centerX()) / (r.width() / 2f);
        float fy = (y - r.centerY()) / (r.height() / 2f);
        float lim = 0.30f;
        ControleMGS3.botao(ControleMGS3.ESQUERDA, fx < -lim);
        ControleMGS3.botao(ControleMGS3.DIREITA, fx > lim);
        ControleMGS3.botao(ControleMGS3.CIMA, fy < -lim);
        ControleMGS3.botao(ControleMGS3.BAIXO, fy > lim);
        if (Math.abs(fx) < lim && Math.abs(fy) < lim) dpadFace = 0;
        else if (Math.abs(fx) >= Math.abs(fy)) dpadFace = fx < 0 ? 3 : 4;
        else dpadFace = fy < 0 ? 1 : 2;
    }
}
