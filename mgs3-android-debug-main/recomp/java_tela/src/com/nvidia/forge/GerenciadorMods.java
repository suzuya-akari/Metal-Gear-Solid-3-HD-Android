package com.nvidia.forge;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class GerenciadorMods {
    public static final int PEDIDO_IMPORT_MOD = 0x4d49;
    private static TextView statusRef;

    private static File baseDir(Context c) {
        return c.getExternalFilesDir(null);
    }

    public static File pastaMods(Context c) {
        File d = baseDir(c);
        return d == null ? null : new File(d, "mods");
    }

    private static File pastaOff(Context c) {
        File d = baseDir(c);
        return d == null ? null : new File(d, "mods_off");
    }

    private static File pastaMeta(Context c) {
        File m = pastaMods(c);
        return m == null ? null : new File(m, ".meta");
    }

    public static void pedirImportZip(Activity a) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed", "application/octet-stream"});
        try {
            a.startActivityForResult(i, PEDIDO_IMPORT_MOD);
        } catch (Exception e) {
            Toast.makeText(a, "Cannot open file picker: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private static String nomeArquivo(Context c, Uri uri) {
        String n = "mod_" + (System.currentTimeMillis() % 100000);
        try {
            Cursor cur = c.getContentResolver().query(uri, null, null, null, null);
            if (cur != null) {
                int idx = cur.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (cur.moveToFirst() && idx >= 0) n = cur.getString(idx);
                cur.close();
            }
        } catch (Exception ignored) {}
        if (n.toLowerCase().endsWith(".zip")) n = n.substring(0, n.length() - 4);
        n = n.replaceAll("[^a-zA-Z0-9._-]", "_");
        if (n.isEmpty()) n = "mod";
        return n;
    }

    private static boolean ehModCrouchWalk(String modName, List<String> files) {
        String n = modName == null ? "" : modName.toLowerCase();
        if (n.contains("crouchwalk") || n.contains("crouch_walk") || (n.contains("crouch") && n.contains("walk")))
            return true;
        if (files != null) {
            for (String rel : files) {
                String r = rel.toLowerCase();
                if (r.contains("crouchwalk") || r.contains("crouch_walk") || r.endsWith(".mtar"))
                    return true;
            }
        }
        return false;
    }

    private static boolean ehArquivoIgnorado(String rel) {
        String low = rel.toLowerCase();
        return low.endsWith(".asi") || low.endsWith(".dll") || low.endsWith(".exe") || low.endsWith(".pdb");
    }

    public static void importaZip(final Activity a, final Uri uri) {
        final String modName = nomeArquivo(a, uri);
        final File modsDir = pastaMods(a);
        final File metaDir = pastaMeta(a);
        if (modsDir == null || metaDir == null) return;
        modsDir.mkdirs();
        metaDir.mkdirs();
        if (statusRef != null) statusRef.setText("Importing " + modName + "...");

        new Thread(new Runnable() {
            @Override public void run() {
                List<String> files = new ArrayList<>();
                int skipped = 0;
                try {
                    InputStream is = a.getContentResolver().openInputStream(uri);
                    ZipInputStream zis = new ZipInputStream(is);
                    ZipEntry ze;
                    byte[] buf = new byte[16384];
                    while ((ze = zis.getNextEntry()) != null) {
                        if (ze.isDirectory()) { zis.closeEntry(); continue; }
                        String rel = ze.getName().replace('\\', '/');
                        if (rel.startsWith("/") || rel.contains("..")) { zis.closeEntry(); continue; }
                        if (ehArquivoIgnorado(rel)) { skipped++; zis.closeEntry(); continue; }
                        File out = new File(modsDir, rel);
                        File parent = out.getParentFile();
                        if (parent != null) parent.mkdirs();
                        FileOutputStream fos = new FileOutputStream(out);
                        int len;
                        while ((len = zis.read(buf)) > 0) fos.write(buf, 0, len);
                        fos.close();
                        files.add(rel);
                        zis.closeEntry();
                    }
                    zis.close();

                    FileWriter fw = new FileWriter(new File(metaDir, modName + ".list"));
                    for (String rel : files) fw.write(rel + "\n");
                    fw.close();
                    new File(metaDir, modName + ".off").delete();
                    final boolean isCW = ehModCrouchWalk(modName, files);
                    if (isCW) AjustesMGS3.setCrouchWalk(a, true);

                    final int nFiles = files.size();
                    final int nSkip = skipped;
                    a.runOnUiThread(new Runnable() {
                        @Override public void run() {
                            String msg = "Imported " + modName + " (" + nFiles + " files" + (nSkip > 0 ? ", skipped " + nSkip + " PC bin" : "") + ")" + (isCW ? " • Crouch Walk ON" : "");
                            Toast.makeText(a, msg, Toast.LENGTH_LONG).show();
                            atualizaStatus(a);
                        }
                    });
                } catch (final Exception e) {
                    a.runOnUiThread(new Runnable() {
                        @Override public void run() {
                            Toast.makeText(a, "Import failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
                            atualizaStatus(a);
                        }
                    });
                }
            }
        }).start();
    }

    private static List<String> listaMods(Context c) {
        List<String> out = new ArrayList<>();
        File metaDir = pastaMeta(c);
        if (metaDir == null || !metaDir.isDirectory()) return out;
        File[] fs = metaDir.listFiles();
        if (fs == null) return out;
        Arrays.sort(fs);
        for (File f : fs) {
            if (f.isFile() && f.getName().endsWith(".list")) {
                String n = f.getName();
                out.add(n.substring(0, n.length() - 5));
            }
        }
        return out;
    }

    private static boolean estaAtivo(Context c, String modName) {
        File metaDir = pastaMeta(c);
        return metaDir != null && !new File(metaDir, modName + ".off").exists();
    }

    private static List<String> leListaArquivos(Context c, String modName) {
        List<String> out = new ArrayList<>();
        File f = new File(pastaMeta(c), modName + ".list");
        if (!f.isFile()) return out;
        try {
            BufferedReader br = new BufferedReader(new FileReader(f));
            String line;
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (!line.isEmpty()) out.add(line);
            }
            br.close();
        } catch (Exception ignored) {}
        return out;
    }

    private static void moveArquivo(File src, File dst) {
        if (!src.exists()) return;
        File parent = dst.getParentFile();
        if (parent != null) parent.mkdirs();
        if (dst.exists()) dst.delete();
        if (!src.renameTo(dst)) {
            try {
                FileInputStream in = new FileInputStream(src);
                FileOutputStream out = new FileOutputStream(dst);
                byte[] buf = new byte[16384];
                int len;
                while ((len = in.read(buf)) > 0) out.write(buf, 0, len);
                in.close();
                out.close();
                src.delete();
            } catch (Exception ignored) {}
        }
    }

    private static void alternaMod(Context c, String modName, boolean ativar) {
        File modsDir = pastaMods(c);
        File offDir = new File(pastaOff(c), modName);
        File flag = new File(pastaMeta(c), modName + ".off");
        List<String> files = leListaArquivos(c, modName);
        for (String rel : files) {
            if (ativar) {
                moveArquivo(new File(offDir, rel), new File(modsDir, rel));
            } else {
                moveArquivo(new File(modsDir, rel), new File(offDir, rel));
            }
        }
        try {
            if (ativar) flag.delete();
            else flag.createNewFile();
        } catch (Exception ignored) {}
        if (ehModCrouchWalk(modName, files)) AjustesMGS3.setCrouchWalk(c, ativar);
    }

    private static void apagaRec(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] ch = f.listFiles();
            if (ch != null) for (File c : ch) apagaRec(c);
        }
        f.delete();
    }

    private static void excluiMod(Context c, String modName) {
        File modsDir = pastaMods(c);
        File offDir = new File(pastaOff(c), modName);
        List<String> files = leListaArquivos(c, modName);
        if (estaAtivo(c, modName)) {
            for (String rel : files) new File(modsDir, rel).delete();
        }
        apagaRec(offDir);
        new File(pastaMeta(c), modName + ".list").delete();
        new File(pastaMeta(c), modName + ".off").delete();
        if (ehModCrouchWalk(modName, files)) AjustesMGS3.setCrouchWalk(c, false);
    }

    public static void abreGerenciadorMods(final Activity a) {
        final List<String> mods = listaMods(a);
        if (mods.isEmpty()) {
            new AlertDialog.Builder(a)
                .setTitle("Manage mods")
                .setMessage("No imported mods yet.\nUse IMPORT ZIP or place files directly in:\nAndroid/data/jp.konami.mgs3hd.shield/files/mods/")
                .setPositiveButton("OK", null)
                .show();
            return;
        }
        String[] labels = new String[mods.size()];
        for (int i = 0; i < mods.size(); i++) {
            String m = mods.get(i);
            boolean on = estaAtivo(a, m);
            int cnt = leListaArquivos(a, m).size();
            labels[i] = (on ? "[ON]  " : "[OFF] ") + m + "  (" + cnt + " files)";
        }
        new AlertDialog.Builder(a)
            .setTitle("Manage mods")
            .setItems(labels, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int idx) {
                    final String m = mods.get(idx);
                    final boolean on = estaAtivo(a, m);
                    String[] opts = new String[]{ on ? "Disable mod" : "Enable mod", "Delete mod" };
                    new AlertDialog.Builder(a)
                        .setTitle(m)
                        .setItems(opts, new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d2, int op) {
                                if (op == 0) {
                                    alternaMod(a, m, !on);
                                    atualizaStatus(a);
                                    abreGerenciadorMods(a);
                                } else {
                                    new AlertDialog.Builder(a)
                                        .setTitle("Delete " + m + "?")
                                        .setMessage("This removes all files belonging to this mod.")
                                        .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
                                            @Override public void onClick(DialogInterface d3, int w) {
                                                excluiMod(a, m);
                                                atualizaStatus(a);
                                                abreGerenciadorMods(a);
                                            }
                                        })
                                        .setNegativeButton("Cancel", null)
                                        .show();
                                }
                            }
                        })
                        .setNegativeButton("Back", null)
                        .show();
                }
            })
            .setNegativeButton("Close", null)
            .show();
    }

    public static void atualizaStatus(Context c) {
        if (statusRef == null) return;
        List<String> mods = listaMods(c);
        int active = 0;
        for (String m : mods) if (estaAtivo(c, m)) active++;
        statusRef.setText("Installed: " + active + "/" + mods.size() + " active • files/mods/");
    }

    public static void adicionaControles(final Activity a, LinearLayout card, TelaAjustes tela) {
        TextView desc = new TextView(a);
        desc.setText("Import a .zip mod or manage installed mods and localization overrides.");
        desc.setTextSize(12f);
        desc.setTextColor(TelaAjustes.TEXTO2);
        card.addView(desc);

        LinearLayout btns = new LinearLayout(a);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setPadding(0, 24, 0, 0);

        TextView btImp = tela.botaoPublico("IMPORT ZIP", false);
        btImp.setSingleLine(true);
        btImp.setTextSize(12f);
        btImp.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { pedirImportZip(a); } });
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp1.rightMargin = 16;
        btns.addView(btImp, lp1);

        TextView btMgr = tela.botaoPublico("MANAGE MODS", false);
        btMgr.setSingleLine(true);
        btMgr.setTextSize(12f);
        btMgr.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { abreGerenciadorMods(a); } });
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        btns.addView(btMgr, lp2);
        card.addView(btns);

        final TextView btCw = tela.botaoPublico("CROUCH WALK: " + (AjustesMGS3.crouchWalk(a) ? "ON" : "OFF"), false);
        btCw.setSingleLine(true);
        btCw.setTextSize(12f);
        LinearLayout.LayoutParams lpCw = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpCw.topMargin = 16;
        btCw.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean next = !AjustesMGS3.crouchWalk(a);
                AjustesMGS3.setCrouchWalk(a, next);
                btCw.setText("CROUCH WALK: " + (next ? "ON" : "OFF"));
            }
        });
        card.addView(btCw, lpCw);

        statusRef = new TextView(a);
        statusRef.setTextSize(11.5f);
        statusRef.setTextColor(TelaAjustes.TEXTO2);
        statusRef.setPadding(0, 18, 0, 0);
        card.addView(statusRef);
        atualizaStatus(a);
    }
}
