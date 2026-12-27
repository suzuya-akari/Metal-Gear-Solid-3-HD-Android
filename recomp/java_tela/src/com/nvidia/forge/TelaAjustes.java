package com.nvidia.forge;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

/**
 * Tela de ajustes, no visual do codec do MGS3: fundo escuro esverdeado, cartoes
 * com borda fina, destaque verde. Responsiva: conteudo centrado com largura
 * maxima, rolagem quando a altura nao cabe, e o seletor desce para baixo do texto
 * em telas estreitas. Barra de baixo (Voltar / Salvar) sempre visivel.
 *
 * Nada e gravado ate "Salvar"; "Voltar" descarta.
 */
final class TelaAjustes {
    static final int FUNDO = 0xFF070B09, CARTAO = 0xF0101714, BORDA = 0xFF20302A;
    static final int VERDE = 0xFF7FD6A0, VERDE_ESCURO = 0xFF1C3A2A, TEXTO = 0xFFE8EFEB, TEXTO2 = 0xFF95A59D;

    interface AoSair { void saiu(); }

    private final Activity a;
    private final float dens;
    private final boolean estreita;

    // valores em edicao
    private int fps;
    private boolean tela43;
    private boolean esticar, ultrawide, vibrar, medidor, pulo, vertical;
    private String resolucao;
    private String controles;
    private int opacidade;
    private int lsfg, lsfgFluxo;

    // ---- Lossless.dll (o do usuario, copiado da instalacao do Lossless Scaling no PC)
    static final int PEDIDO_EXPORT_SAVE = 0x5345;
    static final int PEDIDO_IMPORT_SAVE = 0x5349;
    static boolean aplicaSplashRandom(android.content.Context ctx, ImageView iv, boolean vertical) {
        String dir = vertical ? "splash/v" : "splash/h";
        try {
            String[] all = ctx.getAssets().list(dir);
            if (all != null && all.length > 0) {
                java.util.List<String> imgs = new java.util.ArrayList<>();
                for (String n : all) {
                    String ln = n.toLowerCase(java.util.Locale.US);
                    if (ln.endsWith(".jpg") || ln.endsWith(".jpeg") || ln.endsWith(".png") || ln.endsWith(".webp")) {
                        imgs.add(n);
                    }
                }
                if (!imgs.isEmpty()) {
                    String pick = imgs.get(new java.util.Random().nextInt(imgs.size()));
                    java.io.InputStream in = ctx.getAssets().open(dir + "/" + pick);
                    android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeStream(in);
                    in.close();
                    if (bm != null) {
                        iv.setImageBitmap(bm);
                        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                        return true;
                    }
                }
            }
        } catch (Exception ignored) { }
        int arte = ctx.getResources().getIdentifier("splash", "drawable", ctx.getPackageName());
        if (arte != 0) {
            iv.setImageResource(arte);
            return true;
        }
        return false;
    }

    private static TextView statusSave;

    private static java.io.File pastaSaves(android.content.Context c) {
        java.io.File d = c.getExternalFilesDir(null);
        return d == null ? null : new java.io.File(d, "saveData/Documents/mgs3_savedata");
    }

    private static int contaArquivos(java.io.File dir) {
        java.io.File[] list = dir.listFiles();
        if (list == null) return 0;
        int n = 0;
        for (java.io.File f : list) n += f.isDirectory() ? contaArquivos(f) : 1;
        return n;
    }

    private static void pedirExportSave(Activity a) {
        java.io.File p = pastaSaves(a);
        if (p == null || !p.isDirectory() || contaArquivos(p) == 0) {
            if (statusSave != null) statusSave.setText(Textos.t("Nenhum save encontrado."));
            return;
        }
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        i.setType("application/zip");
        i.putExtra(android.content.Intent.EXTRA_TITLE, "mgs3_savedata.zip");
        try { a.startActivityForResult(i, PEDIDO_EXPORT_SAVE); }
        catch (Exception e) { android.widget.Toast.makeText(a, Textos.f("Falha no save: %s", e.getMessage()), android.widget.Toast.LENGTH_LONG).show(); }
    }

    private static void pedirImportSave(Activity a) {
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(android.content.Intent.EXTRA_ALLOW_MULTIPLE, true);
        try { a.startActivityForResult(i, PEDIDO_IMPORT_SAVE); }
        catch (Exception e) { android.widget.Toast.makeText(a, Textos.f("Falha no save: %s", e.getMessage()), android.widget.Toast.LENGTH_LONG).show(); }
    }

    private static int zipDir(java.io.File root, java.io.File cur, java.util.zip.ZipOutputStream zos, byte[] buf) throws Exception {
        java.io.File[] list = cur.listFiles();
        if (list == null) return 0;
        int n = 0;
        String base = root.getCanonicalPath() + java.io.File.separator;
        for (java.io.File f : list) {
            if (f.isDirectory()) {
                n += zipDir(root, f, zos, buf);
            } else {
                String rel = f.getCanonicalPath().substring(base.length()).replace('\\', '/');
                zos.putNextEntry(new java.util.zip.ZipEntry(rel));
                try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                    int r;
                    while ((r = in.read(buf)) > 0) zos.write(buf, 0, r);
                }
                zos.closeEntry();
                n++;
            }
        }
        return n;
    }

    static void exportaSave(Activity a, android.net.Uri u) {
        try {
            java.io.File p = pastaSaves(a);
            if (p == null || !p.isDirectory()) {
                if (statusSave != null) statusSave.setText(Textos.t("Nenhum save encontrado."));
                return;
            }
            int n;
            try (java.io.OutputStream os = a.getContentResolver().openOutputStream(u);
                 java.util.zip.ZipOutputStream zos = new java.util.zip.ZipOutputStream(os)) {
                n = zipDir(p, p, zos, new byte[8192]);
            }
            if (statusSave != null) statusSave.setText(Textos.f("Exportado (%d arquivos).", n));
        } catch (Exception e) {
            if (statusSave != null) statusSave.setText(Textos.f("Falha no save: %s", e.getMessage()));
        }
    }

    private static String nomeArquivoUri(android.content.Context c, android.net.Uri u) {
        try (android.database.Cursor cur = c.getContentResolver().query(
                u, new String[]{ android.provider.OpenableColumns.DISPLAY_NAME }, null, null, null)) {
            if (cur != null && cur.moveToFirst()) {
                String s = cur.getString(0);
                if (s != null && !s.isEmpty()) return new java.io.File(s).getName();
            }
        } catch (Exception ignored) {}
        return "save_importado";
    }

    /** Entry point for the file picker: Steam pairs are converted, anything else imports as before. */
    static void importaSave(Activity a, android.content.Intent dados) {
        java.util.List<android.net.Uri> uris = new java.util.ArrayList<>();
        android.content.ClipData clip = dados.getClipData();
        if (clip != null) for (int i = 0; i < clip.getItemCount(); i++) uris.add(clip.getItemAt(i).getUri());
        else if (dados.getData() != null) uris.add(dados.getData());
        try {
            java.util.List<byte[]> index = new java.util.ArrayList<>(), data = new java.util.ArrayList<>();
            for (android.net.Uri u : uris) {
                byte[] b = lePequeno(a, u);
                if (b == null) continue;
                if (b.length == SteamSave.MC) data.add(b);
                else if (SteamSave.isIndex(b)) index.add(b);
            }
            if (index.isEmpty() && data.isEmpty()) {
                for (android.net.Uri u : uris) importaSave(a, u);
                return;
            }
            java.io.File root = pastaSaves(a);
            if (root == null) throw new java.io.IOException("storage null");
            int feitos = 0;
            for (byte[] mc : data) {
                for (byte[] ix : index) {
                    SteamSave s = SteamSave.convert(mc, ix);
                    if (s == null) continue;
                    gravaSlot(root, s);
                    feitos++;
                    break;
                }
            }
            avisa(a, feitos > 0 ? "Converted and imported " + feitos + " Steam save(s)."
                    : "Steam save: select the _ data file AND its STE file together.");
        } catch (Exception e) {
            avisa(a, Textos.f("Falha no save: %s", e.getMessage()));
        }
    }

    private static void avisa(Activity a, String s) {
        if (statusSave != null) statusSave.setText(s);
        android.widget.Toast.makeText(a, s, android.widget.Toast.LENGTH_LONG).show();
    }

    /** file contents, or null if it is bigger than any single save file */
    private static byte[] lePequeno(Activity a, android.net.Uri u) throws Exception {
        try (java.io.InputStream in = a.getContentResolver().openInputStream(u)) {
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int r;
            while ((r = in.read(buf)) > 0) {
                o.write(buf, 0, r);
                if (o.size() > SteamSave.MC) return null;
            }
            return o.toByteArray();
        }
    }

    private static void gravaSlot(java.io.File root, SteamSave s) throws java.io.IOException {
        for (int idx = 1; idx <= 32; idx++) {
            String nome = String.format(java.util.Locale.US, "BESLES-820421G%06d", idx);
            java.io.File slot = new java.io.File(root, nome);
            if (slot.exists()) continue;
            if (!slot.mkdirs()) throw new java.io.IOException("cannot create " + nome);
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(new java.io.File(slot, s.name))) { o.write(s.data); }
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(new java.io.File(slot, nome))) { o.write(s.name.getBytes("US-ASCII")); }
            return;
        }
        throw new java.io.IOException("all 32 save slots are full");
    }

    static void importaSave(Activity a, android.net.Uri u) {
        try {
            java.io.File root = pastaSaves(a);
            if (root == null) throw new java.io.IOException("storage null");
            root.mkdirs();
            byte[] hdr = new byte[4];
            int hn = 0;
            try (java.io.InputStream in = a.getContentResolver().openInputStream(u)) {
                if (in != null) hn = in.read(hdr);
            }
            boolean isZip = (hn == 4 && hdr[0] == 0x50 && hdr[1] == 0x4b && hdr[2] == 0x03 && hdr[3] == 0x04);
            int n = 0;
            byte[] buf = new byte[8192];
            if (isZip) {
                String rootCanon = root.getCanonicalPath() + java.io.File.separator;
                try (java.io.InputStream in = a.getContentResolver().openInputStream(u);
                     java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(in)) {
                    java.util.zip.ZipEntry ze;
                    while ((ze = zis.getNextEntry()) != null) {
                        if (ze.isDirectory()) { zis.closeEntry(); continue; }
                        String name = ze.getName().replace('\\', '/');
                        while (name.startsWith("/")) name = name.substring(1);
                        if (name.startsWith("mgs3_savedata/")) name = name.substring("mgs3_savedata/".length());
                        java.io.File out = new java.io.File(root, name);
                        if (!out.getCanonicalPath().startsWith(rootCanon)) throw new SecurityException("zip-slip");
                        if (out.getParentFile() != null) out.getParentFile().mkdirs();
                        try (java.io.FileOutputStream fos = new java.io.FileOutputStream(out)) {
                            int r;
                            while ((r = zis.read(buf)) > 0) fos.write(buf, 0, r);
                        }
                        zis.closeEntry();
                        n++;
                    }
                }
            } else {
                String slotName = null;
                for (int idx = 1; idx <= 32; idx++) {
                    String cand = String.format(java.util.Locale.US, "BESLES-820421G%06d", idx);
                    java.io.File cf = new java.io.File(root, cand);
                    if (!cf.exists()) { slotName = cand; break; }
                }
                if (slotName == null) {
                    if (statusSave != null) statusSave.setText("All 32 save slots are full. Delete one in Manage save files first.");
                    return;
                }
                java.io.File slot = new java.io.File(root, slotName);
                slot.mkdirs();
                String fname = nomeArquivoUri(a, u);
                if (fname == null || fname.trim().isEmpty()) fname = "save_data";
                java.io.File out = new java.io.File(slot, fname);
                try (java.io.InputStream in = a.getContentResolver().openInputStream(u);
                     java.io.FileOutputStream fos = new java.io.FileOutputStream(out)) {
                    int r;
                    while ((r = in.read(buf)) > 0) fos.write(buf, 0, r);
                }
                // Write the matching slot pointer file containing the imported save filename (no newline)
                if (!fname.equals(slotName)) {
                    java.io.File ptr = new java.io.File(slot, slotName);
                    try (java.io.FileOutputStream pf = new java.io.FileOutputStream(ptr)) {
                        pf.write(fname.getBytes("US-ASCII"));
                    }
                }
                n = 1;
                if (statusSave != null) statusSave.setText("Imported to " + slotName + " (" + fname + ").");
                return;
            }
            if (statusSave != null) statusSave.setText(Textos.f("Importado (%d arquivos).", n));
        } catch (Exception e) {
            if (statusSave != null) statusSave.setText(Textos.f("Falha no save: %s", e.getMessage()));
        }
    }

    private static long tamanhoPasta(java.io.File f) {
        if (f == null || !f.exists()) return 0;
        if (f.isFile()) return f.length();
        long sum = 0;
        java.io.File[] list = f.listFiles();
        if (list != null) {
            for (java.io.File c : list) sum += tamanhoPasta(c);
        }
        return sum;
    }

    private static boolean apagaRec(java.io.File f) {
        if (f == null || !f.exists()) return true;
        if (f.isDirectory()) {
            java.io.File[] list = f.listFiles();
            if (list != null) {
                for (java.io.File c : list) apagaRec(c);
            }
        }
        return f.delete();
    }

    static void abreGerenciadorSaves(final Activity a) {
        final java.io.File root = pastaSaves(a);
        if (root == null || !root.exists()) {
            new android.app.AlertDialog.Builder(a)
                    .setTitle("Manage save files")
                    .setMessage("No save folder found yet.")
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }
        java.io.File[] all = root.listFiles();
        final java.util.List<java.io.File> slots = new java.util.ArrayList<>();
        if (all != null) {
            for (java.io.File f : all) {
                if (f.isDirectory() && (f.getName().startsWith("BESLES") || f.getName().startsWith("BLUS") || f.getName().startsWith("BLES"))) {
                    slots.add(f);
                }
            }
        }
        java.util.Collections.sort(slots, new java.util.Comparator<java.io.File>() {
            @Override public int compare(java.io.File x, java.io.File y) { return x.getName().compareTo(y.getName()); }
        });
        if (slots.isEmpty()) {
            new android.app.AlertDialog.Builder(a)
                    .setTitle("Manage save files (0/32)")
                    .setMessage("No save slots found.")
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }
        final String[] labels = new String[slots.size()];
        java.text.SimpleDateFormat df = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US);
        for (int i = 0; i < slots.size(); i++) {
            java.io.File sf = slots.get(i);
            long kb = Math.max(1L, (tamanhoPasta(sf) + 1023L) / 1024L);
            int nf = contaArquivos(sf);
            labels[i] = sf.getName() + "  (" + nf + " files, " + kb + " KB)\n" + df.format(new java.util.Date(sf.lastModified()));
        }
        new android.app.AlertDialog.Builder(a)
                .setTitle("Manage save files (" + slots.size() + "/32) - Tap to delete")
                .setItems(labels, new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, final int idx) {
                        final java.io.File target = slots.get(idx);
                        new android.app.AlertDialog.Builder(a)
                                .setTitle("Delete save slot?")
                                .setMessage("Delete " + target.getName() + " permanently?")
                                .setNegativeButton("Cancel", null)
                                .setPositiveButton("Delete", new android.content.DialogInterface.OnClickListener() {
                                    @Override public void onClick(android.content.DialogInterface d2, int w) {
                                        boolean ok = apagaRec(target);
                                        if (statusSave != null) statusSave.setText(ok ? ("Deleted " + target.getName()) : ("Failed to delete " + target.getName()));
                                        abreGerenciadorSaves(a);
                                    }
                                })
                                .show();
                    }
                })
                .setNeutralButton("Delete all", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        new android.app.AlertDialog.Builder(a)
                                .setTitle("Delete ALL saves?")
                                .setMessage("Delete all " + slots.size() + " save slots permanently?")
                                .setNegativeButton("Cancel", null)
                                .setPositiveButton("Delete all", new android.content.DialogInterface.OnClickListener() {
                                    @Override public void onClick(android.content.DialogInterface d2, int w2) {
                                        int del = 0;
                                        for (java.io.File sf : slots) if (apagaRec(sf)) del++;
                                        if (statusSave != null) statusSave.setText("Deleted " + del + " save slot(s).");
                                    }
                                })
                                .show();
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    static final int PEDIDO_DLL = 0x4c53;
    private static TextView statusDll;   // a tela aberta, para atualizar depois da importacao

    static String textoDll(Activity a) {
        return AjustesMGS3.temDll(a)
                ? Textos.t("Instalado. Os shaders são lidos do seu arquivo, nunca executados.")
                : Textos.t("Não instalado. Copie o Lossless.dll da pasta do Lossless Scaling no PC (Steam > Lossless Scaling > Gerenciar > Ver arquivos locais) para o celular e importe aqui.");
    }

    static void pedeDll(Activity a) {
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try { a.startActivityForResult(i, PEDIDO_DLL); }
        catch (Exception e) { android.widget.Toast.makeText(a, Textos.f("Sem seletor de arquivos: %s", e), android.widget.Toast.LENGTH_LONG).show(); }
    }

    /** copia o arquivo escolhido para files/Lossless.dll (so confere o cabecalho PE "MZ") */
    static void recebeDll(Activity a, android.net.Uri uri) {
        String msg;
        java.io.File dst = AjustesMGS3.arquivoDll(a);
        try (java.io.InputStream in = a.getContentResolver().openInputStream(uri)) {
            if (in == null || dst == null) throw new java.io.IOException(Textos.t("arquivo inacessível"));
            java.io.File tmp = new java.io.File(dst.getPath() + ".tmp");
            long n = 0; byte[] cab = new byte[2]; boolean pe;
            try (java.io.OutputStream out = new java.io.FileOutputStream(tmp)) {
                byte[] buf = new byte[1 << 16]; int r;
                while ((r = in.read(buf)) > 0) { if (n == 0 && r >= 2) { cab[0] = buf[0]; cab[1] = buf[1]; } out.write(buf, 0, r); n += r; }
            }
            pe = cab[0] == 'M' && cab[1] == 'Z';
            if (!pe || n < 1024 * 1024) { tmp.delete(); throw new java.io.IOException("não é o Lossless.dll (" + n + " bytes)"); }
            if (dst.exists()) dst.delete();
            if (!tmp.renameTo(dst)) throw new java.io.IOException("não consegui gravar em " + dst);
            msg = Textos.f("Lossless.dll importado (%d KB).", n / 1024);
        } catch (Exception e) {
            msg = Textos.f("Falhou: %s", e.getMessage());
        }
        android.widget.Toast.makeText(a, msg, android.widget.Toast.LENGTH_LONG).show();
        if (statusDll != null) {
            statusDll.setText(textoDll(a));
            statusDll.setTextColor(AjustesMGS3.temDll(a) ? VERDE : 0xFFE0B060);
        }
    }

    private TelaAjustes(Activity a) {
        this.a = a;
        DisplayMetrics dm = a.getResources().getDisplayMetrics();
        dens = dm.density;
        estreita = dm.widthPixels / dens < 640;
        fps = AjustesMGS3.fps(a);
        esticar = AjustesMGS3.esticar(a);
        ultrawide = AjustesMGS3.ultrawide(a);
        tela43 = AjustesMGS3.tela43(a);
        resolucao = AjustesMGS3.resolucao(a);
        vertical = AjustesMGS3.vertical(a);
        medidor = AjustesMGS3.medidorFps(a);
        vibrar = AjustesMGS3.vibrar(a);
        pulo = AjustesMGS3.pulo(a);
        controles = AjustesMGS3.controles(a);
        opacidade = AjustesMGS3.de(a).getInt("ctl_opacidade", ControleNaTela.OPACIDADE_PADRAO);
        lsfg = AjustesMGS3.lsfg(a);
        lsfgFluxo = AjustesMGS3.lsfgFluxo(a);
    }

    private int dp(float v) { return (int) (v * dens + 0.5f); }

    private boolean modoVertical;
    private Runnable aoJogar, aoEditor;

    static View monta(Activity a, AoSair aoSair) { return new TelaAjustes(a).constroi(aoSair); }
    static View monta(Activity a, AoSair aoSair, Runnable editor) {
        TelaAjustes t = new TelaAjustes(a);
        t.aoEditor = editor;
        return t.constroi(aoSair);
    }
    static View montaVertical(Activity a, Runnable jogar, Runnable editor) {
        TelaAjustes t = new TelaAjustes(a);
        t.modoVertical = true;
        t.aoJogar = jogar;
        t.aoEditor = editor;
        return t.constroi(new AoSair() { @Override public void saiu() { } });
    }

    private void adicionaSecao(LinearLayout cont, String titulo, final LinearLayout corpo) {
        LinearLayout wrap = new LinearLayout(a);
        wrap.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        final TextView hdr = texto("+  " + titulo, 15, TEXTO, true);
        hdr.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        hdr.setLetterSpacing(0.08f);
        hdr.setPadding(dp(16), dp(14), dp(16), dp(14));
        hdr.setBackground(caixa(0xCC0A120E, 0xFF284234, 10, dens));
        corpo.setVisibility(View.GONE);
        final String tit = titulo;
        hdr.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean abrir = corpo.getVisibility() != View.VISIBLE;
                corpo.setVisibility(abrir ? View.VISIBLE : View.GONE);
                hdr.setText((abrir ? "−  " : "+  ") + tit);
            }
        });
        wrap.addView(hdr, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams lpc = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpc.topMargin = dp(4);
        wrap.addView(corpo, lpc);
        cont.addView(wrap, lp);
    }

    private void salvaPrefs() {
        AjustesMGS3.de(a).edit()
                .putInt("fps", fps)
                .putBoolean("esticar", esticar)
                .putBoolean("ultrawide", ultrawide)
                .putBoolean("tela43", tela43)
                .putString("resolucao", resolucao)
                .putBoolean("vertical", vertical)
                .putBoolean("medidor_fps", medidor)
                .putString("controles", controles)
                .putInt("ctl_opacidade", opacidade)
                .putBoolean("vibrar", vibrar)
                .putBoolean("pulo", pulo)
                .putInt("lsfg", lsfg)
                .putInt("lsfg_fluxo", lsfgFluxo)
                .apply();
        AjustesMGS3.gravaNativo(a);
    }

    // ------------------------------------------------------------ pecas visuais

    static GradientDrawable caixa(int cor, int borda, float raio, float dens) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(cor);
        g.setCornerRadius(raio * dens);
        if (borda != 0) g.setStroke((int) (dens + 0.5f), borda);
        return g;
    }

    private TextView texto(String t, float sp, int cor, boolean negrito) {
        TextView v = new TextView(a);
        v.setText(t);
        v.setTextSize(sp);
        v.setTextColor(cor);
        if (negrito) v.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        return v;
    }

    private TextView rotuloSecao(String t) {
        TextView v = texto(t, 12, VERDE, true);
        v.setLetterSpacing(0.18f);
        v.setPadding(dp(4), dp(18), 0, dp(8));
        return v;
    }

    private LinearLayout cartao() {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(caixa(CARTAO, BORDA, 10, dens));
        c.setPadding(dp(16), dp(4), dp(16), dp(4));
        return c;
    }

    private View divisoria() {
        View v = new View(a);
        v.setBackgroundColor(BORDA);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2)));
        return v;
    }

    /** Uma linha: titulo + explicacao a esquerda, controle a direita (ou embaixo, em tela estreita). */
    private LinearLayout linha(String titulo, String explica, View controle) {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(estreita ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        l.setGravity(estreita ? Gravity.START : Gravity.CENTER_VERTICAL);
        l.setPadding(0, dp(14), 0, dp(14));
        LinearLayout txt = new LinearLayout(a);
        txt.setOrientation(LinearLayout.VERTICAL);
        txt.addView(texto(titulo, 16, TEXTO, true));
        if (explica != null) {
            TextView e = texto(explica, 12.5f, TEXTO2, false);
            e.setPadding(0, dp(3), dp(12), 0);
            txt.addView(e);
        }
        if (estreita) {
            l.addView(txt);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(10);
            l.addView(controle, lp);
        } else {
            l.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            l.addView(controle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        return l;
    }

    interface AoEscolher { void escolheu(int i); }

    /** Seletor segmentado: pilulas lado a lado, a escolhida preenchida de verde. */
    private LinearLayout segmentado(final String[] opcoes, int marcada, final AoEscolher ao) {
        final LinearLayout g = new LinearLayout(a);
        g.setOrientation(LinearLayout.HORIZONTAL);
        g.setGravity(Gravity.CENTER_VERTICAL);
        g.setPadding(dp(14), dp(8), dp(12), dp(8));
        g.setBackground(caixa(0xFF0E1814, 0xFF2F4A3E, 8, dens));
        g.setClickable(true);
        g.setFocusable(true);
        final int[] sel = { Math.max(0, Math.min(opcoes.length - 1, marcada)) };
        final TextView tv = texto(opcoes[sel[0]].toUpperCase(java.util.Locale.US) + "  \u25BE", 12.5f, 0xFFE8F0EC, true);
        tv.setSingleLine(true);
        tv.setLetterSpacing(0.05f);
        g.addView(tv);
        g.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                new android.app.AlertDialog.Builder(a)
                        .setSingleChoiceItems(opcoes, sel[0], new android.content.DialogInterface.OnClickListener() {
                            @Override public void onClick(android.content.DialogInterface d, int i) {
                                sel[0] = i;
                                tv.setText(opcoes[i].toUpperCase(java.util.Locale.US) + "  \u25BE");
                                if (ao != null) ao.escolheu(i);
                                d.dismiss();
                            }
                        })
                        .show();
            }
        });
        return g;
    }

    private void marca(TextView[] bts, int k) {
        for (int i = 0; i < bts.length; i++) {
            boolean s = i == k;
            StateListDrawable st = new StateListDrawable();
            st.addState(new int[] { android.R.attr.state_focused }, caixa(s ? VERDE : 0xFF1A2A22, s ? 0 : VERDE, 19, dens));
            st.addState(new int[] {}, s ? caixa(VERDE, 0, 19, dens) : new ColorDrawable(Color.TRANSPARENT));
            bts[i].setBackground(st);
            bts[i].setTextColor(s ? 0xFF06110B : TEXTO);
        }
    }

    public TextView botaoPublico(String t, boolean principal) { return botao(t, principal); }

    private TextView botao(String t, boolean principal) {
        TextView b = texto(t, 15, principal ? 0xFF06110B : TEXTO, true);
        b.setAllCaps(true);
        b.setLetterSpacing(0.1f);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(26), dp(11), dp(26), dp(11));
        b.setMinWidth(dp(130));
        StateListDrawable st = new StateListDrawable();
        st.addState(new int[] { android.R.attr.state_pressed }, caixa(principal ? 0xFF5FB883 : 0xFF1C2A24, VERDE, 8, dens));
        st.addState(new int[] { android.R.attr.state_focused }, caixa(principal ? VERDE : 0xFF1C2A24, 0xFFFFFFFF, 8, dens));
        st.addState(new int[] {}, caixa(principal ? VERDE : 0x00000000, principal ? 0 : 0xFF3A4A42, 8, dens));
        b.setBackground(st);
        b.setFocusable(true);
        b.setClickable(true);
        return b;
    }

    // ------------------------------------------------------------------ tela

    private View constroi(final AoSair aoSair) {
        FrameLayout raiz = new FrameLayout(a);
        raiz.setBackgroundColor(FUNDO);

        /* a arte do jogo, bem apagada, ao fundo */
        int arte = 0;
        ImageView iv = new ImageView(a);
        if (aplicaSplashRandom(a, iv, modoVertical)) {
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setAlpha(0.07f);
            raiz.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        LinearLayout coluna = new LinearLayout(a);
        coluna.setOrientation(LinearLayout.VERTICAL);
        raiz.addView(coluna, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // cabecalho
        if (modoVertical) {
            android.widget.ImageView bg = new android.widget.ImageView(a);
            if (aplicaSplashRandom(a, bg, true)) {
                bg.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
                bg.setAlpha(0.20f);
                raiz.addView(bg, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
            LinearLayout faixa = new LinearLayout(a);
            faixa.setOrientation(LinearLayout.VERTICAL);
            faixa.setBackgroundColor(0xE62E6B48);
            faixa.setPadding(dp(20), dp(18), dp(20), dp(14));
            TextView tit = texto("METAL GEAR SOLID 3: SNAKE EATER", 20, 0xFFF2FAF5, true);
            tit.setLetterSpacing(0.06f);
            faixa.addView(tit);
            coluna.addView(faixa);
            LinearLayout meta = new LinearLayout(a);
            meta.setOrientation(LinearLayout.VERTICAL);
            meta.setPadding(dp(20), dp(10), dp(20), dp(4));
            TextView s1 = texto("WRAPPER  ·  HD EDITION", 12, VERDE, true);
            s1.setLetterSpacing(0.12f);
            TextView s2 = texto(Textos.t("Dados do jogo: pronto"), 12, TEXTO2, false);
            s2.setPadding(0, dp(3), 0, 0);
            meta.addView(s1); meta.addView(s2);
            coluna.addView(meta);
        } else {
            LinearLayout cab = new LinearLayout(a);
            cab.setGravity(Gravity.CENTER_VERTICAL);
            cab.setPadding(dp(28), dp(16), dp(28), dp(8));
            TextView tit = texto(Textos.t("AJUSTES"), 26, TEXTO, true);
            tit.setLetterSpacing(0.14f);
            cab.addView(tit);
            TextView sub = texto("   METAL GEAR SOLID 3 · HD EDITION", 12, TEXTO2, true);
            sub.setLetterSpacing(0.12f);
            cab.addView(sub);
            coluna.addView(cab);
            View linhaVerde = new View(a);
            linhaVerde.setBackgroundColor(0x557FD6A0);
            LinearLayout.LayoutParams lpv = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
            lpv.leftMargin = dp(28); lpv.rightMargin = dp(28);
            coluna.addView(linhaVerde, lpv);
        }

        // conteudo rolavel, centrado, com largura maxima
        ScrollView sv = new ScrollView(a);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        FrameLayout centro = new FrameLayout(a);
        LinearLayout cont = new LinearLayout(a);
        cont.setOrientation(LinearLayout.VERTICAL);
        cont.setPadding(dp(20), dp(4), dp(20), dp(20));
        FrameLayout.LayoutParams lpc = new FrameLayout.LayoutParams(
                modoVertical ? ViewGroup.LayoutParams.MATCH_PARENT : Math.min(dp(760), a.getResources().getDisplayMetrics().widthPixels),
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL);
        centro.addView(cont, lpc);
        sv.addView(centro);
        coluna.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // --- VIDEO
        LinearLayout c1 = cartao();
        final int[] fpsVal = { 20, 30, 40, 60, 120, 0 };
        c1.addView(linha(Textos.t("Limite de quadros"), Textos.t("Quantos quadros por segundo vão para a tela. Com velocidade constante o jogo anda sempre em 60; sem ela, 30 deixa o jogo na metade da velocidade e Sem limite pode acelerá-lo."),
                segmentado(new String[] { "20", "30", "40", "60", "120", Textos.t("Sem limite") }, fps == 20 ? 0 : fps == 30 ? 1 : fps == 40 ? 2 : fps == 60 ? 3 : fps == 120 ? 4 : 5,
                        new AoEscolher() { @Override public void escolheu(int i) { fps = fpsVal[i]; } })));
        c1.addView(divisoria());
        Switch swPulo = new Switch(a);
        swPulo.setChecked(pulo);
        swPulo.getThumbDrawable().setTint(VERDE);
        swPulo.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean v) { pulo = v; }
        });
        c1.addView(linha(Textos.t("Velocidade constante"), Textos.t("O jogo anda sempre na velocidade certa (60 passos por segundo). Se o aparelho não acompanhar, ou com o limite em 30, alguns quadros deixam de ser desenhados em vez de o jogo ficar lento."), swPulo));
        c1.addView(divisoria());
        c1.addView(linha(Textos.t("Imagem"), Textos.t("16:9 mantém a proporção do jogo. Esticar ocupa a tela toda, deformando um pouco."),
                segmentado(new String[] { "16:9", "Stretch", "Ultrawide", "4:3" }, tela43 ? 3 : (ultrawide ? 2 : (esticar ? 1 : 0)),
                        new AoEscolher() { @Override public void escolheu(int i) { esticar = i == 1 || i == 2; ultrawide = i == 2; tela43 = i == 3; } })));
        c1.addView(divisoria());
        final String[] resVal = { "640x360", "960x540", "1280x720", "1600x900", "1920x1080" };
        int resIdx = 2; for (int i = 0; i < resVal.length; i++) if (resVal[i].equals(resolucao)) { resIdx = i; break; }
        c1.addView(linha(Textos.t("Resolução (16:9)"), Textos.t("Resolução interna do jogo. 720p é o padrão; 540p ou 360p ajudam aparelhos mais fracos."),
                segmentado(new String[] { "360p", "540p", "720p", "900p", "1080p" }, resIdx,
                        new AoEscolher() { @Override public void escolheu(int i) { resolucao = resVal[i]; } })));
        c1.addView(divisoria());
        Switch swFps = new Switch(a);
        swFps.setChecked(medidor);
        swFps.getThumbDrawable().setTint(VERDE);
        swFps.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean v) { medidor = v; }
        });
        c1.addView(linha(Textos.t("Medidor de FPS"), Textos.t("No canto da tela: quadros por segundo na tela e a velocidade do jogo (100% = velocidade normal)."), swFps));
        {
            LinearLayout rBil = new LinearLayout(a);
            rBil.setOrientation(LinearLayout.HORIZONTAL);
            rBil.setGravity(Gravity.CENTER_VERTICAL);
            rBil.setPadding(0, dp(12), 0, 0);
            LinearLayout colBil = new LinearLayout(a);
            colBil.setOrientation(LinearLayout.VERTICAL);
            colBil.addView(texto("Bilinear filtering", 14f, TEXTO, true));
            colBil.addView(texto("ON: smooth scaling (GL_LINEAR) • OFF: sharp pixels (GL_NEAREST)", 11.5f, TEXTO2, false));
            Switch swBil = new Switch(a);
            swBil.setChecked(AjustesMGS3.bilinear(a));
            swBil.getThumbDrawable().setTint(VERDE);
            swBil.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                    AjustesMGS3.setBilinear(a, on);
                }
            });
            rBil.addView(colBil, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            rBil.addView(swBil);
            c1.addView(rBil);
        }
        c1.addView(divisoria());
        Switch swCrt = new Switch(a);
        swCrt.setChecked(AjustesMGS3.crt(a));
        swCrt.getThumbDrawable().setTint(VERDE);
        swCrt.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean v) { AjustesMGS3.setCrt(a, v); }
        });
        c1.addView(linha("CRT filter", "Subtle PS2-style scanlines and vignette on the final image.", swCrt));
        c1.addView(divisoria());
        final int fovInit = AjustesMGS3.fov(a);
        final TextView fovVal = texto(fovInit + "%", 14, VERDE, true);
        fovVal.setMinWidth(dp(48));
        fovVal.setGravity(Gravity.END);
        SeekBar sbFov = new SeekBar(a);
        sbFov.setMax(16); // 70 .. 150, passo 5
        sbFov.setProgress(Math.round((fovInit - 70) / 5f));
        sbFov.getProgressDrawable().setTint(VERDE);
        sbFov.getThumb().setTint(VERDE);
        sbFov.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean fromUser) {
                fovVal.setText((70 + v * 5) + "%");
                if (fromUser) AjustesMGS3.setFov(a, 70 + v * 5);
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        LinearLayout fovWrap = new LinearLayout(a);
        fovWrap.setGravity(Gravity.CENTER_VERTICAL);
        fovWrap.addView(sbFov, new LinearLayout.LayoutParams(estreita ? 0 : dp(220), ViewGroup.LayoutParams.WRAP_CONTENT, estreita ? 1f : 0f));
        fovWrap.addView(fovVal);
        c1.addView(linha("Field of view", "100% is the original, higher shows more. Cutscenes are not changed. Restart the game to apply.", fovWrap));
        c1.addView(divisoria());
        Switch swMsaa = new Switch(a);
        swMsaa.setChecked(AjustesMGS3.msaa(a));
        swMsaa.getThumbDrawable().setTint(VERDE);
        swMsaa.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean v) { AjustesMGS3.setMsaa(a, v); }
        });
        c1.addView(linha("MSAA", "Game anti-aliasing. Turn OFF for better performance on weaker GPUs (edges get more jagged). Restart the game to apply.", swMsaa));
        c1.addView(divisoria());
        c1.addView(linha(Textos.t("Transcodificação de texturas"),
                Textos.t("Para GPUs sem DXT (S3TC): recodifica as texturas do jogo em vez de convertê-las para RGBA8 na CPU. ETC2 funciona em qualquer GPU, com alguma perda. ASTC mantém o DXT1 quase intacto (cai no ETC2 se a GPU não tiver ASTC). Reinicie o jogo para aplicar."),
                segmentado(new String[] { Textos.t("Desligada"), "ETC2", "ASTC" }, AjustesMGS3.dxtTranscode(a),
                        new AoEscolher() { @Override public void escolheu(int i) { AjustesMGS3.setDxtTranscode(a, i); } })));
        adicionaSecao(cont, Textos.t("VÍDEO"), c1);

        // --- CHEATS (lidos quando o jogo abre)
        LinearLayout cCheat = cartao();
        final String[][] cheats = {
            { "cheat_health", "Infinite health", "Health refills to your current maximum. A single fatal hit can still kill you." },
            { "cheat_stamina", "Infinite stamina", "Stamina stays full." },
            { "cheat_ammo", "Infinite ammo", "Shots use no ammo and need no reload." },
            { "cheat_battery", "Infinite battery", "Battery refills to your current maximum." } };
        for (int i = 0; i < cheats.length; i++) {
            final String chave = cheats[i][0];
            Switch swCheat = new Switch(a);
            swCheat.setChecked(AjustesMGS3.cheat(a, chave));
            swCheat.getThumbDrawable().setTint(VERDE);
            swCheat.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean v) { AjustesMGS3.setCheat(a, chave, v); }
            });
            if (i > 0) cCheat.addView(divisoria());
            cCheat.addView(linha(cheats[i][1], cheats[i][2] + " Restart the game to apply.", swCheat));
        }
        adicionaSecao(cont, "CHEATS", cCheat);

        // --- GERACAO DE QUADROS (LSFG, como no emulador Eden)
        LinearLayout c3 = cartao();
        c3.addView(linha(Textos.t("Geração de quadros"), Textos.t("Cria um quadro intermediário entre cada quadro do jogo: 60 viram 120 sem acelerar o jogo. Usa os shaders do Lossless Scaling (Steam) e acrescenta cerca de 1 quadro de atraso no controle."),
                segmentado(new String[] { Textos.t("Desligada"), "2x (120)" }, lsfg > 0 ? 1 : 0,
                        new AoEscolher() { @Override public void escolheu(int i) { lsfg = i; } })));
        c3.addView(divisoria());
        final int[] fluxoVal = { 100, 75, 50 };
        c3.addView(linha(Textos.t("Precisão do movimento"), Textos.t("Menor deixa a GPU mais livre, com mais erro nas bordas de objetos rápidos."),
                segmentado(new String[] { "100%", "75%", "50%" }, lsfgFluxo >= 100 ? 0 : lsfgFluxo >= 75 ? 1 : 2,
                        new AoEscolher() { @Override public void escolheu(int i) { lsfgFluxo = fluxoVal[i]; } })));
        c3.addView(divisoria());
        TextView importar = botao(Textos.t("Importar"), false);
        importar.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { pedeDll(a); } });
        statusDll = texto(textoDll(a), 12.5f, AjustesMGS3.temDll(a) ? VERDE : 0xFFE0B060, false);
        LinearLayout ld = linha("Lossless.dll", null, importar);
        ((LinearLayout) ld.getChildAt(0)).addView(statusDll);
        c3.addView(ld);

        // --- CONTROLES
        LinearLayout c2 = cartao();
        final String[] ctlVal = { AjustesMGS3.CONTROLES_AUTO, AjustesMGS3.CONTROLES_SEMPRE, AjustesMGS3.CONTROLES_NUNCA };
        c2.addView(linha(Textos.t("Mostrar"), Textos.t("Automático esconde os botões quando um controle Bluetooth ou USB está ligado."),
                segmentado(new String[] { Textos.t("Automático"), Textos.t("Sempre"), Textos.t("Nunca") },
                        AjustesMGS3.CONTROLES_SEMPRE.equals(controles) ? 1 : AjustesMGS3.CONTROLES_NUNCA.equals(controles) ? 2 : 0,
                        new AoEscolher() { @Override public void escolheu(int i) { controles = ctlVal[i]; } })));
        c2.addView(divisoria());

        LinearLayout op = new LinearLayout(a);
        op.setGravity(Gravity.CENTER_VERTICAL);
        final TextView valor = texto(opacidade + "%", 14, VERDE, true);
        valor.setMinWidth(dp(48));
        valor.setGravity(Gravity.END);
        SeekBar sb = new SeekBar(a);
        sb.setMax(90);
        sb.setProgress(opacidade - 10);
        sb.getProgressDrawable().setTint(VERDE);
        sb.getThumb().setTint(VERDE);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean u) { opacidade = v + 10; valor.setText(opacidade + "%"); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        op.addView(sb, new LinearLayout.LayoutParams(estreita ? 0 : dp(220), ViewGroup.LayoutParams.WRAP_CONTENT, estreita ? 1f : 0f));
        op.addView(valor);
        c2.addView(linha(Textos.t("Opacidade dos botões"), Textos.t("Mais baixo deixa os botões discretos por cima do jogo."), op));
        c2.addView(divisoria());

        Switch sw = new Switch(a);
        sw.setChecked(vibrar);
        sw.getThumbDrawable().setTint(VERDE);
        sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean v) { vibrar = v; }
        });
        c2.addView(linha(Textos.t("Vibrar ao tocar"), Textos.t("Um toque curto de vibração em cada botão."), sw));
        c2.addView(divisoria());
        final float camInit = AjustesMGS3.hudSens(a);
        final TextView camVal = texto(String.format(java.util.Locale.US, "%.1fx", camInit), 12.5f, VERDE, true);
        final SeekBar sbCam = new SeekBar(a);
        sbCam.setMax(39); // 0.5 .. 20.0 (step 0.5)
        sbCam.setProgress(Math.max(0, Math.min(39, Math.round((camInit - 0.5f) / 0.5f))));
        sbCam.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int prog, boolean fromUser) {
                float v = 0.5f + prog * 0.5f;
                camVal.setText(String.format(java.util.Locale.US, "%.1fx", v));
                if (fromUser) AjustesMGS3.setHudSens(a, v);
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) { }
        });
        LinearLayout camWrap = new LinearLayout(a);
        camWrap.setOrientation(LinearLayout.HORIZONTAL);
        camWrap.setGravity(Gravity.CENTER_VERTICAL);
        camWrap.addView(sbCam, new LinearLayout.LayoutParams(dp(120), ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams lpCamV = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpCamV.leftMargin = dp(8);
        camWrap.addView(camVal, lpCamV);
        c2.addView(linha("Camera sensitivity", "Swipe camera speed while moving (0.5x - 20.0x, default 14.0x). Higher = a small swipe turns further.", camWrap));

        c2.addView(divisoria());
        final float aimInit = AjustesMGS3.hudSensAim(a);
        final TextView aimVal = texto(String.format(java.util.Locale.US, "%.1fx", aimInit), 12.5f, VERDE, true);
        final SeekBar sbAim = new SeekBar(a);
        sbAim.setMax(39); // 0.5 .. 20.0 (step 0.5)
        sbAim.setProgress(Math.max(0, Math.min(39, Math.round((aimInit - 0.5f) / 0.5f))));
        sbAim.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int prog, boolean fromUser) {
                float v = 0.5f + prog * 0.5f;
                aimVal.setText(String.format(java.util.Locale.US, "%.1fx", v));
                if (fromUser) AjustesMGS3.setHudSensAim(a, v);
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) { }
        });
        LinearLayout aimWrap = new LinearLayout(a);
        aimWrap.setOrientation(LinearLayout.HORIZONTAL);
        aimWrap.setGravity(Gravity.CENTER_VERTICAL);
        aimWrap.addView(sbAim, new LinearLayout.LayoutParams(dp(120), ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams lpAimV = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpAimV.leftMargin = dp(8);
        aimWrap.addView(aimVal, lpAimV);
        c2.addView(linha("Aiming sensitivity (FPS)", "Swipe speed while aiming in first person (0.5x - 20.0x, default 8.0x).", aimWrap));

        if (aoEditor != null) {
            c2.addView(divisoria());
            TextView btEd = botao(Textos.t("Editar botões"), false);
            btEd.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { if (aoEditor != null) aoEditor.run(); } });
            c2.addView(linha(Textos.t("Controles na tela"), null, btEd));
        }
        adicionaSecao(cont, Textos.t("CONTROLES NA TELA"), c2);
        adicionaSecao(cont, Textos.t("GERAÇÃO DE QUADROS (LSFG)"), c3);



        // barra de baixo, fixa
        // --- SAVE DATA
        LinearLayout c4 = cartao();
        c4.addView(texto(Textos.t("Exporte um .zip dos seus saves ou importe um .zip / arquivo de save."), 12.5f, 0xFF9EA6B2, false));
        LinearLayout botoesSave = new LinearLayout(a);
        botoesSave.setOrientation(LinearLayout.HORIZONTAL);
        botoesSave.setPadding(0, dp(10), 0, 0);
        TextView btExp = botao(Textos.t("Exportar save"), false);
        btExp.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { pedirExportSave(a); } });
        LinearLayout.LayoutParams lpExp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lpExp.rightMargin = dp(8);
        botoesSave.addView(btExp, lpExp);
        TextView btImp = botao(Textos.t("Importar save"), false);
        btImp.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { pedirImportSave(a); } });
        LinearLayout.LayoutParams lpImp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        botoesSave.addView(btImp, lpImp);
        c4.addView(botoesSave);
        TextView btMgr = botao("Manage save files", false);
        btMgr.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { abreGerenciadorSaves(a); } });
        LinearLayout.LayoutParams lpMgr = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpMgr.topMargin = dp(8);
        c4.addView(btMgr, lpMgr);
        statusSave = texto("", 12.5f, 0xFFB7C0CC, false);
        statusSave.setPadding(0, dp(8), 0, 0);
        c4.addView(statusSave);
        
        // --- MODS
        LinearLayout cMods = cartao();
        GerenciadorMods.adicionaControles(a, cMods, this);
        adicionaSecao(cont, "MODS & LOCALIZATION", cMods);

        adicionaSecao(cont, Textos.t("DADOS DE SAVE"), c4);


        LinearLayout barra = new LinearLayout(a);
        barra.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        barra.setBackgroundColor(0xF0050806);
        barra.setPadding(dp(28), dp(10), dp(28), dp(12));
        TextView voltar = botao(modoVertical ? Textos.t("Salvar") : Textos.t("Voltar"), false);
        TextView salvar = botao(modoVertical ? Textos.t("Jogar") : Textos.t("Salvar"), true);
        LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lb.leftMargin = dp(12);
        barra.addView(voltar, lb);
        barra.addView(salvar, lb);
        View topoBarra = new View(a);
        topoBarra.setBackgroundColor(BORDA);
        coluna.addView(topoBarra, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
        coluna.addView(barra, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        voltar.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            if (modoVertical) {
                boolean mudou = vertical != AjustesMGS3.vertical(a);
                salvaPrefs();
                ArranqueTelaCheiaMGS3HD.aplicaOrientacao(a);
                if (mudou) a.recreate();
            } else {
                aoSair.saiu();
            }
        } });
        salvar.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            salvaPrefs();
            if (modoVertical) {
                if (aoJogar != null) aoJogar.run();
            } else {
                ArranqueTelaCheiaMGS3HD.aplicaOrientacao(a);
                aoSair.saiu();
            }
        } });
        salvar.requestFocus();
        return raiz;
    }
}
