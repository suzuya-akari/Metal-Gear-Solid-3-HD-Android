package com.nvidia.forge;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

final class MedidorFps {
    private static final long PERIODO_MS = 500;
    private static final Object MARCA = new Object();

    static native long[] contadores();
    /** 0=Free, 1=Armed, 2=FPS, 3=Codec/Menu, 4=Cutscene */
    static native int estadoJogo();
    static native void slesMute(boolean mute);
    static native void setDormir(boolean dormir);

    private MedidorFps() { }

    static void poe(final Activity a) {
        if (!AjustesMGS3.medidorFps(a)) return;
        final ViewGroup raiz = (ViewGroup) a.getWindow().getDecorView();
        for (int i = 0; i < raiz.getChildCount(); i++)
            if (raiz.getChildAt(i).getTag() == MARCA) return;

        final double passosPorSegundo = AjustesMGS3.passos(a);
        final float d = a.getResources().getDisplayMetrics().density;
        final TextView tv = new TextView(a);
        tv.setTag(MARCA);
        tv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tv.setTextSize(12);
        tv.setTextColor(TelaAjustes.VERDE);
        tv.setShadowLayer(2 * d, 0, 0, 0xFF000000);
        tv.setBackground(TelaAjustes.caixa(0x99050806, 0x557FD6A0, 6, d));
        tv.setPadding((int) (8 * d), (int) (4 * d), (int) (8 * d), (int) (4 * d));
        tv.setText("FPS ...");
        tv.setClickable(false);
        tv.setFocusable(false);
        tv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        lp.leftMargin = (int) (14 * d);
        lp.topMargin = (int) (10 * d);
        raiz.addView(tv, lp);

        final Handler h = new Handler(Looper.getMainLooper());
        h.post(new Runnable() {
            long[] antes;
            long tAntes;

            @Override public void run() {
                if (tv.getParent() == null) return;
                long[] c = null;
                try { c = contadores(); } catch (Throwable t) { }
                long t = SystemClock.elapsedRealtimeNanos();
                if (c != null && antes != null && t > tAntes) {
                    double s = (t - tAntes) / 1e9;
                    double jogo = (c[0] - antes[0]) / s, tela = (c[1] - antes[1]) / s, ger = (c[2] - antes[2]) / s;
                    String txt = String.format(java.util.Locale.ROOT, "FPS %3.0f  %4.1f ms", tela, tela > 0 ? 1000 / tela : 0);
                    if (c[3] != 0) txt += String.format(java.util.Locale.ROOT, "  LSFG +%.0f", ger);
                    txt += String.format(java.util.Locale.ROOT, "\n%s %3.0f%%", Textos.t("VELOCIDADE"), Math.min(100, jogo * 100 / passosPorSegundo));
                    tv.setText(txt);
                }
                if (c != null) { antes = c; tAntes = t; }
                h.postDelayed(this, PERIODO_MS);
            }
        });
    }
}
