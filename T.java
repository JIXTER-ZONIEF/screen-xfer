import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.ConvolveOp;
import java.awt.image.Kernel;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;

/**
 * Tests executables de l'aller-retour E -> capture -> D.
 *
 * Tout tourne en headless : les images sont rendues dans des BufferedImage par la methode de
 * dessin de E elle-meme (E.r), pas par une reimplementation.
 *
 * Lancement : ./run-tests.sh
 */
public class T {

    static final int W = 1024;
    static final int H = 768;
    static final int SIZE = 325 * 1024; // 332800 octets, l'archive .7z du cas reel
    static final int[] BLOCKS = {2, 3, 4, 6};

    static int passed;
    static int failed;
    static final List<String> failures = new ArrayList<String>();
    /** Pour le tableau final : niveau de capture le plus degrade encore decodable, par bloc. */
    static final java.util.Map<Integer, String> minQuality = new java.util.TreeMap<Integer, String>();
    static final java.util.Map<Integer, Integer> frameCount = new java.util.TreeMap<Integer, Integer>();

    // ------------------------------------------------------------------ niveaux de capture

    /** Un niveau de degradation, du plus propre au plus abime. */
    static class Quality {
        final String name;
        final double scale;
        final int blur; // 0 = aucun, sinon taille du noyau gaussien
        final double light; // facteur d'eclairage du coin le plus sombre
        final float jpeg; // <0 = pas de JPEG

        Quality(String name, double scale, int blur, double light, float jpeg) {
            this.name = name;
            this.scale = scale;
            this.blur = blur;
            this.light = light;
            this.jpeg = jpeg;
        }
    }

    static final Quality[] LEVELS = {
        new Quality("carte d'acquisition (PNG 1:1)", 1.0, 0, 1.00, -1f),
        new Quality("photo nette", 1.2, 3, 0.92, 0.92f),
        new Quality("photo correcte", 0.9, 3, 0.85, 0.80f),
        new Quality("photo moyenne", 1.4, 5, 0.78, 0.70f),
    };

    public static void main(String[] args) throws Exception {
        byte[] data = pseudoRandom(SIZE, 20260814L);

        System.out.println("=== Test 1 : aller-retour complet, " + SIZE + " octets, " + W + "x" + H);
        for (int i = 0; i < BLOCKS.length; i++) {
            testRoundTrip(data, BLOCKS[i]);
        }

        System.out.println();
        System.out.println("=== Test 1b : temoin, une cellule inversee doit faire echouer le CRC");
        testWitnessCorruption(data);

        System.out.println();
        System.out.println("=== Test 2 : resistance a une capture degradee (redim + flou + eclairage + JPEG)");
        for (int i = 0; i < BLOCKS.length; i++) {
            testDegraded(data, BLOCKS[i]);
        }

        System.out.println();
        System.out.println("=== Test 3 : image manquante signalee au lieu d'un fichier tronque");
        testMissingFrame();

        System.out.println();
        summaryTable();

        System.out.println();
        System.out.println("=== Bilan : " + passed + " reussis, " + failed + " echoues");
        for (int i = 0; i < failures.size(); i++) {
            System.out.println("  ECHEC " + failures.get(i));
        }
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ tests

    static void testRoundTrip(byte[] data, int block) {
        BufferedImage[] images = render(data, block);
        frameCount.put(Integer.valueOf(block), Integer.valueOf(images.length));
        String label = "bloc " + block + " (" + E.cols + "x" + E.rows + ", " + E.cap + " o/img, "
                + images.length + " images)";
        try {
            byte[] got = decodeAll(images, E.cols, E.rows);
            check(label + " : " + got.length + " octets reconstitues", java.util.Arrays.equals(data, got));
        } catch (RuntimeException e) {
            check(label + " : " + e.getMessage(), false);
        }
    }

    /**
     * Temoin anti-vacuous-green : si on retire la verification CRC, ce test doit passer au vert
     * a tort. Une cellule de donnees inversee doit etre rejetee, pas silencieusement acceptee.
     */
    static void testWitnessCorruption(byte[] data) {
        BufferedImage[] images = render(data, 4);
        BufferedImage img = images[0];
        int b = E.B;
        int x = E.M + 2 * b + 10 * b; // cellule (10, 10) de la zone de donnees
        int y = E.M + 2 * b + 10 * b;
        int before = img.getRGB(x + b / 2, y + b / 2);
        int inverted = (before & 0xFFFFFF) == 0 ? 0xFFFFFF : 0x000000;
        Graphics2D g = img.createGraphics();
        g.setColor(new java.awt.Color(inverted));
        g.fillRect(x, y, b, b);
        g.dispose();
        D.Frame f = D.decode(img, E.cols, E.rows);
        check("cellule inversee -> rejet (" + (f.ok() ? "acceptee a tort" : f.error) + ")", !f.ok());
    }

    static void testDegraded(byte[] data, int block) throws IOException {
        BufferedImage[] images = render(data, block);
        int cols = E.cols;
        int rows = E.rows;
        // Echantillon de 4 images reparties, suffisant et rapide.
        int[] sample = spread(images.length, 4);

        String best = "aucun (echoue meme sur PNG 1:1)";
        for (int l = 0; l < LEVELS.length; l++) {
            Quality q = LEVELS[l];
            boolean allOk = true;
            String why = "";
            for (int s = 0; s < sample.length; s++) {
                int idx = sample[s];
                BufferedImage bad = degrade(images[idx], q);
                D.Frame f = D.decode(bad, cols, rows);
                if (!f.ok() || f.index != idx) {
                    allOk = false;
                    why = f.ok() ? "index " + f.index + " au lieu de " + idx : f.error;
                    break;
                }
            }
            System.out.println("  bloc " + block + " / " + q.name + " -> " + (allOk ? "OK" : "echec (" + why + ")"));
            if (allOk) {
                best = q.name;
            } else {
                break;
            }
        }
        minQuality.put(Integer.valueOf(block), best);
        // Assertion : le mode nominal (bloc 4) doit survivre a une vraie photo de telephone.
        if (block == 4) {
            check("bloc 4 survit au niveau \"photo correcte\"",
                    best.equals("photo correcte") || best.equals("photo moyenne"));
        }
        check("bloc " + block + " decodable au moins en capture propre", !best.startsWith("aucun"));
    }

    static void testMissingFrame() throws IOException {
        byte[] data = pseudoRandom(30 * 1024, 7L);
        BufferedImage[] images = render(data, 4);
        int cols = E.cols;
        int rows = E.rows;

        File dir = tempDir("xfer-missing");
        for (int i = 0; i < images.length; i++) {
            ImageIO.write(images[i], "png", new File(dir, String.format("img-%03d.png", Integer.valueOf(i + 1))));
        }
        int dropped = images.length / 2; // index 0-based
        File victim = new File(dir, String.format("img-%03d.png", Integer.valueOf(dropped + 1)));
        check("image temoin supprimee : " + victim.getName(), victim.delete());

        File out = new File(dir, "sortie.bin");
        D.Result res = D.run(dir, cols, rows, out);

        check("decodage refuse quand une image manque", !res.ok);
        check("numero manquant signale = " + (dropped + 1),
                res.missing.size() == 1 && res.missing.get(0).intValue() == dropped + 1);
        check("aucun fichier tronque ecrit", !out.exists());

        // Temoin inverse : avec l'image remise, le meme dossier doit decoder correctement.
        ImageIO.write(images[dropped], "png", victim);
        D.Result res2 = D.run(dir, cols, rows, out);
        check("image remise -> decodage complet", res2.ok && out.length() == data.length);
        deleteDir(dir);
    }

    // ------------------------------------------------------------------ rendu / decodage

    /** Rend toutes les images via la methode de dessin de E, sans passer par l'ecran. */
    static BufferedImage[] render(byte[] data, int block) {
        E.d = data;
        E.B = block;
        E.g(W, H);
        BufferedImage[] out = new BufferedImage[E.n];
        for (int i = 0; i < E.n; i++) {
            BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            E.r(g, i, W, H);
            g.dispose();
            out[i] = img;
        }
        return out;
    }

    static byte[] decodeAll(BufferedImage[] images, int cols, int rows) {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        for (int i = 0; i < images.length; i++) {
            D.Frame f = D.decode(images[i], cols, rows);
            if (!f.ok()) {
                throw new RuntimeException("image " + (i + 1) + " rejetee : " + f.error);
            }
            if (f.index != i) {
                throw new RuntimeException("image " + (i + 1) + " : index " + f.index + " inattendu");
            }
            if (f.total != images.length) {
                throw new RuntimeException("image " + (i + 1) + " : total " + f.total + " inattendu");
            }
            bo.write(f.payload, 0, f.payload.length);
        }
        return bo.toByteArray();
    }

    // ------------------------------------------------------------------ degradation

    /** Simule une photo d'ecran : redimensionnement, flou, gradient d'eclairage, JPEG. */
    static BufferedImage degrade(BufferedImage src, Quality q) throws IOException {
        BufferedImage img = src;
        if (q.scale != 1.0) {
            img = scale(img, q.scale);
        }
        if (q.blur > 0) {
            img = blur(img, q.blur);
        }
        if (q.light < 1.0) {
            img = light(img, q.light);
        }
        if (q.jpeg > 0) {
            img = jpeg(img, q.jpeg);
        }
        return img;
    }

    static BufferedImage scale(BufferedImage src, double factor) {
        int w = (int) (src.getWidth() * factor);
        int h = (int) (src.getHeight() * factor);
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();
        return out;
    }

    static BufferedImage blur(BufferedImage src, int size) {
        float[] k = gaussian(size);
        BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_RGB);
        new ConvolveOp(new Kernel(size, size, k), ConvolveOp.EDGE_NO_OP, null).filter(src, out);
        return out;
    }

    static float[] gaussian(int size) {
        double sigma = size / 3.0;
        float[] k = new float[size * size];
        int c = size / 2;
        double sum = 0;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                double d2 = (x - c) * (x - c) + (y - c) * (y - c);
                double v = Math.exp(-d2 / (2 * sigma * sigma));
                k[y * size + x] = (float) v;
                sum += v;
            }
        }
        for (int i = 0; i < k.length; i++) {
            k[i] /= (float) sum;
        }
        return k;
    }

    /** Gradient d'eclairage diagonal : un coin plus sombre, comme une photo mal eclairee. */
    static BufferedImage light(BufferedImage src, double min) {
        int w = src.getWidth();
        int h = src.getHeight();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double fx = (double) x / (w - 1);
                double fy = (double) y / (h - 1);
                double f = min + (1 - min) * (0.5 * fx + 0.5 * (1 - fy));
                int p = src.getRGB(x, y);
                int r = clamp((int) (((p >> 16) & 255) * f));
                int g = clamp((int) (((p >> 8) & 255) * f));
                int b = clamp((int) ((p & 255) * f));
                out.setRGB(x, y, (r << 16) | (g << 8) | b);
            }
        }
        return out;
    }

    static int clamp(int v) {
        return v < 0 ? 0 : (v > 255 ? 255 : v);
    }

    static BufferedImage jpeg(BufferedImage src, float quality) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ImageWriteParam param = writer.getDefaultWriteParam();
        param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        param.setCompressionQuality(quality);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ImageOutputStream ios = ImageIO.createImageOutputStream(bo);
        writer.setOutput(ios);
        writer.write(null, new IIOImage(src, null, null), param);
        ios.close();
        writer.dispose();
        return ImageIO.read(new ByteArrayInputStream(bo.toByteArray()));
    }

    // ------------------------------------------------------------------ utilitaires

    static byte[] pseudoRandom(int size, long seed) {
        byte[] d = new byte[size];
        new Random(seed).nextBytes(d);
        return d;
    }

    static int[] spread(int total, int count) {
        if (total <= count) {
            int[] all = new int[total];
            for (int i = 0; i < total; i++) {
                all[i] = i;
            }
            return all;
        }
        int[] out = new int[count];
        for (int i = 0; i < count; i++) {
            out[i] = (int) ((long) i * (total - 1) / (count - 1));
        }
        return out;
    }

    static File tempDir(String prefix) throws IOException {
        File f = File.createTempFile(prefix, "");
        if (!f.delete() || !f.mkdir()) {
            throw new IOException("impossible de creer le dossier temporaire " + f);
        }
        return f;
    }

    static void deleteDir(File dir) {
        File[] files = dir.listFiles();
        if (files != null) {
            for (int i = 0; i < files.length; i++) {
                files[i].delete();
            }
        }
        dir.delete();
    }

    static void check(String label, boolean ok) {
        if (ok) {
            passed++;
            System.out.println("  [OK]     " + label);
        } else {
            failed++;
            failures.add(label);
            System.out.println("  [ECHEC]  " + label);
        }
    }

    static void summaryTable() {
        System.out.println("=== Recapitulatif : " + SIZE + " octets (325 Ko) en " + W + "x" + H);
        System.out.println();
        System.out.println("  bloc | grille    | octets/image | images | qualite de capture minimale");
        System.out.println("  -----+-----------+--------------+--------+----------------------------");
        for (int i = 0; i < BLOCKS.length; i++) {
            Integer b = Integer.valueOf(BLOCKS[i]);
            E.d = new byte[SIZE];
            E.B = BLOCKS[i];
            E.g(W, H);
            System.out.println(String.format(
                    "  %4d | %4dx%-4d | %12d | %6d | %s",
                    b,
                    Integer.valueOf(E.cols),
                    Integer.valueOf(E.rows),
                    Integer.valueOf(E.cap),
                    frameCount.get(b),
                    minQuality.get(b)));
        }
    }
}
