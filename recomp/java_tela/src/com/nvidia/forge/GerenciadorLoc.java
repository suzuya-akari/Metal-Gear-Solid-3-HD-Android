package com.nvidia.forge;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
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

public class GerenciadorLoc {
    public static final int PEDIDO_IMPORT_LOC = 0x5360;

    private static File baseDir(Context c) {
        return c.getExternalFilesDir(null);
    }

    public static File pastaLoc(Context c) {
        File d = baseDir(c);
        return d == null ? null : new File(d, "loc");
    }

    private static File arqAjustes(Context c) {
        File d = baseDir(c);
        return d == null ? null : new File(d, "mgs3_ajustes.txt");
    }

    private static String sanitizeCode(String s) {
        if (s == null) return "custom";
        s = s.trim().replaceAll("[^a-zA-Z0-9_-]", "_");
        while (s.contains("__")) s = s.replace("__", "_");
        if (s.isEmpty() || s.equals("off") || s.equals("default")) return "custom";
        return s.length() > 24 ? s.substring(0, 24) : s;
    }

    private static String nomeArquivo(Context c, Uri uri) {
        String n = "lang_" + (System.currentTimeMillis() % 100000);
        try {
            Cursor cur = c.getContentResolver().query(uri, null, null, null, null);
            if (cur != null) {
                int idx = cur.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (cur.moveToFirst() && idx >= 0) n = cur.getString(idx);
                cur.close();
            }
        } catch (Exception ignored) {}
        if (n.toLowerCase().endsWith(".zip")) n = n.substring(0, n.length() - 4);
        return sanitizeCode(n);
    }

    private static boolean ehArquivoIgnorado(String rel) {
        String low = rel.toLowerCase();
        return low.endsWith(".asi") || low.endsWith(".dll") || low.endsWith(".exe") || low.endsWith(".pdb");
    }

    public static File getInstalledPackDir(Context c) {
        File root = pastaLoc(c);
        if (root == null || !root.exists()) return null;
        File[] dirs = root.listFiles();
        if (dirs == null) return null;
        Arrays.sort(dirs);
        for (File d : dirs) {
            if (d.isDirectory()) return d;
        }
        return null;
    }

    public static String getPackDisplayName(File dir) {
        if (dir == null) return "";
        String code = dir.getName();
        File mf = new File(dir, "loc_manifest.json");
        if (mf.exists()) {
            try (FileInputStream fis = new FileInputStream(mf)) {
                byte[] data = new byte[(int) Math.min(mf.length(), 16384)];
                int n = fis.read(data);
                if (n > 0) {
                    JSONObject obj = new JSONObject(new String(data, 0, n, "UTF-8"));
                    String nm = obj.optString("name", "");
                    if (!nm.isEmpty()) return nm + " (" + code + ")";
                }
            } catch (Exception ignored) {}
        }
        return code;
    }

    public static String lerLocLang(Context c) {
        File f = arqAjustes(c);
        if (f == null || !f.exists()) return "off";
        try (BufferedReader br = new BufferedReader(new FileReader(f))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.startsWith("loc_lang=")) {
                    String v = line.substring(9).trim();
                    return v.isEmpty() ? "off" : v;
                }
            }
        } catch (Exception ignored) {}
        return "off";
    }

    public static void salvarLocLang(Context c, String lang) {
        File f = arqAjustes(c);
        if (f == null) return;
        String val = (lang == null || lang.trim().isEmpty()) ? "off" : lang.trim();
        List<String> lines = new ArrayList<>();
        boolean updated = false;
        if (f.exists()) {
            try (BufferedReader br = new BufferedReader(new FileReader(f))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (line.startsWith("loc_lang=")) {
                        lines.add("loc_lang=" + val);
                        updated = true;
                    } else {
                        lines.add(line);
                    }
                }
            } catch (Exception ignored) {}
        }
        if (!updated) lines.add("loc_lang=" + val);
        try (FileWriter fw = new FileWriter(f, false)) {
            for (String l : lines) fw.write(l + "\n");
        } catch (Exception ignored) {}
    }

    public static boolean isEnabled(Context c) {
        File dir = getInstalledPackDir(c);
        if (dir == null) return false;
        return dir.getName().equals(lerLocLang(c));
    }

    public static void setEnabled(Context c, boolean enabled) {
        File dir = getInstalledPackDir(c);
        if (dir == null || !enabled) {
            salvarLocLang(c, "off");
        } else {
            salvarLocLang(c, dir.getName());
        }
    }

    public static void deleteInstalled(Context c) {
        File root = pastaLoc(c);
        if (root != null && root.exists()) {
            File[] dirs = root.listFiles();
            if (dirs != null) for (File d : dirs) apagarPasta(d);
        }
        salvarLocLang(c, "off");
    }

    public static void pedirImportZip(Activity a) {
        File existing = getInstalledPackDir(a);
        if (existing != null) {
            String nm = getPackDisplayName(existing);
            new AlertDialog.Builder(a)
                .setTitle("Localization Already Installed")
                .setMessage("Only one localization pack can be installed at a time (it replaces English).\n\nCurrently installed: " + nm + "\n\nPlease remove it first before installing another pack.")
                .setPositiveButton("OK", null)
                .show();
            return;
        }
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed", "application/octet-stream"});
        try {
            a.startActivityForResult(i, PEDIDO_IMPORT_LOC);
        } catch (Exception e) {
            Toast.makeText(a, "File picker unavailable: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private static String lerManifestLang(Context c, Uri uri) {
        try (InputStream is = c.getContentResolver().openInputStream(uri);
             ZipInputStream zis = new ZipInputStream(is)) {
            ZipEntry ze;
            byte[] buf = new byte[4096];
            while ((ze = zis.getNextEntry()) != null) {
                String rel = ze.getName().replace('\\', '/');
                if (rel.equalsIgnoreCase("loc_manifest.json")) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    int len;
                    while ((len = zis.read(buf)) > 0) bos.write(buf, 0, len);
                    JSONObject obj = new JSONObject(bos.toString("UTF-8"));
                    String code = obj.optString("lang_code", "");
                    if (!code.isEmpty()) return sanitizeCode(code);
                }
                zis.closeEntry();
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static void apagarPasta(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) apagarPasta(k);
        }
        f.delete();
    }

    public static void importaZip(final Activity a, final Uri uri) {
        importaZip(a, uri, null);
    }

    public static void importaZip(final Activity a, final Uri uri, final Runnable onDone) {
        final File existing = getInstalledPackDir(a);
        if (existing != null) {
            Toast.makeText(a, "Remove '" + getPackDisplayName(existing) + "' first.", Toast.LENGTH_LONG).show();
            return;
        }
        final File locRoot = pastaLoc(a);
        if (locRoot == null) return;
        Toast.makeText(a, "Importing language pack...", Toast.LENGTH_SHORT).show();

        new Thread(new Runnable() {
            @Override public void run() {
                String langCode = lerManifestLang(a, uri);
                if (langCode == null || langCode.isEmpty()) langCode = nomeArquivo(a, uri);
                final File dest = new File(locRoot, langCode);
                dest.mkdirs();
                int count = 0;
                int skipped = 0;
                String err = null;
                try (InputStream is = a.getContentResolver().openInputStream(uri);
                     ZipInputStream zis = new ZipInputStream(is)) {
                    ZipEntry ze;
                    byte[] buf = new byte[16384];
                    while ((ze = zis.getNextEntry()) != null) {
                        if (ze.isDirectory()) { zis.closeEntry(); continue; }
                        String rel = ze.getName().replace('\\', '/');
                        if (rel.startsWith("/") || rel.contains("..")) { zis.closeEntry(); continue; }
                        if (ehArquivoIgnorado(rel)) { skipped++; zis.closeEntry(); continue; }
                        File out = new File(dest, rel);
                        File parent = out.getParentFile();
                        if (parent != null) parent.mkdirs();
                        try (FileOutputStream fos = new FileOutputStream(out)) {
                            int len;
                            while ((len = zis.read(buf)) > 0) fos.write(buf, 0, len);
                        }
                        count++;
                        zis.closeEntry();
                    }
                    salvarLocLang(a, langCode);
                } catch (Exception e) {
                    err = e.getMessage();
                }
                final String fLang = langCode;
                final int fCount = count, fSkip = skipped;
                final String fErr = err;
                a.runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (fErr != null) {
                            Toast.makeText(a, "Import failed: " + fErr, Toast.LENGTH_LONG).show();
                        } else {
                            String msg = "Installed & enabled '" + fLang + "' (" + fCount + " files";
                            if (fSkip > 0) msg += ", " + fSkip + " ignored";
                            msg += "). Restart game to apply.";
                            Toast.makeText(a, msg, Toast.LENGTH_LONG).show();
                        }
                        if (onDone != null) onDone.run();
                    }
                });
            }
        }, "MGS3-LocImport").start();
    }
}
