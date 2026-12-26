package com.nvidia.forge;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.app.Activity;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Tela de preparo dos dados (extracao / reparo / conferencia das OBBs).
 *
 * Mesmo visual do menu do jogo: papel claro, borda de tinta, verde do jogo, Anton + Fira Sans.
 * Paisagem: arte a esquerda, painel a direita. Retrato: arte em cima, painel embaixo.
 * A arte troca sozinha (fusao + zoom lento) durante a espera; no erro vira a arte vermelha.
 * O painel mostra as 3 etapas (LER > CONFERIR > EXTRAIR), % grande, barra listrada, arquivos,
 * velocidade, tempo restante e o arquivo do momento.
 *
 * Todos os metodos publicos rodam na thread da interface.
 */
final class TelaPreparo {
    static final int MODO_PRIMEIRA = 0, MODO_REPARO = 1, MODO_CONFERIR = 2;

    private static final int VERDE = 0xFF7A9E3A, VERDE_ESC = 0xFF58762A, TINTA = 0xFF0A0A0A, PAPEL = 0xFFF3F4F0;
    private static final int CINZA = 0xFF4A4F46, CINZA_CLARO = 0xFF8A9084, ALERTA = 0xFFB3261E;
    private static final int TROCA_ARTE_MS = 11000;

    private final Activity a;
    private final float dens;
    private final int modo;
    private final boolean retrato;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final List<ObjectAnimator> animadores = new ArrayList<>();
    private final List<String> artes = new ArrayList<>();
    private Typeface anton, fira, firaSemi;

    private FrameLayout raiz;
    private ImageView imgA, imgB;
    private boolean frenteA = true, parado, erroAtivo;
    private int proxArte;

    private TextView titulo, sub, pct, bytes, atual, vArq, vVel, vResta;
    private final TextView[] chips = new TextView[3];
    private String[] nomesEtapas;
    private Barra barra;
    private LinearLayout statsBox, botoes;
    private View rodapeBox;

    private int faseAtual = -1;
    private long ultT, ultFeito;
    private double vel;                                   // bytes/s (media movel)

    TelaPreparo(Activity a, int modo) {
        this.a = a;
        this.modo = modo;
        this.dens = a.getResources().getDisplayMetrics().density;
        this.retrato = a.getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT;
        anton = fonte("Anton-Regular.ttf", Typeface.create("sans-serif-condensed", Typeface.BOLD));
        fira = fonte("FiraSans-Regular.ttf", Typeface.DEFAULT);
        firaSemi = fonte("FiraSans-SemiBold.ttf", Typeface.DEFAULT_BOLD);
        try {
            String[] todos = a.getAssets().list("extracao");
            if (todos != null) {
                java.util.Arrays.sort(todos);
                for (String n : todos) if (n.startsWith("arte") && n.endsWith(".jpg")) artes.add("extracao/" + n);
            }
        } catch (Exception ignorado) { }
        monta();
    }

    View raiz() { return raiz; }

    // ------------------------------------------------------------------ helpers

    private int dp(float v) { return (int) (v * dens + 0.5f); }

    private Typeface fonte(String arq, Typeface reserva) {
        try { return Typeface.createFromAsset(a.getAssets(), "fonts/" + arq); }
        catch (Exception e) { return reserva; }
    }

    private Bitmap bitmap(String asset) {
        try (InputStream in = a.getAssets().open(asset)) {
            return BitmapFactory.decodeStream(in);
        } catch (Exception e) { return null; }
    }

    private static GradientDrawable quadrado(float dens, int cor, int borda, float bordaDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(cor);
        if (borda != 0) g.setStroke((int) (bordaDp * dens + 0.5f), borda);
        return g;
    }

    private TextView texto(String t, float sp, int cor, Typeface tf) {
        TextView v = new TextView(a);
        v.setText(t);
        v.setTextSize(sp);
        v.setTextColor(cor);
        v.setTypeface(tf);
        return v;
    }

    private static String bytesFmt(long b) {
        return b >= 1000000000L ? String.format(Locale.getDefault(), "%.2f GB", b / 1e9)
                                : String.format(Locale.getDefault(), "%.0f MB", b / 1e6);
    }

    private static String tempoFmt(long s) {
        if (s >= 3600) return String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60);
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    // ------------------------------------------------------------------ montagem

    private void monta() {
        raiz = new FrameLayout(a);
        raiz.setBackgroundColor(TINTA);

        LinearLayout divide = new LinearLayout(a);
        divide.setOrientation(retrato ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        raiz.addView(divide, new FrameLayout.LayoutParams(-1, -1));

        // ---- arte
        FrameLayout arteBox = new FrameLayout(a);
        arteBox.setBackgroundColor(0xFF1A1F18);
        imgA = novaImagem(); imgB = novaImagem();
        imgB.setAlpha(0f);
        arteBox.addView(imgA);
        arteBox.addView(imgB);
        divide.addView(arteBox, retrato ? new LinearLayout.LayoutParams(-1, 0, 0.62f) : new LinearLayout.LayoutParams(0, -1, 1.2f));

        // ---- faixa de tinta + traco verde entre a arte e o painel
        View faixa = new View(a);
        faixa.setBackgroundColor(TINTA);
        divide.addView(faixa, retrato ? new LinearLayout.LayoutParams(-1, dp(2)) : new LinearLayout.LayoutParams(dp(2), -1));

        // ---- painel
        final FrameLayout painel = new FrameLayout(a);
        painel.setBackgroundColor(PAPEL);
        ScrollView rolagem = new ScrollView(a);
        rolagem.setFillViewport(true);
        rolagem.setVerticalScrollBarEnabled(false);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_VERTICAL);
        int ph = retrato ? 22 : 30;
        col.setPadding(dp(ph), dp(retrato ? 56 : 52), dp(ph), dp(retrato ? 18 : 14));   // espaco do logo no canto
        rolagem.addView(col, new FrameLayout.LayoutParams(-1, -2));
        painel.addView(rolagem, new FrameLayout.LayoutParams(-1, -1));
        ImageView logo = new ImageView(a);
        logo.setAdjustViewBounds(true);
        logo.setScaleType(ImageView.ScaleType.FIT_START);
        Bitmap bl = bitmap("extracao/logo.png");
        if (bl != null) logo.setImageBitmap(bl);
        FrameLayout.LayoutParams lpg = new FrameLayout.LayoutParams(-2, dp(retrato ? 30 : 32), Gravity.TOP | Gravity.START);
        lpg.setMargins(dp(ph), dp(retrato ? 16 : 14), 0, 0);
        painel.addView(logo, lpg);
        divide.addView(painel, retrato ? new LinearLayout.LayoutParams(-1, 0, 1f) : new LinearLayout.LayoutParams(0, -1, 1f));

        String t0, s0;
        if (modo == MODO_REPARO) {
            t0 = Textos.t("REPARANDO OS DADOS DO JOGO");
            s0 = Textos.t("Arquivos faltando ou corrompidos foram encontrados. Só eles serão extraídos de novo das OBBs.");
        } else if (modo == MODO_CONFERIR) {
            t0 = Textos.t("VERIFICANDO OS DADOS DO JOGO");
            s0 = Textos.t("Conferindo cada arquivo com o CRC das OBBs. Só o que estiver errado será extraído de novo.");
        } else {
            t0 = Textos.t("PREPARANDO OS DADOS DO JOGO");
            s0 = Textos.t("Só na primeira vez: tirando os arquivos de dentro das OBBs (cerca de 7 GB). Deixe o app aberto.");
        }
        titulo = texto(t0, retrato ? 21 : 22, TINTA, anton);
        titulo.setLetterSpacing(0.05f);
        col.addView(titulo);

        sub = texto(s0, 12, CINZA, fira);
        sub.setLineSpacing(0, 1.12f);
        sub.setPadding(0, dp(6), 0, 0);
        col.addView(sub);

        // ---- etapas: so texto (feito = verde, atual = preto, falta = cinza)
        LinearLayout etapas = new LinearLayout(a);
        etapas.setOrientation(LinearLayout.HORIZONTAL);
        etapas.setGravity(Gravity.CENTER_VERTICAL);
        nomesEtapas = new String[] { Textos.t("LER"), Textos.t("CONFERIR"), Textos.t("EXTRAIR") };
        for (int i = 0; i < 3; i++) {
            if (i > 0) {
                View risco = new View(a);
                risco.setBackgroundColor(0xFFC9CDC2);
                LinearLayout.LayoutParams lr = new LinearLayout.LayoutParams(dp(18), dp(1));
                lr.setMargins(dp(8), 0, dp(8), 0);
                etapas.addView(risco, lr);
            }
            TextView c = texto("", 10.5f, CINZA_CLARO, firaSemi);
            c.setLetterSpacing(0.12f);
            c.setSingleLine(true);
            chips[i] = c;
            etapas.addView(c);
        }
        LinearLayout.LayoutParams lpe = new LinearLayout.LayoutParams(-1, -2);
        lpe.topMargin = dp(12);
        col.addView(etapas, lpe);
        pintaEtapas(-1, false);

        // ---- % grande + bytes
        LinearLayout linha = new LinearLayout(a);
        linha.setGravity(Gravity.BOTTOM);
        pct = texto("0%", retrato ? 32 : 34, TINTA, anton);
        pct.setIncludeFontPadding(false);
        linha.addView(pct, new LinearLayout.LayoutParams(0, -2, 1f));
        bytes = texto("", 12, CINZA, Typeface.MONOSPACE);
        bytes.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        bytes.setGravity(Gravity.END);
        linha.addView(bytes, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams lpp = new LinearLayout.LayoutParams(-1, -2);
        lpp.topMargin = dp(12);
        col.addView(linha, lpp);

        // ---- barra
        barra = new Barra(a, dens);
        LinearLayout.LayoutParams lpb = new LinearLayout.LayoutParams(-1, dp(14));
        lpb.topMargin = dp(6);
        col.addView(barra, lpb);

        // ---- numeros
        statsBox = new LinearLayout(a);
        statsBox.setOrientation(LinearLayout.HORIZONTAL);
        vArq = celula(statsBox, Textos.t("ARQUIVOS"), 1.5f);
        vVel = celula(statsBox, Textos.t("VELOCIDADE"), 1f);
        vResta = celula(statsBox, Textos.t("RESTANTE"), 1f);
        LinearLayout.LayoutParams lps = new LinearLayout.LayoutParams(-1, -2);
        lps.topMargin = dp(10);
        col.addView(statsBox, lps);

        atual = texto("", 10.5f, CINZA_CLARO, Typeface.MONOSPACE);
        atual.setSingleLine(true);
        atual.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams lpa = new LinearLayout.LayoutParams(-1, -2);
        lpa.topMargin = dp(8);
        col.addView(atual, lpa);

        rodapeBox = new View(a);                       // sem rodape: o subtitulo ja pede para manter o app aberto

        // ---- botoes (so no fim)
        botoes = new LinearLayout(a);
        botoes.setOrientation(LinearLayout.HORIZONTAL);
        botoes.setVisibility(View.GONE);
        LinearLayout.LayoutParams lpbt = new LinearLayout.LayoutParams(-1, -2);
        lpbt.topMargin = dp(14);
        col.addView(botoes, lpbt);

        // entrada do painel
        painel.setAlpha(0f);
        painel.setTranslationX(retrato ? 0 : dp(24));
        painel.setTranslationY(retrato ? dp(24) : 0);
        painel.animate().alpha(1f).translationX(0).translationY(0).setDuration(380).setStartDelay(120).start();

        if (!artes.isEmpty()) {
            mostraArte(artes.get(0));
            proxArte = 1 % artes.size();
            h.postDelayed(troca, TROCA_ARTE_MS);
        }
    }

    private GradientDrawable quadradoOval(int cor) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(cor);
        return g;
    }

    private TextView celula(LinearLayout pai, String rotulo, float peso) {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        TextView r = texto(rotulo, 9.5f, CINZA_CLARO, firaSemi);
        r.setLetterSpacing(0.12f);
        c.addView(r);
        TextView v = texto("—", 13, TINTA, Typeface.MONOSPACE);
        v.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        v.setSingleLine(true);
        c.addView(v);
        pai.addView(c, new LinearLayout.LayoutParams(0, -2, peso));
        return v;
    }

    private ImageView novaImagem() {
        ImageView v = new ImageView(a);
        v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        v.setLayoutParams(new FrameLayout.LayoutParams(-1, -1));
        return v;
    }

    private void pulsa(View v) {
        ObjectAnimator o = ObjectAnimator.ofFloat(v, View.ALPHA, 1f, 0.2f);
        o.setDuration(750);
        o.setRepeatMode(ObjectAnimator.REVERSE);
        o.setRepeatCount(ObjectAnimator.INFINITE);
        o.start();
        animadores.add(o);
    }

    // ------------------------------------------------------------------ arte

    private final Runnable troca = new Runnable() {
        @Override public void run() {
            if (parado || erroAtivo || raiz == null || !raiz.isAttachedToWindow()) return;
            mostraArte(artes.get(proxArte));
            proxArte = (proxArte + 1) % artes.size();
            h.postDelayed(this, TROCA_ARTE_MS);
        }
    };

    /** fusao para a nova arte + zoom lento (Ken Burns) enquanto ela fica na tela */
    private void mostraArte(String asset) {
        Bitmap bm = bitmap(asset);
        if (bm == null) return;
        final ImageView entra = frenteA ? imgB : imgA, sai = frenteA ? imgA : imgB;
        frenteA = !frenteA;
        entra.setImageBitmap(bm);
        entra.setScaleX(1f); entra.setScaleY(1f);
        entra.setAlpha(0f);
        entra.animate().alpha(1f).setDuration(900).start();
        ObjectAnimator z = ObjectAnimator.ofPropertyValuesHolder(entra,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.09f),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.09f));
        z.setDuration(TROCA_ARTE_MS + 4000);
        z.setInterpolator(new LinearInterpolator());
        z.start();
        for (java.util.Iterator<ObjectAnimator> it = animadores.iterator(); it.hasNext(); ) if (!it.next().isStarted()) it.remove();
        animadores.add(z);
        sai.animate().alpha(0f).setDuration(900).withEndAction(new Runnable() {
            @Override public void run() { if (sai.getAlpha() == 0f) sai.setImageDrawable(null); }
        }).start();
    }

    // ------------------------------------------------------------------ etapas

    /** ativa = etapa atual (-1 nenhuma); concluido = todas marcadas como feitas */
    private void pintaEtapas(int ativa, boolean concluido) {
        for (int i = 0; i < 3; i++) {
            TextView c = chips[i];
            boolean feita = concluido || i < ativa, agora = !concluido && i == ativa;
            c.setTextColor(feita ? VERDE_ESC : agora ? TINTA : CINZA_CLARO);
            c.setText((feita ? "\u2713" : String.valueOf(i + 1)) + "  " + nomesEtapas[i]);
        }
    }

    private void entraFase(int fase) {
        faseAtual = fase;
        pintaEtapas(fase, false);
        ultT = 0; ultFeito = 0; vel = 0;
        barra.indeterminada(fase == ExtratorObb.LENDO);
        if (fase == ExtratorObb.LENDO) {
            atual.setText(Textos.t("lendo as OBBs..."));
        } else if (fase == ExtratorObb.CONFERINDO) {
            atual.setText(Textos.t("conferindo os arquivos..."));
        }
    }

    // ------------------------------------------------------------------ progresso

    void andamento(int fase, long feito, long total, int arq, int totArq, String nome) {
        if (parado || erroAtivo) return;
        if (fase != faseAtual) entraFase(fase);
        float fr = total > 0 ? Math.min(1f, (float) feito / total) : 0f;
        barra.define(fr);
        if (fase == ExtratorObb.LENDO) { pct.setText("···"); return; }
        pct.setText((int) (fr * 100) + "%");

        // so mostra velocidade/tempo quando houve leitura de verdade (extrair, ou conferencia profunda)
        boolean pesado = fase == ExtratorObb.EXTRAINDO || modo == MODO_CONFERIR;
        long agora = SystemClock.elapsedRealtime();
        if (pesado) {
            bytes.setText(bytesFmt(feito) + " / " + bytesFmt(total));
            if (ultT != 0 && agora > ultT) {
                double inst = (feito - ultFeito) * 1000.0 / (agora - ultT);
                vel = vel == 0 ? inst : vel * 0.85 + inst * 0.15;
            }
            ultT = agora; ultFeito = feito;
            vVel.setText(vel > 0 ? String.format(Locale.getDefault(), "%.0f MB/s", vel / 1e6) : "—");
            vResta.setText(vel > 1e5 && fr > 0.005f ? tempoFmt((long) ((total - feito) / vel)) : "—");
            vArq.setText(String.format(Locale.getDefault(), "%d / %d", arq, totArq));
            if (nome != null && nome.length() > 0) atual.setText("\u203A " + nome);
        } else {
            bytes.setText("");
            vArq.setText(String.format(Locale.getDefault(), "%d / %d", arq, totArq));
            vVel.setText("—"); vResta.setText("—");
        }
    }

    // ------------------------------------------------------------------ fim

    private void paraAnimacoes() {
        for (ObjectAnimator o : animadores) o.cancel();
        animadores.clear();
        barra.anima(false);
    }

    /** terminou bem: mostra o resumo e um botao */
    void concluido(ExtratorObb.Resumo r, String botaoTxt, final Runnable acao) {
        paraAnimacoes();
        pintaEtapas(2, true);
        barra.indeterminada(false);
        barra.define(1f);
        pct.setText("100%");
        if (r.pendentes() == 0 && r.refeitos == 0) {
            titulo.setText(Textos.t("DADOS CONFERIDOS"));
            sub.setText(Textos.f("Nenhum arquivo faltando ou corrompido (%d arquivos conferidos).", r.total));
        } else {
            titulo.setText(Textos.t("REPARO CONCLUÍDO"));
            sub.setText(Textos.f("Arquivos refeitos: %d  (faltando: %d  ·  tamanho errado: %d  ·  corrompidos: %d)",
                    r.refeitos, r.faltando, r.tamanhoErrado, r.corrompidos));
        }
        sub.setTextColor(CINZA);
        statsBox.setVisibility(View.GONE);
        atual.setVisibility(View.GONE);
        rodapeBox.setVisibility(View.GONE);
        bytes.setText("");
        botoes.removeAllViews();
        Button ok = botao(botaoTxt, true);
        botoes.addView(ok, new LinearLayout.LayoutParams(-1, -2));
        botoes.setVisibility(View.VISIBLE);
        ok.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { parar(); acao.run(); } });
        ok.requestFocus();
    }

    /** falhou: arte vermelha, mensagem e dois botoes */
    void erro(String msg, final Runnable tenta, final Runnable volta) {
        erroAtivo = true;
        paraAnimacoes();
        barra.indeterminada(false);
        barra.alerta(true);
        titulo.setText(Textos.t("NÃO FOI POSSÍVEL PREPARAR"));
        titulo.setTextColor(ALERTA);
        sub.setText(msg);
        sub.setTextColor(ALERTA);
        statsBox.setVisibility(View.GONE);
        atual.setVisibility(View.GONE);
        rodapeBox.setVisibility(View.GONE);
        bytes.setText("");
        mostraArte("extracao/alerta.jpg");
        botoes.removeAllViews();
        Button t = botao(Textos.t("Tentar de novo"), true), v = botao(Textos.t("Voltar"), false);
        LinearLayout.LayoutParams m = new LinearLayout.LayoutParams(0, -2, 1f);
        m.rightMargin = dp(8);
        botoes.addView(v, m);
        LinearLayout.LayoutParams m2 = new LinearLayout.LayoutParams(0, -2, 1f);
        botoes.addView(t, m2);
        botoes.setVisibility(View.VISIBLE);
        t.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View x) { parar(); tenta.run(); } });
        v.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View x) { parar(); volta.run(); } });
        t.requestFocus();
    }

    /** chame ao sair da tela: para a troca de arte e as animacoes */
    void parar() {
        parado = true;
        h.removeCallbacks(troca);
        paraAnimacoes();
    }

    // ------------------------------------------------------------------ botao (estilo da lista do menu)

    private Button botao(String txt, boolean principal) {
        Button b = new Button(a);
        b.setText(txt);
        b.setAllCaps(false);
        b.setTextSize(principal ? 16 : 14);
        b.setTypeface(fira);
        b.setGravity(Gravity.CENTER);
        b.setStateListAnimator(null);
        b.setMinWidth(0); b.setMinimumWidth(0);
        b.setMinHeight(0); b.setMinimumHeight(0);
        b.setPadding(dp(14), dp(10), dp(14), dp(10));
        b.setTextColor(new android.content.res.ColorStateList(
                new int[][] { { android.R.attr.state_pressed }, { android.R.attr.state_focused }, {} },
                new int[] { Color.WHITE, Color.WHITE, principal ? Color.WHITE : TINTA }));
        android.graphics.drawable.StateListDrawable st = new android.graphics.drawable.StateListDrawable();
        st.addState(new int[] { android.R.attr.state_pressed }, quadrado(dens, VERDE_ESC, TINTA, 2));
        st.addState(new int[] { android.R.attr.state_focused }, quadrado(dens, VERDE, TINTA, 2));
        st.addState(new int[] {}, principal ? quadrado(dens, VERDE, TINTA, 2) : quadrado(dens, Color.WHITE, TINTA, 2));
        b.setBackground(st);
        b.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, android.view.MotionEvent ev) {
                int m = ev.getActionMasked();
                if (m == android.view.MotionEvent.ACTION_DOWN) v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(90).start();
                else if (m == android.view.MotionEvent.ACTION_UP || m == android.view.MotionEvent.ACTION_CANCEL)
                    v.animate().scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(new OvershootInterpolator(3f)).start();
                return false;
            }
        });
        return b;
    }

    // ------------------------------------------------------------------ barra listrada

    /** Barra quadrada com borda de tinta, enchimento verde com listras diagonais andando e marcas a cada 10%. */
    private static final class Barra extends View {
        private final float dens;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float alvo, mostra;
        private boolean indet = true, alerta, anima = true;

        Barra(Activity a, float dens) { super(a); this.dens = dens; }

        void define(float f) { alvo = Math.max(0f, Math.min(1f, f)); invalidate(); }
        void indeterminada(boolean b) { indet = b; invalidate(); }
        void alerta(boolean b) { alerta = b; invalidate(); }
        void anima(boolean b) { anima = b; invalidate(); }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), hh = getHeight(), b = 2 * dens;
            long t = SystemClock.uptimeMillis();
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.WHITE);
            c.drawRect(0, 0, w, hh, p);

            mostra += (alvo - mostra) * 0.18f;
            if (Math.abs(alvo - mostra) < 0.0005f) mostra = alvo;
            float interno = w - 2 * b;
            float fw, x0;
            if (indet) {
                fw = interno * 0.28f;
                float ph = (t % 1600) / 1600f;                       // vai e volta
                float tri = ph < 0.5f ? ph * 2 : (1 - ph) * 2;
                x0 = b + (interno - fw) * tri;
            } else {
                fw = interno * mostra;
                x0 = b;
            }
            if (fw > 0) {
                p.setColor(alerta ? ALERTA : VERDE);
                c.drawRect(x0, b, x0 + fw, hh - b, p);
                c.save();
                c.clipRect(x0, b, x0 + fw, hh - b);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(5 * dens);
                p.setColor(alerta ? 0x33000000 : 0x2E000000);
                float passo = 14 * dens;
                float off = anima ? (t / 35) % (int) passo : 0;
                for (float x = x0 - hh - passo + off; x < x0 + fw + hh; x += passo) c.drawLine(x, hh, x + hh, 0, p);
                c.restore();
            }
            // borda de tinta
            p.setStrokeWidth(b);
            p.setColor(TINTA);
            c.drawRect(b / 2, b / 2, w - b / 2, hh - b / 2, p);
            if (anima) postInvalidateOnAnimation();
        }
    }
}
