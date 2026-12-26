package com.nvidia.forge;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Build;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

/**
 * Estilo de menu "Xbox 360": a tela de titulo do MGS3 HD Collection do Xbox 360 refeita num
 * unico View. Fundo cinza claro com respingos brancos a esquerda e degrade branco no pe, logo
 * no alto, "1964" grande, subtitulo, resumo justificado, arte do Snake e da Boss a direita e,
 * embaixo, os botoes do controle (A, X, Y, B) com o texto de cada acao.
 *
 * Tudo e desenhado em coordenadas de uma tela 1920x1080 de referencia, multiplicadas por
 * s = altura / 1080. A esquerda (texto, logo, respingos) fica colada na borda esquerda; a arte
 * e os botoes ficam colados na direita, entao telas mais largas so ganham espaco no meio.
 * Toque em um botao, ou use o botao correspondente do controle fisico.
 */
final class PainelX360 extends View {

    interface Acoes {
        void jogar();
        void ajustes();
        void mods();
        void saves();
    }

    private static final int FUNDO = 0xFFE5E3E6, PE = 0xFFF9F9F9, TINTA = 0xFF0A0A0A;

    private static final String P1 = "The origin of the Metal Gear series begins in 1964 at the height of the Cold War. "
            + "Naked Snake-the man who would later become the legendary soldier known as Big Boss-heads into "
            + "Soviet territory to help the scientist Sokolov defect to the West. However, the mission ends in "
            + "failure when Snake's mentor, a female soldier known as The Boss unexpectedly defects to the Soviet Union";
    private static final String P2 = "The fate of the world hanging in the balance, Snake is forced to question the true "
            + "meaning of \u201Cloyalty\u201D, as he embarks on a lone mission to kill his former mentor.";

    private static final class Item {
        final String letra, rotulo;
        final int claro, base, escuro, corLetra;
        final RectF area = new RectF();
        float xGlifo, larguraTexto;
        Shader esfera, brilho;

        Item(String letra, String rotulo, int claro, int base, int escuro, int corLetra) {
            this.letra = letra; this.rotulo = rotulo;
            this.claro = claro; this.base = base; this.escuro = escuro; this.corLetra = corLetra;
        }
    }

    private final Item[] itens = {
        new Item("A", "Start Game", 0xFF8BD66B, 0xFF2F9A2F, 0xFF145018, 0xFFD6F5C6),
        new Item("X", "Settings", 0xFF8FB4F2, 0xFF2F63C9, 0xFF142C6E, 0xFFD3E3FF),
        new Item("Y", "Mods & Localization", 0xFFFFD66B, 0xFFE0951A, 0xFF8C5008, 0xFFFFF0C8),
        new Item("B", "Save Files", 0xFFF0807F, 0xFFC62828, 0xFF6B0F14, 0xFFFFD2D2),
    };

    private final Acoes acoes;
    private final Bitmap padrao, arte, logo;
    private final String subtitulo, rodape;

    private final Paint pBmp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint pDegrade = new Paint();
    private final Paint pGlifo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pDestaque = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pAno = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pSub = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pRodape = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pLetra = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pRotulo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pRotuloLinha = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint pCorpo = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    private final RectF dstPadrao = new RectF(), dstArte = new RectF(), dstLogo = new RectF(), brilhoR = new RectF();
    private StaticLayout lay1, lay2;
    private float s = 1f, cyPrompts, diametro, rodapeX, rodapeY;
    private int apertado = -1;

    PainelX360(Context c, Bitmap padrao, Bitmap arte, Bitmap logo, Typeface fonteBotoes,
               String subtitulo, String rodape, Acoes acoes) {
        super(c);
        this.padrao = padrao; this.arte = arte; this.logo = logo;
        this.subtitulo = subtitulo; this.rodape = rodape; this.acoes = acoes;
        setFocusable(true);
        setFocusableInTouchMode(true);

        Typeface sans = Typeface.create("sans-serif", Typeface.NORMAL);
        pAno.setTypeface(sans); pAno.setColor(TINTA);
        pSub.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL)); pSub.setColor(TINTA);
        pRodape.setTypeface(sans); pRodape.setColor(0xFF7A7A7E);
        pCorpo.setTypeface(sans); pCorpo.setColor(0xFF141414);
        pLetra.setTypeface(fonteBotoes); pLetra.setTextAlign(Paint.Align.CENTER);
        pRotulo.setTypeface(fonteBotoes); pRotulo.setColor(0xFFFFFFFF);
        pRotuloLinha.setTypeface(fonteBotoes); pRotuloLinha.setColor(0xFF4A4A50);
        pRotuloLinha.setStyle(Paint.Style.STROKE); pRotuloLinha.setStrokeJoin(Paint.Join.ROUND);
        pDestaque.setColor(0x22000000);
    }

    // ------------------------------------------------------------------ medidas

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (w <= 0 || h <= 0) return;
        s = h / 1080f;

        pDegrade.setShader(new LinearGradient(0, h * 0.778f, 0, h, 0x00F9F9F9, PE, Shader.TileMode.CLAMP));

        // respingos: colados na esquerda, na altura da tela
        if (padrao != null) dstPadrao.set(0, 0, padrao.getWidth() * (h / (float) padrao.getHeight()), h);
        // arte: colada na direita (o que sobra de largura vai para o meio)
        float extra = Math.max(0f, w - 1920f * s);
        if (arte != null) {
            float ah = 893f * s, aw = arte.getWidth() * ah / arte.getHeight();
            dstArte.set(304f * s + extra, 21f * s, 304f * s + extra + aw, 21f * s + ah);
        }
        if (logo != null) {
            float lw = 545f * s, lh = logo.getHeight() * lw / logo.getWidth();
            dstLogo.set(135f * s, 72f * s, 135f * s + lw, 72f * s + lh);
        }

        pAno.setTextSize(118f * s);
        pSub.setTextSize(35f * s);
        pRodape.setTextSize(20f * s);
        rodapeX = 60f * s; rodapeY = 1052f * s;

        pCorpo.setTextSize(24f * s);
        int largura = Math.max(1, Math.round(760f * s));
        lay1 = paragrafo(P1, largura);
        lay2 = paragrafo(P2, largura);

        // botoes do controle: alinhados a direita
        diametro = 46f * s;
        float gap = 10f * s, espaco = 40f * s;
        pRotulo.setTextSize(30f * s);
        pRotuloLinha.setTextSize(30f * s);
        pRotuloLinha.setStrokeWidth(5f * s);
        float total = 0f;
        for (Item it : itens) {
            it.larguraTexto = pRotulo.measureText(it.rotulo);
            total += diametro + gap + it.larguraTexto;
        }
        total += espaco * (itens.length - 1);
        float x = Math.max(40f * s, w - 70f * s - total);
        cyPrompts = 978f * s;
        float r = diametro / 2f;
        for (Item it : itens) {
            it.xGlifo = x;
            float larg = diametro + gap + it.larguraTexto;
            it.area.set(x - 16f * s, cyPrompts - 54f * s, x + larg + 16f * s, cyPrompts + 54f * s);
            float cx = x + r;
            it.esfera = new RadialGradient(cx - r * 0.25f, cyPrompts - r * 0.35f, r * 1.5f,
                    new int[] { it.claro, it.base, it.escuro }, new float[] { 0f, 0.55f, 1f }, Shader.TileMode.CLAMP);
            it.brilho = new LinearGradient(0, cyPrompts - r * 0.92f, 0, cyPrompts + r * 0.05f,
                    0x88FFFFFF, 0x10FFFFFF, Shader.TileMode.CLAMP);
            x += larg + espaco;
        }
    }

    private StaticLayout paragrafo(String txt, int largura) {
        StaticLayout.Builder b = StaticLayout.Builder.obtain(txt, 0, txt.length(), pCorpo, largura)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, 1.12f)
                .setIncludePad(false);
        if (Build.VERSION.SDK_INT >= 26) b.setJustificationMode(Layout.JUSTIFICATION_MODE_INTER_WORD);
        return b.build();
    }

    // ------------------------------------------------------------------ desenho

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0 || lay1 == null) return;

        c.drawColor(FUNDO);
        c.drawRect(0, h * 0.778f, w, h, pDegrade);
        if (padrao != null) c.drawBitmap(padrao, null, dstPadrao, pBmp);
        if (arte != null) c.drawBitmap(arte, null, dstArte, pBmp);
        if (logo != null) c.drawBitmap(logo, null, dstLogo, pBmp);

        c.drawText("1964", 140f * s, 470f * s, pAno);
        c.drawText(subtitulo, 147f * s, 514f * s, pSub);

        float topo1 = 556f * s - lay1.getLineBaseline(0);
        c.save();
        c.translate(145f * s, topo1);
        lay1.draw(c);
        c.restore();
        float topo2 = topo1 + lay1.getHeight() + 30f * s;
        c.save();
        c.translate(145f * s, topo2);
        lay2.draw(c);
        c.restore();

        c.drawText(rodape, rodapeX, rodapeY, pRodape);

        for (int i = 0; i < itens.length; i++) desenhaItem(c, itens[i], i == apertado);
    }

    private void desenhaItem(Canvas c, Item it, boolean marcado) {
        if (marcado) c.drawRoundRect(it.area, 18f * s, 18f * s, pDestaque);
        float r = diametro / 2f, cx = it.xGlifo + r, cy = cyPrompts;

        pGlifo.setShader(null);
        pGlifo.setColor(0xFF1E1E1E);
        c.drawCircle(cx, cy, r, pGlifo);
        pGlifo.setShader(it.esfera);
        c.drawCircle(cx, cy, r - 2.2f * s, pGlifo);
        pGlifo.setShader(it.brilho);
        brilhoR.set(cx - r * 0.68f, cy - r * 0.92f, cx + r * 0.68f, cy + r * 0.05f);
        c.drawOval(brilhoR, pGlifo);
        pGlifo.setShader(null);

        pLetra.setTextSize(diametro * 0.62f);
        pLetra.setColor(it.corLetra);
        Paint.FontMetrics fm = pLetra.getFontMetrics();
        c.drawText(it.letra, cx, cy - (fm.ascent + fm.descent) / 2f, pLetra);

        float tx = it.xGlifo + diametro + 10f * s;
        Paint.FontMetrics fr = pRotulo.getFontMetrics();
        float ty = cy - (fr.ascent + fr.descent) / 2f;
        c.drawText(it.rotulo, tx, ty, pRotuloLinha);
        c.drawText(it.rotulo, tx, ty, pRotulo);
    }

    // ------------------------------------------------------------------ entrada

    private int achaItem(float x, float y) {
        for (int i = 0; i < itens.length; i++) if (itens[i].area.contains(x, y)) return i;
        return -1;
    }

    private void dispara(int i) {
        switch (i) {
            case 0: acoes.jogar(); break;
            case 1: acoes.ajustes(); break;
            case 2: acoes.mods(); break;
            case 3: acoes.saves(); break;
            default: break;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                apertado = achaItem(e.getX(), e.getY());
                invalidate();
                return apertado >= 0;
            case MotionEvent.ACTION_MOVE:
                if (apertado >= 0 && achaItem(e.getX(), e.getY()) != apertado) { apertado = -1; invalidate(); }
                return true;
            case MotionEvent.ACTION_UP: {
                int solto = achaItem(e.getX(), e.getY());
                int quem = apertado;
                apertado = -1;
                invalidate();
                if (quem >= 0 && quem == solto) { performClick(); dispara(quem); }
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                apertado = -1;
                invalidate();
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    /** botoes do controle fisico: A joga, X ajustes, Y mods, B arquivos de save */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent ev) {
        if (ev.getRepeatCount() == 0) {
            switch (keyCode) {
                case KeyEvent.KEYCODE_BUTTON_A:
                case KeyEvent.KEYCODE_BUTTON_START:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_DPAD_CENTER:
                    dispara(0); return true;
                case KeyEvent.KEYCODE_BUTTON_X: dispara(1); return true;
                case KeyEvent.KEYCODE_BUTTON_Y: dispara(2); return true;
                case KeyEvent.KEYCODE_BUTTON_B: dispara(3); return true;
                default: break;
            }
        }
        return super.onKeyDown(keyCode, ev);
    }
}
