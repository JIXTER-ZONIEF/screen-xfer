import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;

/**
 * Decodeur : reconstitue un fichier a partir de captures d'ecran de damiers produits par E.
 *
 * Usage : java D &lt;dossierImages&gt; &lt;cols&gt; &lt;rows&gt; &lt;fichierSortie&gt;
 *
 * cols et rows sont les deux nombres affiches par E au demarrage. Le decodeur ne cherche
 * volontairement PAS a les deviner : mesurer l'epaisseur de bordure sur une photo floue est
 * trop fragile et fait echouer tout le decodage.
 *
 * Aucune correction d'erreur : une image est soit parfaite (magie + bornes + CRC32), soit rejetee.
 */
public class D {

    /** Longueur de charge utile codee sur 2 octets : plafond dur du format. */
    static final int MAX_LEN = 65535;

    /** Resultat du decodage d'une seule image. */
    public static class Frame {
        public int index;
        public int total;
        public byte[] payload;
        /** null si le decodage a reussi, sinon la raison du rejet. */
        public String error;

        public boolean ok() {
            return error == null;
        }

        static Frame ko(String reason) {
            Frame f = new Frame();
            f.error = reason;
            return f;
        }
    }

    /** Resultat du decodage d'un dossier complet. */
    public static class Result {
        public boolean ok;
        public int total;
        /** Numeros manquants tels qu'ils s'affichent a l'ecran (index + 1). */
        public List<Integer> missing = new ArrayList<Integer>();
        public long crc;
        public long size;
    }

    // ------------------------------------------------------------------ pixels

    /** Luminance ITU-R 601-2 de chaque pixel, ligne par ligne. */
    public static int[] toGray(BufferedImage img) {
        int w = img.getWidth();
        int h = img.getHeight();
        int[] rgb = img.getRGB(0, 0, w, h, null, 0, w);
        int[] gray = new int[rgb.length];
        for (int i = 0; i < rgb.length; i++) {
            int p = rgb[i];
            int r = (p >> 16) & 255;
            int g = (p >> 8) & 255;
            int b = p & 255;
            gray[i] = (r * 299 + g * 587 + b * 114) / 1000;
        }
        return gray;
    }

    /** Seuil global par la methode d'Otsu (maximisation de la variance inter-classes). */
    public static int otsu(int[] hist, int total) {
        long sum = 0;
        for (int i = 0; i < 256; i++) {
            sum += (long) i * hist[i];
        }
        long sumB = 0;
        int wB = 0;
        double best = -1;
        int threshold = 0;
        for (int t = 0; t < 256; t++) {
            wB += hist[t];
            if (wB == 0) {
                continue;
            }
            int wF = total - wB;
            if (wF == 0) {
                break;
            }
            sumB += (long) t * hist[t];
            double meanB = (double) sumB / wB;
            double meanF = (double) (sum - sumB) / wF;
            double between = (double) wB * wF * (meanB - meanF) * (meanB - meanF);
            if (between > best) {
                best = between;
                threshold = t;
            }
        }
        return threshold;
    }

    // ------------------------------------------------------------------ image

    /** Decode une capture. Rend une Frame en erreur plutot que de lever une exception. */
    public static Frame decode(BufferedImage img, int cols, int rows) {
        int w = img.getWidth();
        int h = img.getHeight();
        int[] gray = toGray(img);

        int[] hist = new int[256];
        for (int i = 0; i < gray.length; i++) {
            hist[gray[i]]++;
        }
        int threshold = otsu(hist, gray.length);

        // Boite englobante de tout ce qui est sombre = le rectangle noir exterieur.
        int x0 = w;
        int y0 = h;
        int x1 = -1;
        int y1 = -1;
        for (int y = 0; y < h; y++) {
            int off = y * w;
            for (int x = 0; x < w; x++) {
                if (gray[off + x] <= threshold) {
                    if (x < x0) {
                        x0 = x;
                    }
                    if (x > x1) {
                        x1 = x;
                    }
                    if (y < y0) {
                        y0 = y;
                    }
                    if (y > y1) {
                        y1 = y;
                    }
                }
            }
        }
        if (x1 < 0) {
            return Frame.ko("aucun pixel sombre");
        }

        // Le cadre exterieur fait cols+4 cellules de large (donnees + bordure + silence x2).
        double cw = (x1 - x0 + 1) / (cols + 4.0);
        double ch = (y1 - y0 + 1) / (rows + 4.0);
        if (cw < 1.0 || ch < 1.0) {
            return Frame.ko(
                    "cadre trop petit : " + (x1 - x0 + 1) + "x" + (y1 - y0 + 1) + " px pour " + cols + "x" + rows);
        }
        double dx = x0 + 2 * cw;
        double dy = y0 + 2 * ch;

        // Rayon d'echantillonnage au centre de la cellule. Il DOIT pouvoir valoir 0 :
        // sinon on deborde sur les cellules voisines quand les blocs sont petits.
        int rx = (int) (cw * 0.3);
        int ry = (int) (ch * 0.3);

        int nbytes = cols * rows / 8;
        byte[] buf = new byte[nbytes];
        for (int t = 0; t < nbytes * 8; t++) {
            int r = t / cols;
            int c = t % cols;
            if (r >= rows) {
                break;
            }
            int cx = (int) (dx + (c + 0.5) * cw);
            int cy = (int) (dy + (r + 0.5) * ch);
            long sum = 0;
            int count = 0;
            for (int yy = cy - ry; yy <= cy + ry; yy++) {
                if (yy < 0 || yy >= h) {
                    continue;
                }
                for (int xx = cx - rx; xx <= cx + rx; xx++) {
                    if (xx < 0 || xx >= w) {
                        continue;
                    }
                    sum += gray[yy * w + xx];
                    count++;
                }
            }
            if (count == 0) {
                continue;
            }
            if (sum / count <= threshold) {
                buf[t >> 3] |= (byte) (1 << (7 - (t & 7)));
            }
        }

        return parse(buf, nbytes);
    }

    /** Verifie l'en-tete de 11 octets et le CRC32 de la charge utile. */
    static Frame parse(byte[] buf, int nbytes) {
        if ((buf[0] & 255) != 0xA5) {
            return Frame.ko("magie absente (0x" + Integer.toHexString(buf[0] & 255) + ")");
        }
        int index = ((buf[1] & 255) << 8) | (buf[2] & 255);
        int total = ((buf[3] & 255) << 8) | (buf[4] & 255);
        int len = ((buf[5] & 255) << 8) | (buf[6] & 255);
        int cap = Math.min(nbytes - 11, MAX_LEN);

        if (total <= 0) {
            return Frame.ko("total d'images invalide : " + total);
        }
        if (index >= total) {
            return Frame.ko("index " + index + " >= total " + total);
        }
        if (len <= 0 || len > cap) {
            return Frame.ko("longueur " + len + " hors bornes (capacite " + cap + ")");
        }

        CRC32 crc = new CRC32();
        crc.update(buf, 0, 7 + len);
        long expected = ((long) (buf[7 + len] & 255) << 24)
                | ((long) (buf[8 + len] & 255) << 16)
                | ((long) (buf[9 + len] & 255) << 8)
                | (buf[10 + len] & 255);
        if (crc.getValue() != expected) {
            return Frame.ko("CRC32 invalide");
        }

        Frame f = new Frame();
        f.index = index;
        f.total = total;
        f.payload = new byte[len];
        System.arraycopy(buf, 7, f.payload, 0, len);
        return f;
    }

    // ------------------------------------------------------------------ dossier

    /** Decode tout un dossier de captures et ecrit le fichier reconstitue si rien ne manque. */
    public static Result run(File dir, int cols, int rows, File out) throws IOException {
        Result res = new Result();

        File[] files = dir.listFiles();
        if (files == null) {
            System.out.println("Dossier illisible : " + dir);
            return res;
        }
        Arrays.sort(files);

        Map<Integer, byte[]> frames = new TreeMap<Integer, byte[]>();
        int total = -1;
        for (int i = 0; i < files.length; i++) {
            File file = files[i];
            if (file.isDirectory()) {
                continue;
            }
            BufferedImage img;
            try {
                img = ImageIO.read(file);
            } catch (Exception e) {
                img = null;
            }
            if (img == null) {
                continue; // pas une image lisible par ImageIO : on ignore
            }
            Frame f = decode(img, cols, rows);
            if (!f.ok()) {
                System.out.println(file.getName() + " -> ECHEC (" + f.error + ")");
                continue;
            }
            System.out.println(file.getName() + " -> image " + (f.index + 1) + "/" + f.total + " OK");
            total = f.total;
            frames.put(Integer.valueOf(f.index), f.payload);
        }

        if (total < 0) {
            System.out.println("Aucune image decodee : verifier cols/rows et les captures.");
            return res;
        }
        res.total = total;

        for (int i = 0; i < total; i++) {
            if (!frames.containsKey(Integer.valueOf(i))) {
                res.missing.add(Integer.valueOf(i + 1));
            }
        }
        if (!res.missing.isEmpty()) {
            System.out.println();
            System.out.println("Il manque " + res.missing.size() + " image(s) sur " + total + " :");
            System.out.println("  " + join(res.missing));
            System.out.println("Rien n'a ete ecrit. Refaire uniquement ces captures-la, puis relancer.");
            return res;
        }

        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        for (int i = 0; i < total; i++) {
            byte[] payload = frames.get(Integer.valueOf(i));
            bo.write(payload, 0, payload.length);
        }
        byte[] data = bo.toByteArray();

        FileOutputStream fos = new FileOutputStream(out);
        try {
            fos.write(data);
        } finally {
            fos.close();
        }

        CRC32 crc = new CRC32();
        crc.update(data);
        res.ok = true;
        res.size = data.length;
        res.crc = crc.getValue();
        System.out.println();
        System.out.println(total + " images OK -> " + out.getPath());
        System.out.println("taille = " + data.length + " octets");
        System.out.println("CRC32  = " + Long.toHexString(res.crc) + "   (doit egaler celui affiche par E)");
        return res;
    }

    static String join(List<Integer> numbers) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < numbers.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(numbers.get(i));
        }
        return sb.toString();
    }

    public static void main(String[] args) throws IOException {
        if (args.length < 4) {
            System.out.println("Usage : java D <dossierImages> <cols> <rows> <fichierSortie>");
            System.out.println("        cols et rows sont les deux nombres affiches par E.");
            System.exit(2);
        }
        File dir = new File(args[0]);
        int cols = Integer.parseInt(args[1]);
        int rows = Integer.parseInt(args[2]);
        File out = new File(args[3]);
        Result res = run(dir, cols, rows, out);
        System.exit(res.ok ? 0 : 1);
    }
}
