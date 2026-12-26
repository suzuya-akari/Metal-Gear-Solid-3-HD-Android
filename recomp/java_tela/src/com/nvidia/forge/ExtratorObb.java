package com.nvidia.forge;

import android.content.Context;
import android.os.StatFs;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.CRC32;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

/**
 * Tira os arquivos de dentro das OBBs (main.15 e patch.6) para files/, no proprio celular,
 * na primeira vez que o jogo e aberto. O motor le os arquivos SOLTOS de files/ (a Forge do
 * SHIELD montava as OBBs com mountObb, que o Android atual nao tem mais).
 *
 * Igual ao extrair_obb.py do PC: os cabecalhos locais destas OBBs tem o NOME VAZIO (so o
 * diretorio central tem os nomes) e o ZipFile do Android recusa; lemos pelo deslocamento.
 * Medido no PC: sem ZIP64, sem nomes repetidos entre main e patch, quase tudo deflate.
 *
 * Varias threads, CRC32 conferido em cada arquivo, grava em .tmp e renomeia. Retoma: um
 * arquivo que ja esta la com o tamanho certo e pulado (extracao interrompida continua).
 * No fim grava files/.extraido (o mesmo marcador que o instalar.sh do PC usa).
 *
 * CONFERENCIA E REPARO: a cada abertura (e no botao "Conferir dados do jogo") o diretorio
 * central das OBBs e comparado com o que esta em files/. Arquivo que falta ou esta com o
 * tamanho errado e extraido de novo, so ele. Na conferencia profunda tambem se calcula o
 * CRC32 de cada arquivo ja extraido (o CRC esta no diretorio central, nao precisa ler a OBB)
 * e o que nao bater e refeito. Se as OBBs foram apagadas depois da extracao, nada disso roda.
 */
final class ExtratorObb {
    static final String[] OBBS = { "main", "patch" };   /* prefixos: o numero da versao varia (SHIELD: main.15, patch.6) */
    static final String MARCA = ".extraido";

    /** fases mostradas na tela */
    static final int LENDO = 0, CONFERINDO = 1, EXTRAINDO = 2;

    interface Progresso { void andou(long feito, long total, int arquivos, int totalArquivos); }

    /** Progresso com a fase e o arquivo do momento (tela de preparo). feito/total em bytes. */
    interface Andamento {
        void andou(int fase, long feito, long total, int arquivos, int totalArquivos, String atual);
    }

    /** O que a conferencia achou e quantos arquivos foram refeitos. */
    static final class Resumo {
        volatile int total, faltando, tamanhoErrado, corrompidos, refeitos;
        int pendentes() { return faltando + tamanhoErrado + corrompidos; }
    }

    private static final class Entrada {
        String nome; int metodo; long crc, comprimido, tamanho, local; File obb;
    }

    /** o CRC do que saiu da OBB nao bateu: dado ruim dentro da propria OBB (ou leitura ruim) */
    private static final class CrcErrado extends IOException {
        CrcErrado(String m) { super(m); }
    }

    private ExtratorObb() { }

    static File destino(Context c) { return c.getExternalFilesDir(null); }

    /** os dados ja estao em files/ (extraidos aqui ou empurrados pelo PC)? */
    static boolean pronto(Context c) {
        File d = destino(c);
        return d != null && new File(d, MARCA).isFile();
    }

    /** as OBBs que existem (pasta obb do app); vazio = nao copiaram as OBBs */
    static List<File> obbs(Context c) {
        List<File> r = new ArrayList<>();
        File d = c.getObbDir();
        for (String pre : OBBS) {
            File[] fs = d == null ? null : d.listFiles();
            if (fs == null) continue;
            java.util.Arrays.sort(fs);
            for (File f : fs)
                if (f.isFile() && f.getName().matches("^" + pre + "\\.[0-9]+\\.jp\\.konami\\.mgs3hd\\.shield\\.obb$")) { r.add(f); break; }
        }
        return r;
    }

    // ---------------------------------------------------------------- leitura do ZIP

    private static List<Entrada> diretorio(File obb) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(obb, "r"); FileChannel ch = raf.getChannel()) {
            long tam = ch.size();
            int janela = (int) Math.min(tam, 65557);
            ByteBuffer fim = ByteBuffer.allocate(janela).order(ByteOrder.LITTLE_ENDIAN);
            ch.read(fim, tam - janela);
            int eocd = -1;
            for (int i = janela - 22; i >= 0; i--) if (fim.getInt(i) == 0x06054b50) { eocd = i; break; }
            if (eocd < 0) throw new IOException(obb.getName() + ": fim do diretorio central nao encontrado");
            int n = fim.getShort(eocd + 10) & 0xffff;
            long cdTam = fim.getInt(eocd + 12) & 0xffffffffL, cdIni = fim.getInt(eocd + 16) & 0xffffffffL;
            ByteBuffer cd = ByteBuffer.allocate((int) cdTam).order(ByteOrder.LITTLE_ENDIAN);
            while (cd.hasRemaining()) if (ch.read(cd, cdIni + cd.position()) < 0) throw new IOException("diretorio central truncado");
            List<Entrada> l = new ArrayList<>(n);
            int p = 0;
            byte[] nome = new byte[1024];
            for (int k = 0; k < n; k++) {
                if (cd.getInt(p) != 0x02014b50) throw new IOException(obb.getName() + ": entrada " + k + " invalida");
                Entrada e = new Entrada();
                e.metodo = cd.getShort(p + 10) & 0xffff;
                e.crc = cd.getInt(p + 16) & 0xffffffffL;
                e.comprimido = cd.getInt(p + 20) & 0xffffffffL;
                e.tamanho = cd.getInt(p + 24) & 0xffffffffL;
                int ln = cd.getShort(p + 28) & 0xffff, lx = cd.getShort(p + 30) & 0xffff, lc = cd.getShort(p + 32) & 0xffff;
                e.local = cd.getInt(p + 42) & 0xffffffffL;
                cd.position(p + 46); cd.get(nome, 0, ln);
                e.nome = new String(nome, 0, ln, "UTF-8");
                e.obb = obb;
                p += 46 + ln + lx + lc;
                if (e.nome.endsWith("/")) continue;                         // pasta
                if (e.nome.startsWith("/") || e.nome.contains("..")) throw new IOException("nome perigoso no ZIP: " + e.nome);
                if (e.metodo != 0 && e.metodo != 8) throw new IOException(e.nome + ": compressao " + e.metodo);
                l.add(e);
            }
            return l;
        }
    }

    /** extrai um arquivo; o canal e da thread (posicoes absolutas, sem estado compartilhado) */
    private static void extraiUm(FileChannel ch, Entrada e, File dst, byte[] buf, AtomicLong feito) throws IOException {
        ByteBuffer cab = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN);
        ch.read(cab, e.local);
        if (cab.getInt(0) != 0x04034b50) throw new IOException(e.nome + ": cabecalho local invalido");
        long dados = e.local + 30 + (cab.getShort(26) & 0xffff) + (cab.getShort(28) & 0xffff);
        File tmp = new File(dst.getPath() + ".tmp");
        CRC32 crc = new CRC32();
        long escrito = 0;
        InputStream bruto = new LimitadoEm(ch, dados, e.comprimido);
        Inflater inf = e.metodo == 8 ? new Inflater(true) : null;
        try (InputStream in = inf != null ? new InflaterInputStream(bruto, inf, 1 << 16) : bruto;
             FileOutputStream out = new FileOutputStream(tmp)) {
            int r;
            while ((r = in.read(buf)) > 0) {
                out.write(buf, 0, r); crc.update(buf, 0, r); escrito += r; feito.addAndGet(r);
            }
        } finally {
            if (inf != null) inf.end();
        }
        if (escrito != e.tamanho || crc.getValue() != e.crc) {
            tmp.delete();
            feito.addAndGet(-escrito);                 // a tentativa nao conta no progresso
            throw new CrcErrado(e.nome + ": CRC/tamanho errado (" + escrito + " de " + e.tamanho + ")");
        }
        if (dst.exists()) dst.delete();
        if (!tmp.renameTo(dst)) throw new IOException("nao renomeou " + tmp);
    }

    /** InputStream sobre um trecho do arquivo, por posicao absoluta (thread-safe por canal) */
    private static final class LimitadoEm extends InputStream {
        private final FileChannel ch; private long pos; private long resta;
        LimitadoEm(FileChannel ch, long ini, long tam) { this.ch = ch; pos = ini; resta = tam; }
        @Override public int read() throws IOException { byte[] b = new byte[1]; return read(b, 0, 1) < 0 ? -1 : b[0] & 0xff; }
        @Override public int read(byte[] b, int o, int n) throws IOException {
            if (resta <= 0) return -1;
            int r = ch.read(ByteBuffer.wrap(b, o, (int) Math.min(n, resta)), pos);
            if (r <= 0) return -1;
            pos += r; resta -= r; return r;
        }
    }

    // ---------------------------------------------------------------- conferencia

    /** as OBBs estao la? (podem ter sido apagadas depois da extracao; ai nao ha o que conferir) */
    static boolean temObbs(Context c) { return obbs(c).size() >= OBBS.length; }

    private static List<Entrada> lista(List<File> obbs) throws IOException {
        List<Entrada> todas = new ArrayList<>();
        for (File o : obbs) todas.addAll(diretorio(o));
        return todas;
    }

    /**
     * Rapido (so o diretorio central das OBBs + tamanho dos arquivos): quantos arquivos faltam ou
     * estao com tamanho errado. Bloqueante, chame fora da thread da interface.
     * Devolve -1 quando nao da para conferir (sem OBBs, OBB ilegivel, sem pasta).
     */
    static int pendentes(Context c) {
        File dst = destino(c);
        List<File> obbs = obbs(c);
        if (dst == null || obbs.size() < OBBS.length) return -1;
        try {
            return confere(lista(obbs), dst, false, new Resumo(), null).size();
        } catch (IOException e) {
            return -1;
        }
    }

    /** soma dos tamanhos, para a barra */
    private static long soma(List<Entrada> l) {
        long s = 0;
        for (Entrada e : l) s += e.tamanho;
        return s;
    }

    /**
     * Compara cada entrada das OBBs com o que esta em dst e devolve SO as que precisam ser
     * extraidas de novo: nao existe, tamanho diferente e, se profundo, CRC32 diferente.
     */
    private static List<Entrada> confere(List<Entrada> todas, File dst, boolean profundo, Resumo r, Andamento and) {
        r.total = todas.size();
        List<Entrada> pend = new ArrayList<>();
        List<Entrada> bons = new ArrayList<>();
        int falta = 0, tam = 0;
        long totalBytes = soma(todas), visto = 0;
        for (int k = 0; k < todas.size(); k++) {
            Entrada e = todas.get(k);
            File f = new File(dst, e.nome);
            if (!f.isFile()) { falta++; pend.add(e); }
            else if (f.length() != e.tamanho) { tam++; pend.add(e); }
            else bons.add(e);
            visto += e.tamanho;
            if (and != null && (k & 1023) == 0) and.andou(CONFERINDO, profundo ? 0 : visto, profundo ? 1 : totalBytes, k, todas.size(), e.nome);
        }
        r.faltando = falta; r.tamanhoErrado = tam;
        int ruins = 0;
        if (profundo && !bons.isEmpty()) {
            List<Entrada> ruim = crcDoQueEstaNoDisco(bons, dst, and);
            ruins = ruim.size();
            pend.addAll(ruim);
        }
        r.corrompidos = ruins;
        return pend;
    }

    /** CRC32 de cada arquivo ja extraido, contra o CRC do diretorio central; devolve os que nao batem */
    private static List<Entrada> crcDoQueEstaNoDisco(final List<Entrada> bons, final File dst, final Andamento and) {
        sortMaioresPrimeiro(bons);
        final long totalBytes = soma(bons);
        final AtomicLong lido = new AtomicLong();
        final AtomicInteger proxima = new AtomicInteger(), prontos = new AtomicInteger();
        final AtomicReference<String> erro = new AtomicReference<>(), atual = new AtomicReference<>("");
        final ConcurrentLinkedQueue<Entrada> ruim = new ConcurrentLinkedQueue<>();
        paralelo(bons, proxima, erro, new Trabalho() {
            @Override public void faz(Entrada e, byte[] buf, Map<File, FileChannel> canais) throws IOException {
                atual.set(e.nome);
                CRC32 crc = new CRC32();
                boolean ok = true;
                try (FileInputStream in = new FileInputStream(new File(dst, e.nome))) {
                    int n;
                    while ((n = in.read(buf)) > 0) { crc.update(buf, 0, n); lido.addAndGet(n); }
                } catch (IOException x) {
                    ok = false;                                    // nao leu direito = tratar como corrompido
                }
                if (!ok || crc.getValue() != e.crc) ruim.add(e);
                prontos.incrementAndGet();
            }
        }, new Runnable() {
            @Override public void run() {
                if (and != null) and.andou(CONFERINDO, lido.get(), totalBytes, prontos.get(), bons.size(), atual.get());
            }
        });
        return new ArrayList<>(ruim);
    }

    // ---------------------------------------------------------------- extracao

    private interface Trabalho {
        void faz(Entrada e, byte[] buf, Map<File, FileChannel> canais) throws Exception;
    }

    private static void sortMaioresPrimeiro(List<Entrada> l) {
        // maiores primeiro: as threads terminam juntas
        Collections.sort(l, new Comparator<Entrada>() {
            @Override public int compare(Entrada a, Entrada b) { return Long.compare(b.tamanho, a.tamanho); }
        });
    }

    /** roda w em cada entrada, em 2 a 4 threads; aCada roda a cada 250 ms na thread de quem chamou */
    private static void paralelo(final List<Entrada> lista, final AtomicInteger proxima, final AtomicReference<String> erro,
                                 final Trabalho w, Runnable aCada) {
        int nThreads = Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors()));
        Thread[] ts = new Thread[nThreads];
        for (int t = 0; t < nThreads; t++) {
            ts[t] = new Thread(new Runnable() {
                @Override public void run() {
                    byte[] buf = new byte[1 << 17];
                    Map<File, FileChannel> canais = new java.util.HashMap<>();
                    try {
                        int k;
                        while (erro.get() == null && (k = proxima.getAndIncrement()) < lista.size())
                            w.faz(lista.get(k), buf, canais);
                    } catch (Throwable x) {
                        erro.compareAndSet(null, x.getMessage() != null ? x.getMessage() : x.toString());
                    } finally {
                        for (FileChannel ch : canais.values()) try { ch.close(); } catch (IOException ignorado) { }
                    }
                }
            }, "MGS3 extrai OBB " + t);
            ts[t].start();
        }
        while (true) {
            boolean vivo = false;
            for (Thread t : ts) vivo |= t.isAlive();
            if (aCada != null) aCada.run();
            if (!vivo) break;
            try { Thread.sleep(250); } catch (InterruptedException ignorado) { }
        }
    }

    /**
     * Confere e, se preciso, repara. Bloqueante (chame fora da thread da interface).
     * profundo = confere tambem o CRC32 de cada arquivo ja extraido (le ~7 GB do disco).
     * Devolve null = ok, ou o erro. r diz o que foi achado e refeito.
     */
    static String sincroniza(Context c, boolean profundo, Resumo r, Andamento and) {
        final File dst = destino(c);
        if (dst == null) return Textos.t("Armazenamento do app indisponível.");
        List<File> obbs = obbs(c);
        if (obbs.size() < OBBS.length)
            return Textos.t("Faltam as OBBs do jogo. Copie main.15 e patch.6 para Android/obb/jp.konami.mgs3hd.shield/ e abra de novo.");
        if (and != null) and.andou(LENDO, 0, 0, 0, 0, null);
        List<Entrada> todas;
        try {
            todas = lista(obbs);
        } catch (IOException e) {
            return Textos.f("OBB ilegível: %s", e.getMessage());
        }
        return sincronizaPara(todas, dst, profundo, true, r, and);
    }

    /** Extrai tudo o que falta (sem a conferencia profunda). Mantido para quem so quer o progresso simples. */
    static String extrai(Context c, final Progresso prog) {
        return sincroniza(c, false, new Resumo(), adapta(prog));
    }

    /** O mesmo caminho sem nada do Android (teste no PC: lsfg_teste/TesteExtrator.java). */
    static String extraiObbs(List<File> obbs, File dst, Progresso prog) {
        return extraiObbs(obbs, dst, false, new Resumo(), adapta(prog));
    }

    /** idem, com a conferencia profunda opcional e o resumo do que foi achado/refeito */
    static String extraiObbs(List<File> obbs, File dst, boolean profundo, Resumo r, Andamento and) {
        List<Entrada> todas;
        try {
            todas = lista(obbs);
        } catch (IOException e) {
            return Textos.f("OBB ilegível: %s", e.getMessage());
        }
        return sincronizaPara(todas, dst, profundo, false, r, and);
    }

    private static Andamento adapta(final Progresso p) {
        if (p == null) return null;
        return new Andamento() {
            @Override public void andou(int fase, long feito, long total, int arq, int totArq, String atual) {
                if (fase == EXTRAINDO) p.andou(feito, total, arq, totArq);
            }
        };
    }

    private static String sincronizaPara(List<Entrada> todas, File dst, boolean profundo, boolean checaEspaco, Resumo r, Andamento and) {
        r.faltando = r.tamanhoErrado = r.corrompidos = r.refeitos = 0;
        List<Entrada> pend = confere(todas, dst, profundo, r, and);
        if (!pend.isEmpty()) {
            long falta = soma(pend);
            if (checaEspaco) {
                long livre = new StatFs(dst.getPath()).getAvailableBytes();
                if (livre < falta + (256L << 20))
                    return Textos.f("Espaço insuficiente: precisa de %.1f GB livres, há %.1f GB.",
                            (falta + (256L << 20)) / 1e9, livre / 1e9);
            }
            String erro = extraiLista(pend, dst, falta, r, and);
            if (erro != null) return erro;
        }
        try (FileOutputStream m = new FileOutputStream(new File(dst, MARCA))) {
            m.write(("main.15 + patch.6 (extraido no aparelho, " + todas.size() + " arquivos)\n").getBytes("UTF-8"));
        } catch (IOException e) {
            return Textos.f("Não gravou o marcador: %s", e.getMessage());
        }
        return null;
    }

    /** extrai so a lista dada (o que falta ou esta ruim), conferindo o CRC32 de cada um */
    private static String extraiLista(final List<Entrada> pend, final File dst, final long total, final Resumo r, final Andamento and) {
        sortMaioresPrimeiro(pend);
        final AtomicLong feito = new AtomicLong();
        final AtomicInteger proxima = new AtomicInteger(), arquivos = new AtomicInteger();
        final AtomicReference<String> erro = new AtomicReference<>(), atual = new AtomicReference<>("");
        final ConcurrentLinkedQueue<String> danificados = new ConcurrentLinkedQueue<>();
        paralelo(pend, proxima, erro, new Trabalho() {
            @Override public void faz(Entrada e, byte[] buf, Map<File, FileChannel> canais) throws Exception {
                File f = new File(dst, e.nome);
                File pai = f.getParentFile();
                if (pai != null && !pai.isDirectory() && !pai.mkdirs() && !pai.isDirectory()) throw new IOException("nao criou " + pai);
                FileChannel ch = canais.get(e.obb);
                if (ch == null) { ch = new RandomAccessFile(e.obb, "r").getChannel(); canais.put(e.obb, ch); }
                atual.set(e.nome);
                try {
                    try {
                        extraiUm(ch, e, f, buf, feito);
                    } catch (CrcErrado x) {
                        extraiUm(ch, e, f, buf, feito);       // 2a tentativa: leitura ruim passageira
                    }
                    arquivos.incrementAndGet();
                } catch (CrcErrado x) {
                    danificados.add(e.nome);                   // dado ruim dentro da OBB: segue com os outros
                }
            }
        }, new Runnable() {
            @Override public void run() {
                if (and != null) and.andou(EXTRAINDO, feito.get(), total, arquivos.get(), pend.size(), atual.get());
            }
        });
        r.refeitos = arquivos.get();
        if (erro.get() != null) return Textos.f("Falha ao extrair: %s", erro.get());
        if (!danificados.isEmpty())
            return Textos.f("Dados danificados dentro da OBB (%d arquivos, ex.: %s). Copie a OBB de novo para o celular e tente outra vez.",
                    danificados.size(), danificados.peek());
        return null;
    }
}
