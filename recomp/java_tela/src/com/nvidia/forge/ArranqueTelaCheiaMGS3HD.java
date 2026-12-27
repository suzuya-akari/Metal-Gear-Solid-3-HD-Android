package com.nvidia.forge;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.input.InputManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.Surface;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/**
 * Tela de entrada do MGS3 no celular (o LAUNCHER do manifesto: o nome desta classe
 * substituiu o da ForgeDownloaderActivity, mesmo tamanho de string).
 *
 *   Jogar     -> video da NVIDIA (NvidiaSplashVideoActivity) -> MainActivity (o jogo)
 *   Ajustes   -> limite de quadros, controles na tela, vibracao, opacidade
 *   Controles -> editor da disposicao dos botoes (arrastar / pinca), como no MGR
 *
 * E registra, para TODAS as telas do app: tela cheia imersiva (sem barras do
 * sistema), recorte da camera, video da abertura centrado e, no jogo, os
 * controles na tela (somem sozinhos com um controle de verdade ligado).
 */
public class ArranqueTelaCheiaMGS3HD extends Activity {
    private static boolean registrado;
    private static final String SPLASH = "com.nvidia.forge.NvidiaSplashVideoActivity";
    private static final String JOGO = "com.nvidia.forge.MainActivity";

    // ------------------------------------------------------------ tela cheia

    static void telaCheia(Activity a) {
        Window w = a.getWindow();
        w.setBackgroundDrawableResource(android.R.color.black);
        w.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            w.setAttributes(lp);
        }
        imersivo(w.getDecorView());
    }

    @SuppressWarnings("deprecation")
    static void imersivo(View d) {
        d.setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    }

    /** O video da abertura (16:9) ficava encostado a esquerda: centraliza. */
    static void centralizaVideo(Activity a) {
        int id = a.getResources().getIdentifier("videoview", "id", a.getPackageName());
        View v = id != 0 ? a.findViewById(id) : null;
        if (v != null && v.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) v.getLayoutParams();
            if (lp.gravity != Gravity.CENTER) { lp.gravity = Gravity.CENTER; v.setLayoutParams(lp); }
        }
        View raiz = a.findViewById(android.R.id.content);
        if (raiz != null) raiz.setBackgroundColor(Color.BLACK);
    }

    // ------------------------------------------------ controles dentro do jogo

    private static android.view.View sobreposto;
    private static InputManager.InputDeviceListener ouvinte;

    static void atualizaControles(Activity a) {
        if (sobreposto == null) return;
        String modo = AjustesMGS3.controles(a);
        boolean mostra = AjustesMGS3.CONTROLES_SEMPRE.equals(modo)
                || (AjustesMGS3.CONTROLES_AUTO.equals(modo) && !ControleMGS3.temControleFisico());
        if (!mostra && sobreposto.getVisibility() == View.VISIBLE) { ControleMGS3.solta(); ControleMGS3.esquece(); }
        if (mostra) ControleMGS3.conecta();
        sobreposto.setVisibility(mostra ? View.VISIBLE : View.GONE);
    }

    static void poeControles(final Activity a) {
        if (sobreposto != null && sobreposto.getContext() == a) { atualizaControles(a); return; }
        if (AjustesMGS3.CONTROLES_NUNCA.equals(AjustesMGS3.controles(a))) return;
        sobreposto = AjustesMGS3.hudDynamic2(a) ? new DynamicHudView2(a, false) : AjustesMGS3.hudDynamic(a) ? new DynamicHudView(a, false) : new ControleNaTela(a, false);
        a.addContentView(sobreposto, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        InputManager im = (InputManager) a.getSystemService(Context.INPUT_SERVICE);
        if (im != null && ouvinte == null) {
            ouvinte = new InputManager.InputDeviceListener() {
                @Override public void onInputDeviceAdded(int id) { atualizaControles(a); }
                @Override public void onInputDeviceRemoved(int id) { atualizaControles(a); }
                @Override public void onInputDeviceChanged(int id) { atualizaControles(a); }
            };
            im.registerInputDeviceListener(ouvinte, new Handler(Looper.getMainLooper()));
        }
        atualizaControles(a);
    }

    /** Pede a taxa da tela igual ao limite de quadros (a do S25+ e 120 Hz); com a geracao de
     *  quadros ligada, o dobro (60 do jogo + 60 gerados = 120). */
    static void taxaDaTela(Activity a) {
        if (Build.VERSION.SDK_INT < 30) return;
        int fps = AjustesMGS3.taxaTela(a);
        int id = a.getResources().getIdentifier("surfaceview", "id", a.getPackageName());
        View v = id != 0 ? a.findViewById(id) : null;
        if (!(v instanceof SurfaceView)) v = acharSurface(a.getWindow().getDecorView());
        if (v instanceof SurfaceView) {
            Surface s = ((SurfaceView) v).getHolder().getSurface();
            try { if (s != null && s.isValid()) s.setFrameRate(fps > 0 ? fps : 0f, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT); }
            catch (Throwable t) { }
        }
    }

    private static View acharSurface(View v) {
        if (v instanceof SurfaceView) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) { View r = acharSurface(g.getChildAt(i)); if (r != null) return r; }
        }
        return null;
    }

    private static final int[] dpadKey = new int[4], dpadHat = new int[4];   /* por slot da Forge */

    /** Slot em que a Forge poe este controle (o mesmo dos botoes dele); 0 se nao der para saber. */
    private static int slotDe(android.view.InputEvent ev) {
        try {
            java.lang.reflect.Method m = Class.forName("com.nvidia.forge.InputSystem")
                    .getDeclaredMethod("getDeviceNumber", android.view.InputEvent.class);
            m.setAccessible(true);
            int slot = (Integer) m.invoke(null, ev);
            return slot > 0 && slot < 4 ? slot : 0;
        } catch (Throwable t) {
            android.util.Log.w("MGS3-Controle", "slot do controle indisponivel: " + t);
            return 0;
        }
    }

    /** Slot 0: soma no lado nativo (como antes). Outros: grava no estado da propria Forge. */
    private static void enviaDpad(int slot) {
        int bits = dpadKey[slot] | dpadHat[slot];
        if (slot == 0) { ControleMGS3.dpadFisico(bits); return; }
        try {
            java.lang.reflect.Field f = Class.forName("com.nvidia.forge.InputSystem")
                    .getDeclaredField("mGameControllerState");
            f.setAccessible(true);
            Object estado = java.lang.reflect.Array.get(f.get(null), slot);
            java.lang.reflect.Field b = estado.getClass().getField("mButtons");
            b.setInt(estado, (b.getInt(estado) & ~0x000F) | bits);
            java.lang.reflect.Method r = estado.getClass().getMethod("refresh", int.class);
            r.invoke(estado, slot);
        } catch (Throwable t) {
            android.util.Log.w("MGS3-Controle", "D-pad no slot " + slot + ": " + t);
        }
    }
    private static void instalaDpad(final Activity a) {
        final android.view.Window w = a.getWindow();
        if (w == null) return;
        final android.view.Window.Callback orig = w.getCallback();
        if (orig == null) { LogArquivo.anexa("instalaDpad: callback null"); return; }
        if (java.lang.reflect.Proxy.isProxyClass(orig.getClass())) return;
        android.view.Window.Callback proxy = (android.view.Window.Callback) java.lang.reflect.Proxy.newProxyInstance(
            android.view.Window.Callback.class.getClassLoader(),
            new Class<?>[] { android.view.Window.Callback.class },
            new java.lang.reflect.InvocationHandler() {
                @Override public Object invoke(Object p, java.lang.reflect.Method m, Object[] args) throws Throwable {
                    String n = m.getName();
                    if ("dispatchKeyEvent".equals(n) && args != null && args.length == 1 && args[0] instanceof android.view.KeyEvent) {
                        android.view.KeyEvent ev = (android.view.KeyEvent) args[0];
                        int kc = ev.getKeyCode();
                        if (kc == 24 || kc == 25 || kc == 164) {
                            if (ev.getAction() == android.view.KeyEvent.ACTION_DOWN) {
                                try {
                                    android.media.AudioManager am = (android.media.AudioManager) a.getSystemService(android.content.Context.AUDIO_SERVICE);
                                    if (am != null) {
                                        int dir = (kc == 24) ? android.media.AudioManager.ADJUST_RAISE
                                                : (kc == 25) ? android.media.AudioManager.ADJUST_LOWER
                                                : android.media.AudioManager.ADJUST_TOGGLE_MUTE;
                                        am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, dir, android.media.AudioManager.FLAG_SHOW_UI);
                                    } else {
                                        LogArquivo.anexa("VOL: AudioManager null");
                                    }
                                } catch (Throwable t) {
                                    LogArquivo.anexa("VOL err: " + t);
                                }
                            }
                            return Boolean.TRUE;
                        }
                        int bit = (kc == 19) ? 0x0001 : (kc == 20) ? 0x0002 : (kc == 21) ? 0x0004 : (kc == 22) ? 0x0008 : 0;
                        if (bit != 0) {
                            int act = ev.getAction();
                            int slot = slotDe(ev);
                            if (act == 0) {
                                if (ev.getRepeatCount() == 0) LogArquivo.anexa("D-pad tecla " + kc + " slot " + slot);
                                dpadKey[slot] |= bit;
                            } else if (act == 1) dpadKey[slot] &= ~bit;
                            enviaDpad(slot);
                            return Boolean.TRUE;
                        }
                    } else if ("dispatchGenericMotionEvent".equals(n) && args != null && args.length == 1 && args[0] instanceof android.view.MotionEvent) {
                        android.view.MotionEvent ev = (android.view.MotionEvent) args[0];
                        if ((ev.getSource() & android.view.InputDevice.SOURCE_JOYSTICK) != 0) {
                            float hx = ev.getAxisValue(android.view.MotionEvent.AXIS_HAT_X);
                            float hy = ev.getAxisValue(android.view.MotionEvent.AXIS_HAT_Y);
                            int hb = 0;
                            if (hx < -0.5f) hb |= 0x0004; else if (hx > 0.5f) hb |= 0x0008;
                            if (hy < -0.5f) hb |= 0x0001; else if (hy > 0.5f) hb |= 0x0002;
                            int slot = slotDe(ev);
                            if (hb != dpadHat[slot]) {
                                dpadHat[slot] = hb;
                                if (hb != 0) LogArquivo.anexa("D-pad hat " + hb + " slot " + slot);
                                enviaDpad(slot);
                            }
                        }
                    }
                    if ("onWindowFocusChanged".equals(n) && args != null && Boolean.FALSE.equals(args[0])) {
                        for (int i = 0; i < 4; i++) {
                            boolean tinha = (dpadKey[i] | dpadHat[i]) != 0;
                            dpadKey[i] = dpadHat[i] = 0;
                            if (tinha || i == 0) enviaDpad(i);
                        }
                    }
                    try { return m.invoke(orig, args); }
                    catch (java.lang.reflect.InvocationTargetException ite) { throw ite.getCause(); }
                }
            }
        );
        w.setCallback(proxy);
    }

    private static void desligaExitOnPause(Activity a) {
        try {
            java.lang.reflect.Method m = a.getClass().getMethod("setExitOnPause", boolean.class);
            m.invoke(null, Boolean.FALSE);
        } catch (Throwable t) {
            LogArquivo.anexa("setExitOnPause err: " + t);
        }
    }

    private static Activity jogoAtivo;
    private static boolean somPausado;
    private static void somJogo(Activity a, String met) {
        boolean pausar = "nativeOnSndPause".equals(met);
        try {
            MedidorFps.setDormir(pausar && AjustesMGS3.sleepBg(a));
        } catch (Throwable t) {
            LogArquivo.anexa("BG setDormir err: " + t);
        }
        try {
            MedidorFps.slesMute(pausar);
        } catch (Throwable t) {
            LogArquivo.anexa("SND slesMute err: " + t);
        }
        try {
            java.lang.reflect.Method m = a.getClass().getMethod(met);
            m.invoke(null);
        } catch (Throwable t) {
            LogArquivo.anexa("SND " + met + " err: " + t);
        }
    }
    private static Activity surfAct;
    private static boolean surfRecriar;
    private static void instalaSurfaceCallback(final Activity a) {
        if (surfAct == a) return;
        View v = acharSurface(a.getWindow().getDecorView());
        if (!(v instanceof SurfaceView)) return;
        surfAct = a;
        surfRecriar = false;
        ((SurfaceView) v).getHolder().addCallback(new android.view.SurfaceHolder.Callback() {
            @Override public void surfaceCreated(android.view.SurfaceHolder holder) {
                if (!surfRecriar) return;
                surfRecriar = false;
                try {
                    java.lang.reflect.Method m = a.getClass().getMethod("nativeGfxSetSurface", Surface.class);
                    m.invoke(null, holder.getSurface());
                    LogArquivo.anexa("SURF: recreated -> nativeGfxSetSurface ok");
                } catch (Throwable t) {
                    LogArquivo.anexa("SURF: recreated err: " + t);
                }
            }
            @Override public void surfaceChanged(android.view.SurfaceHolder holder, int format, int width, int height) { }
            @Override public void surfaceDestroyed(android.view.SurfaceHolder holder) {
                surfRecriar = true;
                LogArquivo.anexa("SURF: destroyed");
            }
        });
        LogArquivo.anexa("SURF: callback installed");
    }

    private static void registra(Application app) {
        if (registrado) return;
        registrado = true;
        LogArquivo.inicia(app);
        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityCreated(Activity a, Bundle b) {
                telaCheia(a);
                String n = a.getClass().getName();
                if (JOGO.equals(n) || SPLASH.equals(n)) {
                    a.setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);
                }
                if (JOGO.equals(n)) { jogoAtivo = a; desligaExitOnPause(a); }
            }
            @Override public void onActivityStarted(Activity a) { if (JOGO.equals(a.getClass().getName())) desligaExitOnPause(a); }
            @Override public void onActivityResumed(final Activity a) {
                final String nome = a.getClass().getName();
                if (JOGO.equals(nome)) { desligaExitOnPause(a); if (somPausado) { somPausado = false; somJogo(a, "nativeOnSndResume"); } }
                final View d = a.getWindow().getDecorView();
                imersivo(d);
                d.setOnSystemUiVisibilityChangeListener(new View.OnSystemUiVisibilityChangeListener() {
                    @Override public void onSystemUiVisibilityChange(int v) {
                        if ((v & View.SYSTEM_UI_FLAG_FULLSCREEN) == 0) imersivo(d);
                    }
                });
                /* o onResume da propria tela ainda vai montar o conteudo: depois dele */
                d.post(new Runnable() { @Override public void run() {
                    if (SPLASH.equals(nome)) centralizaVideo(a);
                    if (JOGO.equals(nome)) { desligaExitOnPause(a); a.setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC); poeControles(a); instalaDpad(a); instalaSurfaceCallback(a); taxaDaTela(a); MedidorFps.poe(a); }
                    imersivo(d);
                } });
            }
            @Override public void onActivityPaused(Activity a) {
                if (JOGO.equals(a.getClass().getName())) { ControleMGS3.solta(); if (!somPausado) { somPausado = true; somJogo(a, "nativeOnSndPause"); } }
            }
            @Override public void onActivityStopped(Activity a) { if (JOGO.equals(a.getClass().getName())) desligaExitOnPause(a); }
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
            @Override public void onActivityDestroyed(Activity a) {
                if (sobreposto != null && sobreposto.getContext() == a) sobreposto = null;
                if (jogoAtivo == a) { jogoAtivo = null; somPausado = false; try { MedidorFps.setDormir(false); } catch (Throwable ignore) { } }
                if (surfAct == a) { surfAct = null; surfRecriar = false; }
            }
        });
    }

    // --------------------------------------------------------- tela de entrada

    private FrameLayout raiz;
    private float dens;

    private int dp(float v) { return (int) (v * dens + 0.5f); }

    private Button botao(String txt, boolean principal) {
        Button b = new Button(this);
        b.setText(txt);
        b.setAllCaps(true);
        b.setTextColor(principal ? 0xFF06110B : 0xFFE8EFEB);
        b.setTextSize(principal ? 18 : 15);
        b.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        b.setLetterSpacing(0.12f);
        b.setStateListAnimator(null);
        android.graphics.drawable.StateListDrawable st = new android.graphics.drawable.StateListDrawable();
        st.addState(new int[] { android.R.attr.state_pressed }, TelaAjustes.caixa(principal ? 0xFF5FB883 : 0xFF1C2A24, TelaAjustes.VERDE, 8, dens));
        st.addState(new int[] { android.R.attr.state_focused }, TelaAjustes.caixa(principal ? TelaAjustes.VERDE : 0xFF1C2A24, 0xFFFFFFFF, 8, dens));
        st.addState(new int[] {}, TelaAjustes.caixa(principal ? TelaAjustes.VERDE : 0xC0070B09, principal ? 0 : 0xFF3A4A42, 8, dens));
        b.setBackground(st);
        b.setPadding(dp(30), dp(12), dp(30), dp(12));
        b.setMinWidth(dp(150));
        return b;
    }

    static void aplicaOrientacao(Activity a) {
        a.setRequestedOrientation(AjustesMGS3.vertical(a) ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
    }

    @Override
    protected void onCreate(Bundle b) {
        registra(getApplication());
        super.onCreate(b);
        if (jogoAtivo != null && !jogoAtivo.isFinishing() && !jogoAtivo.isDestroyed()) {
            LogArquivo.anexa("LAUNCHER: jogoAtivo alive -> resuming MainActivity");
            Intent it = new Intent(this, jogoAtivo.getClass());
            it.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(it);
            finish();
            return;
        }
                aplicaOrientacao(this);
telaCheia(this);
        dens = getResources().getDisplayMetrics().density;
        AjustesMGS3.gravaNativo(this);
        montaMenu();
    }

    private void montaMenu() {
        noMenu = true;
        aplicaOrientacao(this);
        if (false) {
            setContentView(TelaAjustes.montaVertical(this,
                    new Runnable() { @Override public void run() { jogar(); } },
                    new Runnable() { @Override public void run() { abreEditor(); } }));
            return;
        }
        if (AjustesMGS3.estiloLauncher(this) == AjustesMGS3.ESTILO_X360) { montaMenuX360(); return; }
        montaMenuHorizontal();
    }

    // ------------------------------------------- menu no estilo Xbox 360

    /** Menu no estilo da tela de titulo do MGS3 HD do Xbox 360 (ver PainelX360). Escolhido em
     *  Settings > LAUNCHER > Launcher Style. Nao usa a tela inicial "toque para comecar". */
    private void montaMenuX360() {
        mostrarInicio = false;
        aoEntrar = null;
        raiz = new FrameLayout(this);
        raiz.setBackgroundColor(0xFFE5E3E6);

        String sub = SaveMissionReader.ler(this);
        if (sub == null) sub = "";
        sub = sub.startsWith("Virtuous Mission\nOperation") ? sub.replace("\n", " and ") : sub.replace("\n", ": ");
        String status = "Ver. " + versaoApp() + "   \u2022   "
                + (ExtratorObb.pronto(this) ? Textos.t("Dados do jogo: pronto") : Textos.t("Dados do jogo: extrair na primeira vez"));

        PainelX360 painel = new PainelX360(this,
                bitmap("launcher/x360/padrao.webp", 1), bitmap("launcher/x360/arte.webp", 1), bitmap("launcher/x360/logo.png", 1),
                fonte("FiraSans-SemiBold.ttf", Typeface.DEFAULT_BOLD), sub, status,
                new PainelX360.Acoes() {
                    @Override public void jogar() { ArranqueTelaCheiaMGS3HD.this.jogar(); }
                    @Override public void ajustes() { abreAjustes(); }
                    @Override public void mods() { abreMods(); }
                    @Override public void saves() { abreSaves(); }
                });
        raiz.addView(painel, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(raiz);
        painel.setAlpha(0f);
        painel.animate().alpha(1f).setDuration(350).start();
        painel.requestFocus();
    }

    // ------------------------------------------- menu horizontal (estilo do jogo)

    private static final int VERDE_JOGO = 0xFF7A9E3A, VERDE_JOGO_ESC = 0xFF58762A, TINTA = 0xFF0A0A0A;

    private GradientDrawable quadrado(int cor, int borda) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(cor);
        if (borda != 0) g.setStroke(dp(2), borda);
        return g;
    }

    /** Aplica o visual de item da lista do jogo: 'marcado' = verde cheio (JOGAR, ou o item
     *  escolhido na galeria); os outros brancos com borda preta, verdes quando recebem o foco. */
    private void estiloItem(Button b, boolean marcado) {
        b.setTextColor(new android.content.res.ColorStateList(
                new int[][] { { android.R.attr.state_pressed }, { android.R.attr.state_focused }, {} },
                new int[] { Color.WHITE, Color.WHITE, marcado ? Color.WHITE : TINTA }));
        android.graphics.drawable.StateListDrawable st = new android.graphics.drawable.StateListDrawable();
        st.addState(new int[] { android.R.attr.state_pressed }, quadrado(VERDE_JOGO_ESC, TINTA));
        st.addState(new int[] { android.R.attr.state_focused }, quadrado(VERDE_JOGO, TINTA));
        st.addState(new int[] {}, marcado ? quadrado(VERDE_JOGO, 0) : quadrado(Color.WHITE, TINTA));
        b.setBackground(st);
    }

    private Button botaoItem(String txt, boolean principal) {
        Button b = new Button(this);
        b.setText(txt);
        b.setAllCaps(false);
        b.setTextSize(principal ? 17 : 15);
        b.setTypeface(fonte("FiraSans-Regular.ttf", Typeface.create("sans-serif-medium", Typeface.NORMAL)));
        b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        b.setStateListAnimator(null);
        b.setMinWidth(0); b.setMinimumWidth(0);
        b.setMinHeight(0); b.setMinimumHeight(0);
        b.setPadding(dp(14), dp(principal ? 8 : 6), dp(10), dp(principal ? 8 : 6));
        estiloItem(b, principal);
        // small press-in / spring-back, like a mobile game button (does not eat the click)
        b.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, android.view.MotionEvent ev) {
                int a = ev.getActionMasked();
                if (a == android.view.MotionEvent.ACTION_DOWN) {
                    v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(90).start();
                } else if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL) {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(240)
                            .setInterpolator(new android.view.animation.OvershootInterpolator(3f)).start();
                }
                return false;
            }
        });
        return b;
    }

    private android.graphics.Bitmap bitmap(String asset, int amostra) {
        try {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inSampleSize = amostra;
            java.io.InputStream in = getAssets().open(asset);
            android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeStream(in, null, o);
            in.close();
            return bm;
        } catch (Exception e) { return null; }
    }

    private Typeface fonte(String arquivo, Typeface reserva) {
        try { return Typeface.createFromAsset(getAssets(), "fonts/" + arquivo); }
        catch (Exception e) { LogArquivo.anexa("fonte " + arquivo + " nao carregou: " + e); return reserva; }
    }

    /** sorteia uma das artes assets/launcher/art*.jpg (null se nao houver) */
    private android.graphics.Bitmap sorteiaArte() {
        try {
            String[] todos = getAssets().list("launcher");
            java.util.List<String> artes = new java.util.ArrayList<>();
            if (todos != null) for (String n : todos) if (n.startsWith("art") && n.endsWith(".jpg")) artes.add(n);
            if (!artes.isEmpty()) return bitmap("launcher/" + artes.get(new java.util.Random().nextInt(artes.size())), 1);
        } catch (Exception ignored) { }
        return null;
    }

    /** poe a arte sorteada; sem ela, cai na arte de abertura (esmaecida) */
    private boolean poeArte(ImageView iv, android.graphics.Bitmap bm) {
        if (bm != null) { iv.setImageBitmap(bm); return true; }
        if (TelaAjustes.aplicaSplashRandom(this, iv, false)) { iv.setAlpha(0.25f); return true; }
        return false;
    }

    private String versaoApp() {
        try {
            String v = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            return v == null ? "" : v;
        } catch (Exception e) { return ""; }
    }

    /** O "3" grande e apagado atras do cabecalho e do resumo, como no menu do jogo. Desenhado
     *  pelo tamanho da propria view, entao nao muda a altura do cabecalho. */
    private static class NumeroFundo extends View {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Rect r = new android.graphics.Rect();

        NumeroFundo(Context c, Typeface tf) { super(c); p.setTypeface(tf); p.setColor(0x26000000); }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            int w = MeasureSpec.getSize(wSpec);
            int h = MeasureSpec.getMode(hSpec) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(hSpec) : 0;
            setMeasuredDimension(w, h);
        }

        @Override
        protected void onDraw(android.graphics.Canvas c) {
            float W = getWidth(), H = getHeight();
            if (W <= 0 || H <= 0) return;
            p.setTextSize(H);
            p.getTextBounds("3", 0, 1, r);
            float alvo = Math.min(H * 0.95f, W * 0.95f * r.height() / Math.max(1, r.width()));
            p.setTextSize(H * alvo / Math.max(1, r.height()));
            p.getTextBounds("3", 0, 1, r);
            float x = W - r.width() - r.left - W * 0.02f;
            float y = (H - r.height()) / 2f - r.top;
            c.drawText("3", x, y, p);
        }
    }

    /** Texto girado 90 graus (lido de cima para baixo) e centrado: o "toque para comecar" da faixa verde. */
    private static class TextoVertical extends View {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private String texto = "";

        TextoVertical(Context c, Typeface tf) { super(c); p.setTypeface(tf); p.setColor(TINTA); }

        void defineTexto(String t, float tamPx, float espaco) {
            texto = t; p.setTextSize(tamPx); p.setLetterSpacing(espaco); invalidate();
        }

        @Override
        protected void onDraw(android.graphics.Canvas c) {
            float W = getWidth(), H = getHeight();
            if (texto.length() == 0 || W <= 0) return;
            float len = p.measureText(texto);
            c.save();
            c.translate(W, 0);
            c.rotate(90);
            c.drawText(texto, (H - len) / 2f, W / 2f + p.getTextSize() * 0.36f, p);
            c.restore();
        }
    }

    /** enquanto a tela inicial esta no ar: qualquer botao (ou toque) entra no menu */
    private Runnable aoEntrar;
    private boolean mostrarInicio = true;

    @Override
    public boolean onKeyDown(int keyCode, android.view.KeyEvent ev) {
        if (aoEntrar != null && keyCode != android.view.KeyEvent.KEYCODE_BACK
                && keyCode != android.view.KeyEvent.KEYCODE_VOLUME_UP && keyCode != android.view.KeyEvent.KEYCODE_VOLUME_DOWN) {
            aoEntrar.run();
            return true;
        }
        return super.onKeyDown(keyCode, ev);
    }

    /**
     * Tela inicial, como a do jogo: arte do Snake, titulo vertical a direita e a faixa verde
     * piscando "toque para comecar". Ao tocar, a faixa some, o titulo desliza para a esquerda
     * (ate onde fica no menu), a arte se dissolve e a lista entra pela direita.
     */
    private void poeInicio(android.graphics.Bitmap bmArte, android.graphics.Bitmap bmLogo,
                           final ImageView logoMenu, final View[] entrando) {
        final FrameLayout ini = new FrameLayout(this);
        ini.setClickable(true);
        final View fundo = new View(this);
        fundo.setBackgroundColor(Color.WHITE);
        ini.addView(fundo, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final ImageView arteIni = new ImageView(this);
        arteIni.setScaleType(ImageView.ScaleType.FIT_CENTER);
        poeArte(arteIni, bmArte);
        FrameLayout.LayoutParams lpa = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START);
        lpa.rightMargin = dp(150);
        ini.addView(arteIni, lpa);

        final View faixa = new View(this);
        faixa.setBackgroundColor(VERDE_JOGO);
        FrameLayout.LayoutParams lpf = new FrameLayout.LayoutParams(dp(20), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END);
        lpf.rightMargin = dp(14 + 96 + 10);
        ini.addView(faixa, lpf);
        final TextoVertical dica = new TextoVertical(this, fonte("FiraSans-SemiBold.ttf", Typeface.DEFAULT_BOLD));
        dica.defineTexto(Textos.t("Toque para começar").toUpperCase(java.util.Locale.getDefault()), dp(9), 0.3f);
        FrameLayout.LayoutParams lpd = new FrameLayout.LayoutParams(dp(20), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END);
        lpd.rightMargin = dp(14 + 96 + 10);
        ini.addView(dica, lpd);
        final android.animation.ObjectAnimator pulso = android.animation.ObjectAnimator.ofFloat(dica, "alpha", 1f, 0.3f);
        pulso.setDuration(900);
        pulso.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        pulso.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        pulso.start();

        final ImageView logoIni = new ImageView(this);
        logoIni.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logoIni.setPadding(dp(8), dp(8), dp(8), dp(8));
        if (bmLogo != null) logoIni.setImageBitmap(bmLogo);
        FrameLayout.LayoutParams lpl = new FrameLayout.LayoutParams(dp(96), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END);
        lpl.rightMargin = dp(14);
        ini.addView(logoIni, lpl);

        TextView rodape = new TextView(this);
        rodape.setText("Ver. " + versaoApp());
        rodape.setTextColor(0xFF222222);
        rodape.setTextSize(10);
        rodape.setBackgroundColor(0xB3FFFFFF);
        rodape.setPadding(dp(6), dp(2), dp(6), dp(2));
        FrameLayout.LayoutParams lpr = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
        lpr.leftMargin = dp(14);
        lpr.bottomMargin = dp(10);
        ini.addView(rodape, lpr);

        raiz.addView(ini, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        logoMenu.setAlpha(0f);
        for (View v : entrando) v.setAlpha(0f);

        final Runnable entrar = new Runnable() {
            private boolean feito;
            @Override public void run() {
                if (feito) return;
                feito = true;
                aoEntrar = null;
                pulso.cancel();
                int dist = logoIni.getLeft();
                faixa.animate().translationX(dp(60)).alpha(0f).setDuration(260).start();
                dica.animate().translationX(dp(60)).alpha(0f).setDuration(260).start();
                arteIni.animate().alpha(0f).setDuration(600).start();
                fundo.animate().alpha(0f).setStartDelay(150).setDuration(550).start();
                logoIni.animate().translationX(-dist).setDuration(650)
                        .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
                for (int i = 0; i < entrando.length; i++) {
                    entrando[i].setTranslationX(dp(48));
                    android.view.ViewPropertyAnimator an = entrando[i].animate().alpha(1f).translationX(0f)
                            .setStartDelay(250).setDuration(500);
                    if (i == entrando.length - 1) {
                        an.withEndAction(new Runnable() { @Override public void run() {
                            logoMenu.setAlpha(1f);
                            ViewGroup pai = (ViewGroup) ini.getParent();
                            if (pai != null) pai.removeView(ini);
                        } });
                    }
                    an.start();
                }
            }
        };
        aoEntrar = entrar;
        ini.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { entrar.run(); } });
    }

    /**
     * Menu inicial no celular deitado, no visual do menu do proprio jogo: fundo branco, arte a
     * esquerda com o titulo vertical e, a direita, o cabecalho (1964), o resumo da historia e a
     * lista (JOGAR em verde, Ajustes, Controles na tela, Galeria). Na primeira vez que o app
     * abre, uma tela inicial ("toque para comecar") vem antes e anima ate este menu.
     */
    private void montaMenuHorizontal() {
        final boolean comInicio = mostrarInicio;
        mostrarInicio = false;
        raiz = new FrameLayout(this);
        raiz.setBackgroundColor(Color.WHITE);

        LinearLayout linha = new LinearLayout(this);
        linha.setOrientation(LinearLayout.HORIZONTAL);
        raiz.addView(linha, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---- esquerda: arte + titulo vertical (assets/launcher/logo_vertical.png)
        FrameLayout esq = new FrameLayout(this);
        linha.addView(esq, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 58f));
        android.graphics.Bitmap bmArte = sorteiaArte();
        final ImageView arte = new ImageView(this);
        arte.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (poeArte(arte, bmArte)) {
            FrameLayout.LayoutParams lpa = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            lpa.leftMargin = dp(96);
            esq.addView(arte, lpa);
            arte.animate().scaleX(1.05f).scaleY(1.05f).setDuration(24000)
                    .setInterpolator(new android.view.animation.LinearInterpolator()).start();
        }
        final ImageView logo = new ImageView(this);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setPadding(dp(8), dp(8), dp(8), dp(8));
        android.graphics.Bitmap lg = bitmap("launcher/logo_vertical.png", 1);
        if (lg != null) logo.setImageBitmap(lg);
        esq.addView(logo, new FrameLayout.LayoutParams(dp(96), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START));

        // ---- filete vertical
        View reta = new View(this);
        reta.setBackgroundColor(TINTA);
        linha.addView(reta, new LinearLayout.LayoutParams(dp(2), ViewGroup.LayoutParams.MATCH_PARENT));

        // ---- direita: cabecalho + resumo + lista (numa rolagem, para telas baixas)
        android.widget.ScrollView rolagem = new android.widget.ScrollView(this);
        rolagem.setFillViewport(true);
        rolagem.setVerticalScrollBarEnabled(false);
        linha.addView(rolagem, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 42f));
        final LinearLayout dir = new LinearLayout(this);
        dir.setOrientation(LinearLayout.VERTICAL);
        dir.setGravity(Gravity.CENTER_VERTICAL);
        dir.setPadding(dp(14), dp(6), dp(22), dp(6));
        rolagem.addView(dir, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // cabecalho: um "3" grande e apagado ao fundo; por cima o ano, o subtitulo e o resumo.
        // Tres fontes de proposito diferentes: Anton (ano), Roboto Condensed negrito do sistema
        // (subtitulo) e Fira Sans Regular (resumo e lista).
        FrameLayout cabeca = new FrameLayout(this);
        cabeca.addView(new NumeroFundo(this, fonte("Anton-Regular.ttf", Typeface.create("sans-serif-black", Typeface.NORMAL))),
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout cab = new LinearLayout(this);
        cab.setOrientation(LinearLayout.VERTICAL);
        cabeca.addView(cab, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        dir.addView(cabeca, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView ano = new TextView(this);
        ano.setText("1964");
        ano.setTextColor(TINTA);
        ano.setTextSize(38);
        ano.setTypeface(fonte("Anton-Regular.ttf", Typeface.create("sans-serif-black", Typeface.NORMAL)));
        ano.setLetterSpacing(0.0f);
        ano.setIncludeFontPadding(false);
        cab.addView(ano);
        TextView sub = new TextView(this);
        sub.setText(SaveMissionReader.ler(this));
        sub.setTextColor(TINTA);
        sub.setTextSize(13);
        sub.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        sub.setLetterSpacing(0.02f);
        cab.addView(sub);

        View linhaCab = new View(this);
        linhaCab.setBackgroundColor(TINTA);
        LinearLayout.LayoutParams lph = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        lph.topMargin = dp(4);
        cab.addView(linhaCab, lph);

        TextView resumo = new TextView(this);
        resumo.setText("The beginning of the epic saga: Naked Snake's Virtuous Mission and Operation Snake Eater, where camouflage and survival forge Big Boss.");
        resumo.setTextColor(0xFF2E322C);
        resumo.setTextSize(10.5f);
        resumo.setTypeface(fonte("FiraSans-Regular.ttf", Typeface.DEFAULT));
        resumo.setLineSpacing(0f, 1.05f);
        resumo.setPadding(0, dp(4), 0, dp(5));
        cab.addView(resumo);

        View separa = new View(this);
        separa.setBackgroundColor(TINTA);
        LinearLayout.LayoutParams lps = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        lps.bottomMargin = dp(5);
        dir.addView(separa, lps);

        final Button jogar = botaoItem("Play", true);
        Button ajustes = botaoItem("Settings", false);
        Button controles = botaoItem("Mods & Localization", false);
        Button galeria = botaoItem("Save Files", false);
        LinearLayout.LayoutParams lpi = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpi.bottomMargin = dp(4);
        dir.addView(jogar, lpi);
        dir.addView(ajustes, lpi);
        dir.addView(controles, lpi);
        dir.addView(galeria, lpi);

        boolean pronto = ExtratorObb.pronto(this);
        LinearLayout situacao = new LinearLayout(this);
        situacao.setGravity(Gravity.CENTER_VERTICAL);
        situacao.setPadding(0, dp(3), 0, 0);
        View ponto = new View(this);
        GradientDrawable bola = new GradientDrawable();
        bola.setShape(GradientDrawable.OVAL);
        bola.setColor(pronto ? VERDE_JOGO : 0xFFD99A1E);
        ponto.setBackground(bola);
        LinearLayout.LayoutParams lpp = new LinearLayout.LayoutParams(dp(7), dp(7));
        lpp.rightMargin = dp(7);
        situacao.addView(ponto, lpp);
        TextView est = new TextView(this);
        est.setText(pronto ? Textos.t("Dados do jogo: pronto") : Textos.t("Dados do jogo: extrair na primeira vez"));
        est.setTextColor(0xFF4A4F46);
        est.setTextSize(11);
        situacao.addView(est);
        if (pronto) {
            TextView ver = new TextView(this);
            ver.setText(Textos.t("Conferir dados do jogo"));
            ver.setTextColor(VERDE_JOGO_ESC);
            ver.setTextSize(11);
            ver.setTypeface(Typeface.DEFAULT_BOLD);
            ver.setPaintFlags(ver.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
            ver.setPadding(dp(14), dp(8), dp(4), dp(8));
            ver.setClickable(true);
            ver.setFocusable(true);
            ver.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { conferirDados(); } });
            situacao.addView(ver);
        }
        dir.addView(situacao);

        if (comInicio) {
            poeInicio(bmArte, lg, logo, new View[] { reta, rolagem });
        } else {
            cascata(dir, 80, true);
        }

        setContentView(raiz);
        jogar.requestFocus();

        jogar.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { jogar(); } });
        ajustes.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { abreAjustes(); } });
        controles.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { abreMods(); } });
        galeria.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { abreSaves(); } });
    }


    // ------------------------------------------------- animacoes das telas

    /** Opens a page like the title screen does: it fades in, then its rows rise in one after another.
     *  Nothing slides the whole page, so no window background shows at the edge. */
    private void telaAnim(View tela, ViewGroup... grupos) {
        setContentView(tela);
        tela.setAlpha(0f);
        tela.animate().alpha(1f).setDuration(240)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.5f)).start();
        for (ViewGroup g : grupos) cascata(g, 70, false);
    }

    /** Children fade in one after another (rising, or sliding in from the right when 'lateral'). */
    private void cascata(ViewGroup g, int atraso, boolean lateral) {
        if (g == null) return;
        int n = Math.min(g.getChildCount(), 12);
        for (int i = 0; i < n; i++) {
            View c = g.getChildAt(i);
            if (c instanceof android.widget.ScrollView) continue; // its rows get their own cascade
            c.setAlpha(0f);
            if (lateral) c.setTranslationX(dp(30)); else c.setTranslationY(dp(14));
            c.animate().alpha(1f).translationX(0f).translationY(0f)
                    .setStartDelay(atraso + i * 45L).setDuration(280)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
        }
    }

    /** Smooth expand/collapse (fade + resize) for a section or drop-down inside 'pai'. */
    private void animaLayout(ViewGroup pai) {
        android.transition.AutoTransition t = new android.transition.AutoTransition();
        t.setDuration(240);
        t.setInterpolator(new android.view.animation.DecelerateInterpolator(1.5f));
        android.transition.TransitionManager.beginDelayedTransition(pai, t);
    }

    private LinearLayout novaTelaBranca(String titulo, String sub) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setBackgroundColor(0xFFFFFFFF);
        r.setPadding(dp(26), dp(20), dp(26), dp(18));
        TextView tv = new TextView(this);
        tv.setText(titulo); tv.setTextColor(TINTA); tv.setTextSize(26);
        tv.setTypeface(fonte("Anton-Regular.ttf", Typeface.DEFAULT_BOLD));
        r.addView(tv);
        TextView s = new TextView(this);
        s.setText(sub); s.setTextColor(0xFF4A4F46); s.setTextSize(12);
        s.setPadding(0, dp(2), 0, dp(10)); r.addView(s);
        View sep = new View(this); sep.setBackgroundColor(TINTA);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        lp.bottomMargin = dp(12); r.addView(sep, lp);
        return r;
    }
    private void abreMods() {
        noMenu = false;
        final ArranqueTelaCheiaMGS3HD self = this;
        final java.io.File locPack = GerenciadorLoc.getInstalledPackDir(this);
        final boolean locOn = GerenciadorLoc.isEnabled(this);
        String sub = locPack == null
            ? "Localization: English (Original)"
            : ("Localization: " + GerenciadorLoc.getPackDisplayName(locPack) + (locOn ? " [ON]" : " [OFF]"));
        LinearLayout r = novaTelaBranca("MODS & LOCALIZATION", sub);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        TextView h1 = new TextView(this); h1.setText("MODS — Supported gameplay & asset mods"); h1.setTextColor(TINTA); h1.setTextSize(13); r.addView(h1);
        Button b1 = botaoItem("IMPORT ZIP", false);
        b1.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { GerenciadorMods.pedirImportZip(self); } });
        r.addView(b1, lp);
        Button b1m = botaoItem("MANAGE MODS", false);
        b1m.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { GerenciadorMods.abreGerenciadorMods(self); } });
        r.addView(b1m, lp);
        TextView h2 = new TextView(this); h2.setText("LOCALIZATION — Replaces English (1 pack max)"); h2.setTextColor(TINTA); h2.setTextSize(13); h2.setPadding(0, dp(6), 0, 0); r.addView(h2);
        if (locPack == null) {
            Button b2 = botaoItem("IMPORT LANGUAGE PACK (ZIP)", false);
            b2.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { GerenciadorLoc.pedirImportZip(self); } });
            r.addView(b2, lp);
        } else {
            TextView info = new TextView(this);
            info.setText("Installed: " + GerenciadorLoc.getPackDisplayName(locPack));
            info.setTextColor(0xFF4A4F46); info.setTextSize(12);
            info.setPadding(0, dp(2), 0, dp(4));
            r.addView(info);
            Button btToggle = botaoItem(locOn ? "DISABLE LOCALIZATION" : "ENABLE LOCALIZATION", locOn);
            btToggle.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
                GerenciadorLoc.setEnabled(self, !locOn);
                android.widget.Toast.makeText(self, !locOn ? "Localization enabled. Restart game to apply." : "Localization disabled (English restored).", android.widget.Toast.LENGTH_SHORT).show();
                abreMods();
            } });
            r.addView(btToggle, lp);
            Button btDel = botaoItem("REMOVE PACK", false);
            btDel.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
                new android.app.AlertDialog.Builder(self)
                    .setTitle("Remove Localization Pack?")
                    .setMessage("Delete " + GerenciadorLoc.getPackDisplayName(locPack) + " and restore original English?")
                    .setPositiveButton("Remove", new android.content.DialogInterface.OnClickListener() { @Override public void onClick(android.content.DialogInterface d, int w) {
                        GerenciadorLoc.deleteInstalled(self);
                        android.widget.Toast.makeText(self, "Localization pack removed.", android.widget.Toast.LENGTH_SHORT).show();
                        abreMods();
                    } })
                    .setNegativeButton("Cancel", null)
                    .show();
            } });
            r.addView(btDel, lp);
        }
        r.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));
        Button back = botaoItem("Back", true);
        back.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { montaMenu(); } });
        r.addView(back);
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.setFillViewport(true);
        sv.setBackgroundColor(0xFFFFFFFF);
        sv.addView(r);
        telaAnim(sv, r); imersivo(getWindow().getDecorView());
    }
    private void abreSaves() {
        noMenu = false;
        LinearLayout r = novaTelaBranca("SAVE FILES", "Manage your MGS3 save data.");
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        final java.io.File d = new java.io.File(getExternalFilesDir(null), "saveData/Documents/mgs3_savedata");
        Button bi = botaoItem("Import Save", false), be = botaoItem("Export Save", false), bm = botaoItem("Manage Save", false);
        r.addView(bi, lp); r.addView(be, lp); r.addView(bm, lp);
        bi.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            try {
                android.content.Intent it = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT);
                it.addCategory(android.content.Intent.CATEGORY_OPENABLE);
                it.setType("*/*");
                it.putExtra(android.content.Intent.EXTRA_ALLOW_MULTIPLE, true);
                startActivityForResult(it, TelaAjustes.PEDIDO_IMPORT_SAVE);
            } catch (Exception e) { android.widget.Toast.makeText(ArranqueTelaCheiaMGS3HD.this, "File picker unavailable.", android.widget.Toast.LENGTH_SHORT).show(); }
        } });
        be.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            try {
                android.content.Intent it = new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT);
                it.addCategory(android.content.Intent.CATEGORY_OPENABLE);
                it.setType("application/zip");
                it.putExtra(android.content.Intent.EXTRA_TITLE, "mgs3_saves_backup.zip");
                startActivityForResult(it, TelaAjustes.PEDIDO_EXPORT_SAVE);
            } catch (Exception e) { android.widget.Toast.makeText(ArranqueTelaCheiaMGS3HD.this, "File picker unavailable.", android.widget.Toast.LENGTH_SHORT).show(); }
        } });
        bm.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            java.io.File[] fs = d.exists() ? d.listFiles() : null;
            if (fs == null || fs.length == 0) { android.widget.Toast.makeText(ArranqueTelaCheiaMGS3HD.this, "No save files found.", android.widget.Toast.LENGTH_SHORT).show(); return; }
            String[] ns = new String[fs.length]; for (int i = 0; i < fs.length; i++) ns[i] = fs[i].getName();
            new android.app.AlertDialog.Builder(ArranqueTelaCheiaMGS3HD.this).setTitle("Save Files").setItems(ns, null).setNegativeButton("Close", null).show();
        } });
        r.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));
        Button back = botaoItem("Back", true);
        back.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { montaMenu(); } });
        r.addView(back); telaAnim(r, r); imersivo(getWindow().getDecorView());
    }

    /**
     * O PreferencesManager da Forge faz getExternalFilesDir(null), getExternalCacheDir() e
     * getObbDir() .getAbsolutePath() sem conferir null: no Snapdragon 7+ Gen 2 o cache veio null
     * e o MainActivity caiu com NullPointerException. O Android as vezes so cria a pasta na
     * segunda chamada; se continuar null, e pasta de outro dono (copiada pelo PC/adb ou de uma
     * instalacao anterior) e so apagar resolve. Devolve o nome da pasta que falta, ou null.
     */
    private String pastaQueFalta() {
        for (int t = 0; t < 5; t++) {
            String falta = getExternalFilesDir(null) == null ? "files"
                    : getExternalCacheDir() == null ? "cache" : getObbDir() == null ? "obb" : null;
            if (falta == null) return null;
            LogArquivo.anexa("pasta do app indisponivel: " + falta + " (tentativa " + (t + 1) + ")");
            if (t == 4) return falta;
            try { Thread.sleep(200); } catch (InterruptedException e) { return falta; }
        }
        return null;
    }

    private void jogar() { jogar(false); }

    /** Jogar: se os dados ja foram extraidos, abre o jogo direto (so a 1a vez extrai; conferir e pelo botao "Conferir dados do jogo") */
    private void jogar(boolean depoisDePreparar) {
        AjustesMGS3.gravaNativo(this);
        String falta = pastaQueFalta();
        if (falta != null) {
            // so a cache pode ser apagada: files tem o save e os dados extraidos, obb tem as OBBs
            new android.app.AlertDialog.Builder(this)
                    .setMessage("cache".equals(falta)
                            ? Textos.t("O Android não liberou a pasta de cache do jogo. Apague só a pasta Android/data/jp.konami.mgs3hd.shield/cache pelo gerenciador de arquivos (o save e os dados ficam em files), reinicie o celular e abra o jogo de novo.")
                            : Textos.f("O Android não liberou a pasta \"%s\" do jogo. Reinicie o celular e abra o jogo de novo.", falta))
                    .setPositiveButton("OK", null).show();
            return;
        }
        if (!ExtratorObb.pronto(this)) { preparaDados(TelaPreparo.MODO_PRIMEIRA); return; }   // 1a vez: tira os arquivos das OBBs
        Intent i = new Intent();
        i.setClassName(this, SPLASH);
        startActivity(i);
        finish();
    }

    /** botao "Conferir dados do jogo": confere o CRC32 de cada arquivo e refaz o que estiver ruim */
    private void conferirDados() {
        if (!ExtratorObb.temObbs(this)) {
            new android.app.AlertDialog.Builder(this)
                    .setMessage(Textos.t("Para conferir os dados, as OBBs precisam estar em Android/obb/jp.konami.mgs3hd.shield/ (main.15 e patch.6)."))
                    .setPositiveButton("OK", null).show();
            return;
        }
        preparaDados(TelaPreparo.MODO_CONFERIR);
    }

    // ------------------------------------------------- dados do jogo (1a vez / reparo / conferencia)

    /** Tela de preparo (TelaPreparo): extrai o que falta das OBBs para files/ (ExtratorObb) e depois abre o jogo. */
    private void preparaDados(final int modo) {
        noMenu = false;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        final TelaPreparo tela = new TelaPreparo(this, modo);
        setContentView(tela.raiz());
        imersivo(getWindow().getDecorView());

        final Handler h = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() { @Override public void run() {
            final ExtratorObb.Resumo r = new ExtratorObb.Resumo();
            final String erro = ExtratorObb.sincroniza(ArranqueTelaCheiaMGS3HD.this, modo == TelaPreparo.MODO_CONFERIR, r, new ExtratorObb.Andamento() {
                @Override public void andou(final int fase, final long feito, final long total, final int arq, final int totArq, final String atual) {
                    h.post(new Runnable() { @Override public void run() { tela.andamento(fase, feito, total, arq, totArq, atual); } });
                }
            });
            h.post(new Runnable() { @Override public void run() {
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                if (erro != null) {
                    tela.erro(erro,
                            new Runnable() { @Override public void run() { preparaDados(modo); } },
                            new Runnable() { @Override public void run() { montaMenu(); } });
                    return;
                }
                if (modo == TelaPreparo.MODO_PRIMEIRA || (modo == TelaPreparo.MODO_REPARO && r.refeitos == 0)) {
                    tela.parar();
                    jogar(true);
                } else if (modo == TelaPreparo.MODO_REPARO) {
                    tela.concluido(r, Textos.t("Continuar"), new Runnable() { @Override public void run() { jogar(true); } });
                } else {
                    tela.concluido(r, Textos.t("Voltar"), new Runnable() { @Override public void run() { montaMenu(); } });
                }
            } });
        } }, "MGS3 prepara dados").start();
    }

    // ---------------------------------------------------------------- ajustes


    private TextView nota(String t) {
        TextView tv = new TextView(this);
        tv.setText(t);
        tv.setTextColor(0xFFB0B8B4);
        tv.setTextSize(12);
        return tv;
    }


    private boolean noMenu = true;

    private LinearLayout criaSecaoAnim(final LinearLayout pai, String titulo) {
        final LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setStroke(dp(2), TINTA);
        wrap.setBackground(bg);
        LinearLayout.LayoutParams lpw = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpw.bottomMargin = dp(8);
        pai.addView(wrap, lpw);

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.setPadding(dp(12), dp(9), dp(12), dp(9));
        hdr.setBackgroundColor(0xFFF3F4F0);

        final TextView sign = new TextView(this);
        sign.setText("+");
        sign.setTextColor(VERDE_JOGO);
        sign.setTextSize(16);
        sign.setTypeface(Typeface.DEFAULT_BOLD);
        sign.setPadding(0, 0, dp(8), 0);
        hdr.addView(sign);

        TextView tv = new TextView(this);
        tv.setText(titulo);
        tv.setTextColor(TINTA);
        tv.setTextSize(13);
        tv.setTypeface(fonte("Anton-Regular.ttf", Typeface.create("sans-serif-black", Typeface.NORMAL)));
        tv.setLetterSpacing(0.05f);
        hdr.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        wrap.addView(hdr);

        final LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(12), dp(6), dp(12), dp(10));
        body.setVisibility(View.GONE);
        wrap.addView(body);

        hdr.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                animaLayout(pai);
                boolean abrir = body.getVisibility() != View.VISIBLE;
                body.setVisibility(abrir ? View.VISIBLE : View.GONE);
                sign.setText(abrir ? "\u2212" : "+");
                sign.setScaleX(0.4f); sign.setScaleY(0.4f);
                sign.animate().scaleX(1f).scaleY(1f).setDuration(260)
                        .setInterpolator(new android.view.animation.OvershootInterpolator(3f)).start();
            }
        });
        return body;
    }

    private interface IntPick { void pick(int idx); }
    private interface BoolPick { void pick(boolean on); }

    private void addDropLinha(final LinearLayout pai, String label, final String[] opts, int selIdx, final IntPick cb) {
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lpb = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpb.topMargin = dp(4);
        lpb.bottomMargin = dp(4);
        pai.addView(box, lpb);

        final int[] cur = { Math.max(0, Math.min(opts.length - 1, selIdx)) };

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(8), dp(10), dp(8));
        GradientDrawable rbg = new GradientDrawable();
        rbg.setColor(0xFFFAFBF8);
        rbg.setStroke(dp(1), 0xFFBFC4B8);
        row.setBackground(rbg);

        TextView lb = new TextView(this);
        lb.setText(label);
        lb.setTextColor(TINTA);
        lb.setTextSize(12);
        lb.setTypeface(fonte("FiraSans-Regular.ttf", Typeface.DEFAULT_BOLD));
        row.addView(lb, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView val = new TextView(this);
        val.setText(opts[cur[0]] + "  \u25BE");
        val.setTextColor(VERDE_JOGO);
        val.setTextSize(12);
        val.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(val);
        box.addView(row);

        final LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        menu.setVisibility(View.GONE);
        GradientDrawable mbg = new GradientDrawable();
        mbg.setColor(Color.WHITE);
        mbg.setStroke(dp(1), TINTA);
        menu.setBackground(mbg);
        box.addView(menu);

        final TextView[] items = new TextView[opts.length];
        for (int i = 0; i < opts.length; i++) {
            final int idx = i;
            TextView it = new TextView(this);
            it.setText(opts[i]);
            it.setTextSize(12);
            it.setPadding(dp(12), dp(8), dp(12), dp(8));
            it.setTextColor(idx == cur[0] ? Color.WHITE : TINTA);
            it.setBackgroundColor(idx == cur[0] ? VERDE_JOGO : Color.WHITE);
            it.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    cur[0] = idx;
                    val.setText(opts[idx] + "  \u25BE");
                    for (int j = 0; j < items.length; j++) {
                        boolean ativo = (j == idx);
                        items[j].setTextColor(ativo ? Color.WHITE : TINTA);
                        items[j].setBackgroundColor(ativo ? VERDE_JOGO : Color.WHITE);
                    }
                    animaLayout(pai);
                    menu.setVisibility(View.GONE);
                    cb.pick(idx);
                }
            });
            items[i] = it;
            menu.addView(it);
        }

        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                animaLayout(pai);
                boolean abrir = menu.getVisibility() != View.VISIBLE;
                menu.setVisibility(abrir ? View.VISIBLE : View.GONE);
                val.setText(opts[cur[0]] + (abrir ? "  \u25B4" : "  \u25BE"));
            }
        });
    }

    private void addToggleLinha(LinearLayout pai, String label, boolean inicial, final BoolPick cb) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(5), dp(4), dp(5));

        TextView lb = new TextView(this);
        lb.setText(label);
        lb.setTextColor(TINTA);
        lb.setTextSize(12);
        lb.setTypeface(fonte("FiraSans-Regular.ttf", Typeface.DEFAULT));
        row.addView(lb, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        android.widget.Switch sw = new android.widget.Switch(this);
        sw.setChecked(inicial);
        sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean on) { cb.pick(on); }
        });
        row.addView(sw);
        pai.addView(row);
    }

    private void abreAjustes() {
        noMenu = false;
        final ArranqueTelaCheiaMGS3HD self = this;
        LinearLayout tela = novaTelaBranca("SETTINGS", "VIDEO \u2022 CONTROLS \u2022 CHEATS \u2022 LSFG");
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        final LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        sv.addView(r, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        tela.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout secLauncher = criaSecaoAnim(r, "LAUNCHER");
        final String[] estLbls = { "Classic", "Xbox 360" };
        addDropLinha(secLauncher, "Launcher Style", estLbls, AjustesMGS3.estiloLauncher(self), new IntPick() {
            @Override public void pick(int i) { AjustesMGS3.setEstiloLauncher(self, i); }
        });
        final String[] bgLbls = { "Sleep", "Live" };
        addDropLinha(secLauncher, "Background Mode", bgLbls, AjustesMGS3.sleepBg(self) ? 0 : 1, new IntPick() {
            @Override public void pick(int i) { AjustesMGS3.setSleepBg(self, i == 0); }
        });

        LinearLayout secVid = criaSecaoAnim(r, "VIDEO");
        final String[] resVals = { "640x360", "854x480", "960x540", "1280x720", "1600x900", "1920x1080" };
        String resCur = AjustesMGS3.resolucao(self);
        int resIdx = 3;
        for (int i = 0; i < resVals.length; i++) if (resVals[i].equals(resCur)) resIdx = i;
        addDropLinha(secVid, "Resolution", resVals, resIdx, new IntPick() {
            @Override public void pick(int i) {
                AjustesMGS3.de(self).edit().putString("resolucao", resVals[i]).apply();
                AjustesMGS3.gravaNativo(self);
            }
        });

        final int[] fpsVals = { 20, 30, 40, 60, 120, 0 };
        final String[] fpsLbls = { "20 FPS", "30 FPS", "40 FPS", "60 FPS", "120 FPS", "Unlimited" };
        int fpsCur = AjustesMGS3.fps(self), fpsIdx = 3;
        for (int i = 0; i < fpsVals.length; i++) if (fpsVals[i] == fpsCur) fpsIdx = i;
        addDropLinha(secVid, "FPS Limit", fpsLbls, fpsIdx, new IntPick() {
            @Override public void pick(int i) {
                AjustesMGS3.de(self).edit().putInt("fps", fpsVals[i]).apply();
                AjustesMGS3.gravaNativo(self);
            }
        });

        final String[] smLbls = { "16:9", "Stretch", "Ultrawide", "4:3" };
        int smIdx = AjustesMGS3.tela43(self) ? 3 : (AjustesMGS3.ultrawide(self) ? 2 : (AjustesMGS3.esticar(self) ? 1 : 0));
        addDropLinha(secVid, "Screen Mode", smLbls, smIdx, new IntPick() {
            @Override public void pick(int i) {
                AjustesMGS3.de(self).edit()
                        .putBoolean("esticar", i == 1 || i == 2)
                        .putBoolean("ultrawide", i == 2)
                        .putBoolean("tela43", i == 3)
                        .apply();
                AjustesMGS3.gravaNativo(self);
            }
        });
        addDropLinha(secVid, "Texture Transcoding", new String[] { "Off", "ETC2", "ASTC" }, AjustesMGS3.dxtTranscode(self), new IntPick() {
            @Override public void pick(int i) { AjustesMGS3.setDxtTranscode(self, i); }
        });
        addToggleLinha(secVid, "Constant Speed", AjustesMGS3.pulo(self), new BoolPick() {
            @Override public void pick(boolean on) { AjustesMGS3.de(self).edit().putBoolean("pulo", on).apply(); AjustesMGS3.gravaNativo(self); }
        });
        addToggleLinha(secVid, "Anisotropic Filtering 16x", AjustesMGS3.aniso(self), new BoolPick() {
            @Override public void pick(boolean on) { AjustesMGS3.setAniso(self, on); }
        });
        addToggleLinha(secVid, "Bilinear Filtering", AjustesMGS3.bilinear(self), new BoolPick() {
            @Override public void pick(boolean on) { AjustesMGS3.setBilinear(self, on); AjustesMGS3.gravaNativo(self); }
        });
        addToggleLinha(secVid, "CRT Filter", AjustesMGS3.crt(self), new BoolPick() {
            @Override public void pick(boolean on) { AjustesMGS3.setCrt(self, on); AjustesMGS3.gravaNativo(self); }
        });
        addToggleLinha(secVid, "MSAA (anti-aliasing)", AjustesMGS3.msaa(self), new BoolPick() {
            @Override public void pick(boolean on) { AjustesMGS3.setMsaa(self, on); AjustesMGS3.gravaNativo(self); }
        });
        final int[] fovVals = { 70, 80, 90, 100, 110, 120, 130, 140, 150 };
        final String[] fovLbls = new String[fovVals.length];
        int fovIdx = 0;
        for (int i = 0; i < fovVals.length; i++) {
            fovLbls[i] = fovVals[i] + "%";
            if (Math.abs(fovVals[i] - AjustesMGS3.fov(self)) < Math.abs(fovVals[fovIdx] - AjustesMGS3.fov(self))) fovIdx = i;
        }
        addDropLinha(secVid, "Field of View", fovLbls, fovIdx, new IntPick() {
            @Override public void pick(int i) { AjustesMGS3.setFov(self, fovVals[i]); }
        });
        addToggleLinha(secVid, "FPS Counter", AjustesMGS3.medidorFps(self), new BoolPick() {
            @Override public void pick(boolean on) { AjustesMGS3.de(self).edit().putBoolean("medidor_fps", on).apply(); }
        });

        LinearLayout secCtl = criaSecaoAnim(r, "ON-SCREEN CONTROLS");
        final String[] visVals = { AjustesMGS3.CONTROLES_AUTO, AjustesMGS3.CONTROLES_SEMPRE, AjustesMGS3.CONTROLES_NUNCA };
        final String[] visLbls = { "Auto", "Always", "Never" };
        String visCur = AjustesMGS3.controles(self); int visIdx = 0;
        for (int i = 0; i < visVals.length; i++) if (visVals[i].equals(visCur)) visIdx = i;
        addDropLinha(secCtl, "Visibility", visLbls, visIdx, new IntPick() {
            @Override public void pick(int i) { AjustesMGS3.de(self).edit().putString("controles", visVals[i]).apply(); }
        });

        final String[] hudVals = { AjustesMGS3.HUD_STATIC, AjustesMGS3.HUD_DYNAMIC, AjustesMGS3.HUD_DYNAMIC_2 };
        final String[] hudLbls = { "Static", "Dynamic 1", "Dynamic 2" };
        String hudCur = AjustesMGS3.hudModo(self); int hudIdx = 1;
        for (int i = 0; i < hudVals.length; i++) if (hudVals[i].equals(hudCur)) hudIdx = i;
        addDropLinha(secCtl, "HUD Style", hudLbls, hudIdx, new IntPick() {
            @Override public void pick(int i) { AjustesMGS3.setHudModo(self, hudVals[i]); }
        });

        addToggleLinha(secCtl, "Vibration", AjustesMGS3.vibrar(self), new BoolPick() {
            @Override public void pick(boolean on) { AjustesMGS3.de(self).edit().putBoolean("vibrar", on).apply(); }
        });

        Button bEd = botaoItem("Edit Layout", true);
        LinearLayout.LayoutParams lpe = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpe.topMargin = dp(6);
        bEd.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { abreEditor(); } });
        secCtl.addView(bEd, lpe);

        LinearLayout secCheat = criaSecaoAnim(r, "CHEATS");
        final String[] chKeys = { "cheat_health", "cheat_stamina", "cheat_ammo", "cheat_battery" };
        final String[] chLbls = { "Infinite Health", "Infinite Stamina", "Infinite Ammo", "Infinite Battery" };
        for (int i = 0; i < chKeys.length; i++) {
            final String chave = chKeys[i];
            addToggleLinha(secCheat, chLbls[i], AjustesMGS3.cheat(self, chave), new BoolPick() {
                @Override public void pick(boolean on) { AjustesMGS3.setCheat(self, chave, on); }
            });
        }

        LinearLayout secLsfg = criaSecaoAnim(r, "LSFG");
        final String[] lsfgLbls = { "Off", "2x" };
        addDropLinha(secLsfg, "Frame Generation", lsfgLbls, AjustesMGS3.lsfg(self) > 0 ? 1 : 0, new IntPick() {
            @Override public void pick(int i) {
                AjustesMGS3.de(self).edit().putInt("lsfg", i).apply();
                AjustesMGS3.gravaNativo(self);
            }
        });

        final int[] flVals = { 100, 75, 50 };
        final String[] flLbls = { "100%", "75%", "50%" };
        int flCur = AjustesMGS3.lsfgFluxo(self), flIdx = 0;
        for (int i = 0; i < flVals.length; i++) if (flVals[i] == flCur) flIdx = i;
        addDropLinha(secLsfg, "Flow Scale", flLbls, flIdx, new IntPick() {
            @Override public void pick(int i) {
                AjustesMGS3.de(self).edit().putInt("lsfg_fluxo", flVals[i]).apply();
                AjustesMGS3.gravaNativo(self);
            }
        });

        TextView dllInfo = new TextView(this);
        dllInfo.setText(AjustesMGS3.temDll(self) ? "Lossless.dll: Ready" : "Lossless.dll: Not imported");
        dllInfo.setTextColor(AjustesMGS3.temDll(self) ? VERDE_JOGO : 0xFF6A6F66);
        dllInfo.setTextSize(11);
        dllInfo.setPadding(dp(4), dp(6), dp(4), dp(6));
        secLsfg.addView(dllInfo);

        Button bDll = botaoItem("Import Lossless.dll", false);
        bDll.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    android.content.Intent it = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT);
                    it.addCategory(android.content.Intent.CATEGORY_OPENABLE);
                    it.setType("*/*");
                    startActivityForResult(it, TelaAjustes.PEDIDO_DLL);
                } catch (Exception e) { }
            }
        });
        secLsfg.addView(bDll);

        Button back = botaoItem("Back", true);
        LinearLayout.LayoutParams lpb = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpb.topMargin = dp(8);
        back.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { montaMenu(); } });
        tela.addView(back, lpb);
        telaAnim(tela, tela, r);
        imersivo(getWindow().getDecorView());
    }

    /** volta do seletor de arquivos: o Lossless.dll escolhido nos ajustes */
    private static final int PEDIDO_EXPORT_LAYOUT = 0x5350;
    private static final int PEDIDO_IMPORT_LAYOUT = 0x5351;
    private String layoutExportBuf;
    private boolean layoutImportDyn2;

    private String serializaLayout(boolean isDyn2) {
        android.content.SharedPreferences sp = AjustesMGS3.de(this);
        String pfx = isDyn2 ? "dyn2_p_" : "dyn_p_";
        StringBuilder sb = new StringBuilder();
        sb.append("hud_sens=").append(sp.getFloat("hud_sens", 8.0f)).append('\n');
        sb.append("hud_sens_aim=").append(sp.getFloat("hud_sens_aim", 8.0f)).append('\n');
        int cnt = isDyn2 ? DynamicHudView2.PROFILE_COUNT : DynamicHudView.PROFILE_COUNT;
        for (int i = 0; i < cnt; i++) {
            sb.append(pfx).append(i).append('=').append(sp.getString(pfx + i, "")).append('\n');
        }
        return sb.toString();
    }

    private void iniciaExportLayout(boolean isDyn2) {
        layoutExportBuf = serializaLayout(isDyn2);
        try {
            android.content.Intent it = new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT);
            it.addCategory(android.content.Intent.CATEGORY_OPENABLE);
            it.setType("text/plain");
            it.putExtra(android.content.Intent.EXTRA_TITLE, isDyn2 ? "mgs3_hud_layout_dyn2.txt" : "mgs3_hud_layout.txt");
            startActivityForResult(it, PEDIDO_EXPORT_LAYOUT);
        } catch (Exception e) {
            android.widget.Toast.makeText(this, "File picker unavailable", android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private void iniciaImportLayout(boolean isDyn2) {
        layoutImportDyn2 = isDyn2;
        try {
            android.content.Intent it = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT);
            it.addCategory(android.content.Intent.CATEGORY_OPENABLE);
            it.setType("*/*");
            startActivityForResult(it, PEDIDO_IMPORT_LAYOUT);
        } catch (Exception e) {
            android.widget.Toast.makeText(this, "File picker unavailable", android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int pedido, int resultado, Intent dados) {
        if (pedido == PEDIDO_EXPORT_LAYOUT && resultado == RESULT_OK && dados != null && dados.getData() != null && layoutExportBuf != null) {
            try {
                java.io.OutputStream os = getContentResolver().openOutputStream(dados.getData());
                if (os != null) { os.write(layoutExportBuf.getBytes("UTF-8")); os.close(); }
                android.widget.Toast.makeText(this, "Layout exported", android.widget.Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                android.widget.Toast.makeText(this, "Export failed", android.widget.Toast.LENGTH_SHORT).show();
            }
            return;
        }
        if (pedido == PEDIDO_IMPORT_LAYOUT && resultado == RESULT_OK && dados != null && dados.getData() != null) {
            try {
                java.io.InputStream is = getContentResolver().openInputStream(dados.getData());
                if (is != null) {
                    java.io.ByteArrayOutputStream ba = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[4096]; int n;
                    while ((n = is.read(buf)) > 0) ba.write(buf, 0, n);
                    is.close();
                    String txt = ba.toString("UTF-8");
                    android.content.SharedPreferences.Editor ed = AjustesMGS3.de(this).edit();
                    String dstPfx = layoutImportDyn2 ? "dyn2_p_" : "dyn_p_";
                    for (String line : txt.split("\r?\n")) {
                        int eq = line.indexOf('=');
                        if (eq <= 0) continue;
                        String k = line.substring(0, eq).trim();
                        String val = line.substring(eq + 1).trim();
                        if (k.equals("hud_sens") || k.equals("hud_sens_aim")) {
                            try { ed.putFloat(k, Float.parseFloat(val)); } catch (Exception ignore) { }
                        } else if (k.startsWith("dyn2_p_") || k.startsWith("dyn_p_")) {
                            String idx = k.substring(k.lastIndexOf('_') + 1);
                            ed.putString(dstPfx + idx, val);
                        }
                    }
                    ed.apply();
                    android.widget.Toast.makeText(this, "Layout imported", android.widget.Toast.LENGTH_SHORT).show();
                    abreEditor();
                }
            } catch (Exception e) {
                android.widget.Toast.makeText(this, "Import failed", android.widget.Toast.LENGTH_SHORT).show();
            }
            return;
        }
        if (pedido == TelaAjustes.PEDIDO_EXPORT_SAVE && resultado == RESULT_OK && dados != null && dados.getData() != null) {
            TelaAjustes.exportaSave(this, dados.getData()); return;
        }
        if (pedido == TelaAjustes.PEDIDO_IMPORT_SAVE && resultado == RESULT_OK && dados != null) {
            TelaAjustes.importaSave(this, dados); return;
        }

        if (pedido == GerenciadorMods.PEDIDO_IMPORT_MOD && resultado == RESULT_OK && dados != null && dados.getData() != null) {
            GerenciadorMods.importaZip(this, dados.getData()); return;
        }
        if (pedido == GerenciadorLoc.PEDIDO_IMPORT_LOC && resultado == RESULT_OK && dados != null && dados.getData() != null) {
            GerenciadorLoc.importaZip(this, dados.getData(), new Runnable() { @Override public void run() { abreMods(); } }); return;
        }

        super.onActivityResult(pedido, resultado, dados);
        if (pedido == TelaAjustes.PEDIDO_DLL && resultado == RESULT_OK && dados != null && dados.getData() != null)
            TelaAjustes.recebeDll(this, dados.getData());
        imersivo(getWindow().getDecorView());
    }

    @Override
    public void onBackPressed() {
        if (!noMenu) { montaMenu(); return; }
        super.onBackPressed();
    }

    // ----------------------------------------------------------------- editor

    private void abreEditor() {
        noMenu = false;
        setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        final boolean isDyn2Top = AjustesMGS3.hudDynamic2(this);
        final boolean isDyn1Top = AjustesMGS3.hudDynamic(this);
        final boolean isDyn = isDyn1Top || isDyn2Top;
        final FrameLayout ed = new FrameLayout(this);
        ed.setBackgroundColor(0xFF15191C);

        LinearLayout barra = new LinearLayout(this);
        barra.setOrientation(LinearLayout.VERTICAL);
        barra.setGravity(Gravity.CENTER_HORIZONTAL);
        barra.setBackgroundColor(0xCC000000);
        barra.setPadding(dp(10), dp(6), dp(10), dp(6));

        // Top mode switcher: Static | Dynamic
        LinearLayout modoRow = new LinearLayout(this);
        modoRow.setGravity(Gravity.CENTER);
        final Button bStat = botao("Static", !isDyn);
        final Button bDyn = botao("Dynamic 1", isDyn1Top);
        final Button bDyn2 = botao("Dynamic 2", isDyn2Top);
        bStat.setTextSize(11); bStat.setPadding(dp(14), dp(4), dp(14), dp(4)); bStat.setMinWidth(0);
        bDyn.setTextSize(11); bDyn.setPadding(dp(14), dp(4), dp(14), dp(4)); bDyn.setMinWidth(0);
        LinearLayout.LayoutParams mm = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mm.setMargins(dp(4), 0, dp(4), dp(4));
        bDyn2.setTextSize(11); bDyn2.setPadding(dp(12), dp(4), dp(12), dp(4)); bDyn2.setMinWidth(0);
        modoRow.addView(bStat, mm); modoRow.addView(bDyn, mm); modoRow.addView(bDyn2, mm);
        bDyn2.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { AjustesMGS3.setHudModo(ArranqueTelaCheiaMGS3HD.this, AjustesMGS3.HUD_DYNAMIC_2); abreEditor(); } });
        barra.addView(modoRow);

        bStat.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                AjustesMGS3.setHudModo(ArranqueTelaCheiaMGS3HD.this, AjustesMGS3.HUD_STATIC);
                abreEditor();
            }
        });
        bDyn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                AjustesMGS3.setHudModo(ArranqueTelaCheiaMGS3HD.this, AjustesMGS3.HUD_DYNAMIC);
                abreEditor();
            }
        });

        if (!isDyn) {
            final ControleNaTela ctl = new ControleNaTela(this, true);
            ed.addView(ctl, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            final TextView info = nota(Textos.t("Toque num botão para escolher. Arraste para mover, pinça para mudar o tamanho."));
            info.setGravity(Gravity.CENTER);
            barra.addView(info);

            LinearLayout tam = new LinearLayout(this);
            tam.setGravity(Gravity.CENTER_VERTICAL);
            tam.addView(nota(Textos.t("Tamanho geral  ")));
            final SeekBar sTam = new SeekBar(this);
            sTam.setMax(150); sTam.setProgress((int) (ctl.escalaGeral() * 100) - 50);
            tam.addView(sTam, new LinearLayout.LayoutParams(dp(180), ViewGroup.LayoutParams.WRAP_CONTENT));
            tam.addView(nota(Textos.t("   Opacidade  ")));
            final SeekBar sOp = new SeekBar(this);
            sOp.setMax(90); sOp.setProgress(ctl.opacidade() - 10);
            tam.addView(sOp, new LinearLayout.LayoutParams(dp(140), ViewGroup.LayoutParams.WRAP_CONTENT));
            barra.addView(tam);

            LinearLayout bts = new LinearLayout(this);
            bts.setGravity(Gravity.CENTER);
            Button salvar = botao(Textos.t("Salvar"), true), restaurar = botao(Textos.t("Restaurar padrão"), false), voltar = botao(Textos.t("Voltar"), false);
            LinearLayout.LayoutParams m = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            m.setMargins(dp(6), dp(4), dp(6), 0);
            bts.addView(voltar, m); bts.addView(restaurar, m); bts.addView(salvar, m);
            barra.addView(bts);

            ctl.aoSelecionar = new ControleNaTela.AoSelecionar() {
                @Override public void selecionou(String n) {
                    info.setText(n == null ? Textos.t("Nenhum selecionado. Toque num botão.")
                            : ControleNaTela.rotulo(n) + Textos.t(" — arraste para mover, pinça para o tamanho"));
                }
            };
            sTam.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar s, int v, boolean u) { if (u) ctl.setEscalaGeral((v + 50) / 100f); }
                @Override public void onStartTrackingTouch(SeekBar s) { }
                @Override public void onStopTrackingTouch(SeekBar s) { }
            });
            sOp.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar s, int v, boolean u) { if (u) ctl.setOpacidade(v + 10); }
                @Override public void onStartTrackingTouch(SeekBar s) { }
                @Override public void onStopTrackingTouch(SeekBar s) { }
            });
            salvar.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { ctl.salvar(); montaMenu(); } });
            restaurar.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
                ctl.restaurar(); sTam.setProgress(50); sOp.setProgress(ctl.opacidade() - 10); } });
            voltar.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { montaMenu(); } });
        } else {
            if (isDyn2Top) { abreEditorDyn2(ed, barra); setContentView(ed); imersivo(getWindow().getDecorView()); return; }
            final DynamicHudView dyn = new DynamicHudView(this, true);
            ed.addView(dyn, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            // Profile selector row
            android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(this);
            final LinearLayout pRow = new LinearLayout(this);
            pRow.setGravity(Gravity.CENTER);
            final Button[] pBtns = new Button[DynamicHudView.PROFILE_COUNT];
            final Runnable refreshProfBtns = new Runnable() {
                @Override public void run() {
                    for (int i = 0; i < pBtns.length; i++) {
                        if (pBtns[i] == null) continue;
                        boolean sel = (i == dyn.getProfile());
                        pBtns[i].setTextColor(sel ? 0xFF06110B : 0xFFE8EFEB);
                        pBtns[i].setBackground(TelaAjustes.caixa(sel ? 0xFF8DC149 : 0xC0070B09, sel ? 0 : 0xFF3A4A42, 6, dens));
                    }
                }
            };
            for (int i = 0; i < DynamicHudView.PROFILE_COUNT; i++) {
                if (i == DynamicHudView.P_ARMED) continue;
                final int idx = i;
                Button pb = new Button(this);
                pb.setText(DynamicHudView.PROFILE_NAMES[i]);
                pb.setAllCaps(false);
                pb.setTextSize(10);
                pb.setPadding(dp(8), dp(2), dp(8), dp(2));
                pb.setMinWidth(0); pb.setMinimumWidth(0);
                pb.setMinHeight(0); pb.setMinimumHeight(0);
                LinearLayout.LayoutParams pm = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                pm.setMargins(dp(2), 0, dp(2), dp(4));
                pb.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { dyn.setProfile(idx); refreshProfBtns.run(); }
                });
                pBtns[i] = pb;
                pRow.addView(pb, pm);
            }
            refreshProfBtns.run();
            hsv.addView(pRow);
            barra.addView(hsv);

            final TextView info = nota("Tap a button to edit size, opacity, toggle, or remove.");
            info.setGravity(Gravity.CENTER);
            barra.addView(info);

            LinearLayout sliders = new LinearLayout(this);
            sliders.setGravity(Gravity.CENTER_VERTICAL);
            sliders.addView(nota("Size "));
            final SeekBar sSz = new SeekBar(this);
            sSz.setMax(40); // 0.05..0.45
            sliders.addView(sSz, new LinearLayout.LayoutParams(dp(110), ViewGroup.LayoutParams.WRAP_CONTENT));
            sliders.addView(nota(" Opac "));
            final SeekBar sOp = new SeekBar(this);
            sOp.setMax(85); // 15..100
            sliders.addView(sOp, new LinearLayout.LayoutParams(dp(100), ViewGroup.LayoutParams.WRAP_CONTENT));
            barra.addView(sliders);

            final Button bTog = new Button(this);
            bTog.setText("Toggle: OFF");
            bTog.setAllCaps(false); bTog.setTextSize(10);
            bTog.setMinWidth(0); bTog.setMinimumWidth(0); bTog.setMinHeight(0); bTog.setMinimumHeight(0);
            bTog.setPadding(dp(10), dp(4), dp(10), dp(4));

            final Button bDel = new Button(this);
            bDel.setText("Remove");
            bDel.setAllCaps(false); bDel.setTextSize(10);
            bDel.setTextColor(0xFFFFB4AB);
            bDel.setBackground(TelaAjustes.caixa(0xAA261212, 0xFFE57373, 6, dens));
            bDel.setMinWidth(0); bDel.setMinimumWidth(0); bDel.setMinHeight(0); bDel.setMinimumHeight(0);
            bDel.setPadding(dp(10), dp(4), dp(10), dp(4));

            final Button bAdd = new Button(this);
            bAdd.setText("+ Add");
            bAdd.setAllCaps(false); bAdd.setTextSize(10);
            bAdd.setTextColor(0xFF06110B);
            bAdd.setBackground(TelaAjustes.caixa(0xFF8DC149, 0, 6, dens));
            bAdd.setMinWidth(0); bAdd.setMinimumWidth(0); bAdd.setMinHeight(0); bAdd.setMinimumHeight(0);
            bAdd.setPadding(dp(10), dp(4), dp(10), dp(4));

            LinearLayout bts = new LinearLayout(this);
            bts.setGravity(Gravity.CENTER);
            Button salvar = new Button(this), reset = new Button(this), voltar = new Button(this), exportar = new Button(this);
            salvar.setText("Save"); reset.setText("Reset"); voltar.setText("Back"); exportar.setText("Export");
            for (Button x : new Button[] { salvar, reset, voltar, exportar }) {
                x.setAllCaps(false); x.setTextSize(10);
                x.setMinWidth(0); x.setMinimumWidth(0); x.setMinHeight(0); x.setMinimumHeight(0);
                x.setPadding(dp(10), dp(4), dp(10), dp(4));
            }
            salvar.setTextColor(0xFF06110B); salvar.setBackground(TelaAjustes.caixa(TelaAjustes.VERDE, 0, 6, dens));
            reset.setTextColor(0xFFE8EFEB); reset.setBackground(TelaAjustes.caixa(0xC0070B09, 0xFF3A4A42, 6, dens));
            voltar.setTextColor(0xFFE8EFEB); voltar.setBackground(TelaAjustes.caixa(0xC0070B09, 0xFF3A4A42, 6, dens));
            exportar.setTextColor(0xFFE8EFEB); exportar.setBackground(TelaAjustes.caixa(0xC0070B09, 0xFF3A4A42, 6, dens));

            LinearLayout.LayoutParams m = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            m.setMargins(dp(3), dp(4), dp(3), 0);
            bts.addView(bAdd, m); bts.addView(bTog, m); bts.addView(bDel, m);
            Button importar1 = botao("Import", false);
            importar1.setTextSize(10); importar1.setMinWidth(0); importar1.setMinimumWidth(0); importar1.setMinHeight(0); importar1.setMinimumHeight(0);
            importar1.setPadding(dp(10), dp(4), dp(10), dp(4));
            importar1.setTextColor(0xFFE8EFEB); importar1.setBackground(TelaAjustes.caixa(0xC0070B09, 0xFF3A4A42, 6, dens));
            importar1.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { iniciaImportLayout(false); } });
            bts.addView(reset, m); bts.addView(exportar, m); bts.addView(importar1, m); bts.addView(voltar, m); bts.addView(salvar, m);
            exportar.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { dyn.saveAll(); iniciaExportLayout(false); }
            });
            barra.addView(bts);

            final Runnable syncToggleBtn = new Runnable() {
                @Override public void run() {
                    DynamicHudView.Placement sel = dyn.getSelected();
                    boolean on = sel != null && sel.toggle;
                    bTog.setText(on ? "Toggle: ON" : "Toggle: OFF");
                    bTog.setTextColor(on ? 0xFF06110B : 0xFFE8EFEB);
                    bTog.setBackground(TelaAjustes.caixa(on ? 0xFFFFD54F : 0xC0070B09, on ? 0 : 0xFF3A4A42, 6, dens));
                }
            };
            syncToggleBtn.run();

            dyn.onSelect = new DynamicHudView.OnSelect() {
                @Override public void onSelect(DynamicHudView.Placement pl) {
                    if (pl == null) {
                        info.setText("No button selected. Tap one or use + Add.");
                    } else {
                        info.setText(pl.id + "  size=" + (int) (pl.size * 100) + "%  opac=" + pl.alpha + "%");
                        sSz.setProgress(Math.max(0, Math.min(40, (int) ((pl.size - 0.05f) * 100f))));
                        sOp.setProgress(Math.max(0, Math.min(85, pl.alpha - 15)));
                    }
                    syncToggleBtn.run();
                }
            };
            SeekBar.OnSeekBarChangeListener applySel = new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar s, int v, boolean u) {
                    if (!u) return;
                    DynamicHudView.Placement sel = dyn.getSelected();
                    if (sel == null) return;
                    float sz = (sSz.getProgress() / 100f) + 0.05f;
                    int op = sOp.getProgress() + 15;
                    dyn.updateSelected(sz, op, sel.toggle);
                    info.setText(sel.id + "  size=" + (int) (sz * 100) + "%  opac=" + op + "%");
                }
                @Override public void onStartTrackingTouch(SeekBar s) { }
                @Override public void onStopTrackingTouch(SeekBar s) { }
            };
            sSz.setOnSeekBarChangeListener(applySel);
            sOp.setOnSeekBarChangeListener(applySel);
            bTog.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    DynamicHudView.Placement sel = dyn.getSelected();
                    if (sel == null) return;
                    dyn.updateSelected(sel.size, sel.alpha, !sel.toggle);
                    syncToggleBtn.run();
                }
            });
            bDel.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { dyn.removeSelected(); }
            });
            bAdd.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    final String[] labels = new String[DynamicHudView.CATALOG.length];
                    for (int i = 0; i < labels.length; i++) labels[i] = DynamicHudView.CATALOG[i].label;
                    new android.app.AlertDialog.Builder(ArranqueTelaCheiaMGS3HD.this)
                            .setTitle("Add Button to " + DynamicHudView.PROFILE_NAMES[dyn.getProfile()])
                            .setItems(labels, new android.content.DialogInterface.OnClickListener() {
                                @Override public void onClick(android.content.DialogInterface d, int which) {
                                    dyn.addButton(DynamicHudView.CATALOG[which].id);
                                }
                            }).show();
                }
            });
            reset.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { dyn.resetProfile(); }
            });
            voltar.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { montaMenu(); }
            });
            salvar.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { dyn.saveAll(); montaMenu(); }
            });
        }

        FrameLayout.LayoutParams lpb = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        lpb.topMargin = dp(8);
        ed.addView(barra, lpb);

        setContentView(ed);
        imersivo(getWindow().getDecorView());
    }


    private void abreEditorDyn2(FrameLayout ed, LinearLayout barra) {
        final DynamicHudView2 dyn = new DynamicHudView2(this, true);
        ed.addView(dyn, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(this);
        LinearLayout pRow = new LinearLayout(this); pRow.setGravity(Gravity.CENTER);
        final Button[] pBtns = new Button[DynamicHudView2.PROFILE_COUNT];
        final Runnable rf = new Runnable() { @Override public void run() {
            for (int i = 0; i < pBtns.length; i++) { if (pBtns[i] == null) continue; boolean s = (i == dyn.getProfile()); pBtns[i].setTextColor(s ? 0xFF06110B : 0xFFE8EFEB); pBtns[i].setBackground(TelaAjustes.caixa(s ? 0xFF8DC149 : 0xC0070B09, s ? 0 : 0xFF3A4A42, 6, dens)); }
        } };
        for (int i = 0; i < DynamicHudView2.PROFILE_COUNT; i++) {
            if (i == DynamicHudView2.P_ARMED) continue;
            final int idx = i; Button pb = new Button(this); pb.setText(DynamicHudView2.PROFILE_NAMES[i]); pb.setAllCaps(false); pb.setTextSize(10); pb.setPadding(dp(8), dp(2), dp(8), dp(2)); pb.setMinWidth(0); pb.setMinimumWidth(0); pb.setMinHeight(0); pb.setMinimumHeight(0);
            LinearLayout.LayoutParams pm = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT); pm.setMargins(dp(2), 0, dp(2), dp(4));
            pb.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { dyn.setProfile(idx); rf.run(); } }); pBtns[i] = pb; pRow.addView(pb, pm);
        }
        rf.run(); hsv.addView(pRow); barra.addView(hsv);
        final TextView info = nota("Style 2 • Tap a button or pick Skin."); info.setGravity(Gravity.CENTER); barra.addView(info);
        LinearLayout sl = new LinearLayout(this); sl.setGravity(Gravity.CENTER_VERTICAL); sl.addView(nota("Size "));
        final SeekBar sSz = new SeekBar(this); sSz.setMax(40); sl.addView(sSz, new LinearLayout.LayoutParams(dp(110), ViewGroup.LayoutParams.WRAP_CONTENT));
        sl.addView(nota(" Opac ")); final SeekBar sOp = new SeekBar(this); sOp.setMax(85); sl.addView(sOp, new LinearLayout.LayoutParams(dp(100), ViewGroup.LayoutParams.WRAP_CONTENT)); barra.addView(sl);
        Button bAdd = botao("+ Add", true), bDel = botao("Remove", false), bSkin = botao("Skin", false), bExp = botao("Export", false), bImp = botao("Import", false), bRst = botao("Reset", false), bBk = botao("Back", false), bSv = botao("Save", true);
        LinearLayout bts = new LinearLayout(this); bts.setGravity(Gravity.CENTER); LinearLayout.LayoutParams m = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT); m.setMargins(dp(2), dp(4), dp(2), 0);
        for (Button x : new Button[] { bAdd, bDel, bSkin, bExp, bImp, bRst, bBk, bSv }) { x.setTextSize(10); x.setPadding(dp(8), dp(3), dp(8), dp(3)); x.setMinWidth(0); x.setMinimumWidth(0); x.setMinHeight(0); x.setMinimumHeight(0); bts.addView(x, m); }
        barra.addView(bts);
        dyn.onSelect = new DynamicHudView2.OnSelect() { @Override public void onSelect(DynamicHudView2.Placement pl) {
            if (pl == null) info.setText("No button selected."); else { info.setText(pl.id + "  size=" + (int)(pl.size*100) + "%  opac=" + pl.alpha + "%"); sSz.setProgress(Math.max(0, Math.min(40, (int)((pl.size-0.05f)*100f)))); sOp.setProgress(Math.max(0, Math.min(85, pl.alpha-15))); }
        } };
        SeekBar.OnSeekBarChangeListener ls = new SeekBar.OnSeekBarChangeListener() { @Override public void onProgressChanged(SeekBar s, int v, boolean u) { if (!u) return; DynamicHudView2.Placement sel = dyn.getSelected(); if (sel == null) return; float nsz = (sSz.getProgress()/100f)+0.05f; int nop = sOp.getProgress()+15;
            dyn.updateSelected(nsz, nop, sel.toggle);
            info.setText(sel.id + "  size=" + (int)(nsz*100) + "%  opac=" + nop + "%"); } @Override public void onStartTrackingTouch(SeekBar s) {} @Override public void onStopTrackingTouch(SeekBar s) {} };
        sSz.setOnSeekBarChangeListener(ls); sOp.setOnSeekBarChangeListener(ls);
        bDel.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { dyn.removeSelected(); } });
        bAdd.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { String[] lb = new String[DynamicHudView2.CATALOG.length]; for (int i = 0; i < lb.length; i++) lb[i] = DynamicHudView2.CATALOG[i].label; new android.app.AlertDialog.Builder(ArranqueTelaCheiaMGS3HD.this).setTitle("Add Button").setItems(lb, new android.content.DialogInterface.OnClickListener() { @Override public void onClick(android.content.DialogInterface d, int w) { dyn.addButton(DynamicHudView2.CATALOG[w].id); } }).show(); } });
        bSkin.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { int cur = 0; String s = AjustesMGS3.skin2(ArranqueTelaCheiaMGS3HD.this); for (int i = 0; i < AjustesMGS3.SKIN2_IDS.length; i++) if (AjustesMGS3.SKIN2_IDS[i].equals(s)) cur = i; new android.app.AlertDialog.Builder(ArranqueTelaCheiaMGS3HD.this).setTitle("Style 2 Skin").setSingleChoiceItems(AjustesMGS3.SKIN2_NOMES, cur, new android.content.DialogInterface.OnClickListener() { @Override public void onClick(android.content.DialogInterface d, int w) { AjustesMGS3.setSkin2(ArranqueTelaCheiaMGS3HD.this, AjustesMGS3.SKIN2_IDS[w]); dyn.reloadSkin(); d.dismiss(); } }).setNegativeButton("Cancel", null).show(); } });
        bExp.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { dyn.saveAll(); iniciaExportLayout(true); } });
        bImp.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { iniciaImportLayout(true); } });
        bRst.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { dyn.resetProfile(); } });
        bBk.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { montaMenu(); } });
        bSv.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { dyn.saveAll(); montaMenu(); } });
        FrameLayout.LayoutParams lpb = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL); lpb.topMargin = dp(8); ed.addView(barra, lpb);
    }

    @Override
    public void onWindowFocusChanged(boolean foco) {
        super.onWindowFocusChanged(foco);
        if (foco) imersivo(getWindow().getDecorView());
    }
}
