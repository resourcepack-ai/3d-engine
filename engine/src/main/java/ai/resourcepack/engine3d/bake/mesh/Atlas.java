package ai.resourcepack.engine3d.bake.mesh;

import ai.resourcepack.engine3d.text.Messages;
import ai.resourcepack.engine3d.bake.ObjCubed;
import ai.resourcepack.engine3d.bake.rig.Rig;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One texture for the whole model, {@code width} wide: each material's
 * base-colour image (times its colour factor) resampled into a square cell,
 * and untextured materials as flat swatches in one shared cell. obj³ draws a
 * model from a single texture, and a small one: it sits in the client's item
 * atlas beside every other model's.
 *
 * A material that repeats its image across a surface gets a cell with the
 * image in it that many times over, since nothing repeats it in the game.
 */
public final class Atlas {

    /** The most copies of an image side by side in its cell; a surface that repeats it more often gets it drawn bigger. */
    private static final int MOST_REPEATS = 8;
    /** How far past an image's edge a UV may be and still count as on it. */
    private static final double EPS = 1e-3;

    public final ObjCubed.Image image;
    private final double[][] uv;

    private Atlas(ObjCubed.Image image, double[][] uv) {
        this.image = image;
        this.uv = uv;
    }

    /** Vertex {@code v}'s UV in the atlas, v up (OBJ convention, as obj³ wants). */
    public double[] uvOf(int v) {
        return uv[v];
    }

    public static Atlas build(Rig rig, List<int[]> tris, int width) throws IOException {
        List<Rig.Material> mats = rig.materials;
        Set<Integer> used = new LinkedHashSet<>();
        for (int[] t : tris) used.add(t[3]);
        // Materials that draw an image the same way share a cell.
        List<Rig.Material> images = new ArrayList<>();
        Map<Integer, Integer> cellOfMaterial = new HashMap<>();
        List<Integer> swatches = new ArrayList<>();
        for (int mi : used) {
            Rig.Material m = mats.get(mi);
            if (m.image() == null) {
                swatches.add(mi);
                continue;
            }
            int found = -1;
            for (int k = 0; k < images.size(); k++) {
                Rig.Material o = images.get(k);
                if (o.image() == m.image() && o.cutoff() == m.cutoff() && Arrays.equals(o.factor(), m.factor())) found = k;
            }
            if (found < 0) {
                found = images.size();
                images.add(m);
            }
            cellOfMaterial.put(mi, found);
        }
        int cells = images.size() + (swatches.isEmpty() ? 0 : 1);
        int per = (int) Math.ceil(Math.sqrt(cells));
        int cell = width / per;
        int rows = (cells + per - 1) / per;
        int height = Math.max(1, rows * cell);
        byte[] data = new byte[width * height * 4];
        Arrays.fill(data, (byte) 255);

        // The stretch of UVs each cell's surfaces use, across then down: the image itself (0 to 1), or more where it repeats.
        double[][] tiled = tiled(rig, tris);
        double[][] from = new double[images.size()][2], to = new double[images.size()][2];
        for (double[] one : to) Arrays.fill(one, 1);
        for (int[] t : tris) {
            Integer c = cellOfMaterial.get(t[3]);
            if (c == null) continue;
            for (int k = 0; k < 3; k++)
                for (int a = 0; a < 2; a++) {
                    double at = tiled[t[k]][a];
                    if (at < from[c][a] - EPS) from[c][a] = at;
                    if (at > to[c][a] + EPS) to[c][a] = at;
                }
        }

        for (int k = 0; k < images.size(); k++) {
            Rig.Material m = images.get(k);
            BufferedImage src = ImageIO.read(new MemoryCacheImageInputStream(new ByteArrayInputStream(m.image())));
            if (src == null) throw new IOException(Messages.problem("bad-texture"));
            double across = Math.min(MOST_REPEATS, to[k][0] - from[k][0]), down = Math.min(MOST_REPEATS, to[k][1] - from[k][1]);
            int w = Math.max(1, (int) Math.ceil(cell / across)), h = Math.max(1, (int) Math.ceil(cell / down));
            int[] px = resample(src, w, h, m.cutoff() > 0);
            double[] f = {1, 1, 1};
            for (int c = 0; c < 3; c++) f[c] = m.factor()[c] >= 0.999 ? 1 : toSrgb(m.factor()[c]) / 255.0;
            int ox = (k % per) * cell, oy = (k / per) * cell;
            for (int y = 0; y < cell; y++)
                for (int x = 0; x < cell; x++) {
                    int rgb = px[wrap(from[k][1] + (y + 0.5) / cell * down, h) * w + wrap(from[k][0] + (x + 0.5) / cell * across, w)];
                    int d = ((oy + y) * width + ox + x) * 4;
                    data[d] = (byte) Math.round(((rgb >> 16) & 255) * f[0]);
                    data[d + 1] = (byte) Math.round(((rgb >> 8) & 255) * f[1]);
                    data[d + 2] = (byte) Math.round((rgb & 255) * f[2]);
                    data[d + 3] = (byte) ((rgb >>> 24) / 255.0 < m.cutoff() ? 0 : 255);
                }
        }
        Map<Integer, double[]> swatchAt = new HashMap<>();
        if (!swatches.isEmpty()) {
            int k = images.size();
            int ox = (k % per) * cell, oy = (k / per) * cell;
            int grid = (int) Math.ceil(Math.sqrt(swatches.size()));
            int sub = Math.max(1, cell / grid);
            for (int s = 0; s < swatches.size(); s++) {
                double[] fac = mats.get(swatches.get(s)).factor();
                int sx = ox + (s % grid) * sub, sy = oy + (s / grid) * sub;
                for (int y = 0; y < sub; y++)
                    for (int x = 0; x < sub; x++) {
                        int d = ((sy + y) * width + sx + x) * 4;
                        for (int c = 0; c < 3; c++) data[d + c] = (byte) toSrgb(fac[c]);
                        data[d + 3] = (byte) 255;
                    }
                swatchAt.put(swatches.get(s), new double[]{sx + sub / 2.0, sy + sub / 2.0});
            }
        }

        // A vertex belongs to one primitive, so to one material.
        int[] matOf = new int[rig.verts.size()];
        for (int[] t : tris) for (int k = 0; k < 3; k++) matOf[t[k]] = t[3];
        double inset = 0.5;
        double[][] uv = new double[rig.verts.size()][];
        for (int v = 0; v < uv.length; v++) {
            int mi = matOf[v];
            double px, py;
            Integer c = cellOfMaterial.get(mi);
            if (c == null) {
                double[] at = swatchAt.getOrDefault(mi, new double[]{0.5, 0.5});
                px = at[0];
                py = at[1];
            } else {
                int ox = (c % per) * cell, oy = (c / per) * cell;
                double[] src = tiled[v];
                double cu = Math.min(1, Math.max(0, (src[0] - from[c][0]) / (to[c][0] - from[c][0])));
                double cv = Math.min(1, Math.max(0, (src[1] - from[c][1]) / (to[c][1] - from[c][1])));
                px = ox + inset + cu * (cell - 2 * inset);
                py = oy + inset + cv * (cell - 2 * inset);
            }
            uv[v] = new double[]{px / width, 1 - py / height};
        }
        return new Atlas(new ObjCubed.Image(width, height, data), uv);
    }

    /** The pixel, of {@code size} across an image, that a UV lands on when the image repeats. */
    private static int wrap(double uv, int size) {
        return Math.floorMod((int) Math.floor(uv * size), size);
    }

    /**
     * Every vertex's UV with each connected patch of surface moved, by whole
     * images, to start in the first one: a patch laid out at 3 to 4 is the same
     * picture as one at 0 to 1. What still runs well past 1 really repeats.
     */
    private static double[][] tiled(Rig rig, List<int[]> tris) {
        int n = rig.verts.size();
        double[][] uv = new double[n][];
        for (int v = 0; v < n; v++) uv[v] = rig.verts.get(v).uv.clone();
        int[] patch = new int[n];
        for (int v = 0; v < n; v++) patch[v] = v;
        for (int[] t : tris) {
            Rig.Material m = rig.materials.get(t[3]);
            for (int k = 0; k < 3; k++) {
                double[] p = uv[t[k]];
                if (m.clampU()) p[0] = Math.max(0, Math.min(1, p[0]));
                if (m.clampV()) p[1] = Math.max(0, Math.min(1, p[1]));
                patch[root(patch, t[k])] = root(patch, t[0]);
            }
        }
        double[][] least = new double[n][], most = new double[n][];
        for (int[] t : tris)
            for (int k = 0; k < 3; k++) {
                int r = root(patch, t[k]);
                double[] p = uv[t[k]];
                if (least[r] == null) {
                    least[r] = p.clone();
                    most[r] = p.clone();
                }
                for (int a = 0; a < 2; a++) {
                    least[r][a] = Math.min(least[r][a], p[a]);
                    most[r][a] = Math.max(most[r][a], p[a]);
                }
            }
        for (int v = 0; v < n; v++) {
            int r = root(patch, v);
            if (least[r] == null) continue;
            for (int a = 0; a < 2; a++)
                if (least[r][a] < -EPS || most[r][a] > 1 + EPS) uv[v][a] -= Math.floor(least[r][a] + 0.1);
        }
        return uv;
    }

    private static int root(int[] patch, int v) {
        while (patch[v] != v) v = patch[v] = patch[patch[v]];
        return v;
    }

    /** Area-average resample to w x h, as packed ARGB ints; with {@code holes}, clear pixels don't bleed into the colour beside them. */
    private static int[] resample(BufferedImage img, int w, int h, boolean holes) {
        int iw = img.getWidth(), ih = img.getHeight();
        int[] src = img.getRGB(0, 0, iw, ih, null, 0, iw);
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) {
            int y0 = (int) Math.floor((double) y * ih / h), y1 = Math.max(y0 + 1, (int) Math.floor((double) (y + 1) * ih / h));
            for (int x = 0; x < w; x++) {
                int x0 = (int) Math.floor((double) x * iw / w), x1 = Math.max(x0 + 1, (int) Math.floor((double) (x + 1) * iw / w));
                long r = 0, g = 0, b = 0, alpha = 0;
                long n = 0, count = 0;
                for (int sy = y0; sy < y1 && sy < ih; sy++)
                    for (int sx = x0; sx < x1 && sx < iw; sx++) {
                        int p = src[sy * iw + sx];
                        int weight = holes ? p >>> 24 : 1;
                        r += (long) ((p >> 16) & 255) * weight;
                        g += (long) ((p >> 8) & 255) * weight;
                        b += (long) (p & 255) * weight;
                        n += weight;
                        alpha += p >>> 24;
                        count++;
                    }
                if (n == 0) n = 1;
                out[y * w + x] = (int) (Math.round((double) alpha / Math.max(1, count)) << 24 | Math.round((double) r / n) << 16 | Math.round((double) g / n) << 8 | Math.round((double) b / n));
            }
        }
        return out;
    }

    private static int toSrgb(double c) {
        double v = c <= 0.0031308 ? 12.92 * c : 1.055 * Math.pow(c, 1 / 2.4) - 0.055;
        return (int) Math.round(255 * Math.min(1, Math.max(0, v)));
    }
}
