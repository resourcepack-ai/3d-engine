package ai.resourcepack.engine3d.pack;

import ai.resourcepack.engine3d.text.Messages;
import ai.resourcepack.engine3d.bake.Manifest;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Enumeration;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * The resource pack: obj³'s core shaders (from this jar) and every baked game
 * model, each as its own item model definition in the {@code 3dengine}
 * namespace. An item shows a game model through its {@code item_model}
 * component; the model's clock is the first {@code custom_model_data} colour.
 *
 * <p>The models and textures add to vanilla and replace nothing, but the pack
 * does <b>replace vanilla core shaders</b>: {@code block}, {@code entity},
 * {@code item} and {@code terrain} (each {@code .vsh} and {@code .fsh}) always,
 * since that is how obj³ draws a mesh out of an item model, plus its
 * {@code objmc_*.glsl} includes in the {@code minecraft} namespace; and
 * {@code text.vsh}/{@code text.fsh} as well when {@code effects/} holds at
 * least one effect (see {@code Effects}). A core shader is one file per name,
 * so when another pack on the same client replaces any of the same ones, only
 * the pack higher in the client's list has its shader used: above this one,
 * models (or effects) stop drawing; below it, whatever that pack's shader did
 * is lost. Packs that draw meshes with core shaders (objmc and its forks)
 * replace the first four; RP Engine's shader objects and MC GUI replace
 * the text shaders.
 * Everything else (other packs' models, textures, sounds, fonts) stacks fine.
 */
public final class PackBuilder {

    public static final String NAMESPACE = "3dengine";

    /**
     * The overlay holding 26.4's shaders (pack format 104): 26.4 decodes
     * terrain vertices out of a buffer instead of attributes and fogs a colour
     * before premultiplying it for OIT, so the 26.3 shaders at the pack's root
     * would not compile there. The rest of the pack is the same for both.
     */
    public static final String OVERLAY_26_4 = "v104";
    static final int FORMAT_26_4 = 104;

    private PackBuilder() {
    }

    /** A baked model on disk: its manifest and the folder holding {@code <id>.png} and {@code <id>.json}. */
    public record Entry(String name, Path dir, Manifest manifest) {
    }

    public record Pack(byte[] zip, byte[] sha1, String hex) {
    }

    /** The item model id of game model {@code id} of model {@code name}. */
    public static String itemModel(String name, String id) {
        return NAMESPACE + ":" + name + "/" + id;
    }

    /**
     * Every file under {@code dir} (the {@code pack/} folder), by its path
     * inside it, in a stable order so the same files make the same pack.
     */
    public static java.util.Map<String, byte[]> folder(Path dir, java.util.logging.Logger log) throws IOException {
        java.util.Map<String, byte[]> out = new java.util.TreeMap<>();
        if (!Files.isDirectory(dir)) return out;
        try (var walk = Files.walk(dir)) {
            for (Path f : (Iterable<Path>) walk.filter(Files::isRegularFile)::iterator) {
                String name = dir.relativize(f).toString().replace(java.io.File.separatorChar, '/');
                if (name.equals("pack.mcmeta") || name.equals("pack.png")) {
                    log.warning(Messages.console("pack-file-left-out", "file", name));
                    continue;
                }
                out.put(name, Files.readAllBytes(f));
            }
        }
        return out;
    }

    /**
     * From the configured format (26.3's 97.1 by default) up to 26.4's, with
     * 26.4's shaders in their overlay. A format configured at 104 or above is
     * that version alone.
     */
    static String mcmeta(int[] format, String description) {
        String min = "[" + format[0] + "," + format[1] + "]";
        if (format[0] >= FORMAT_26_4) {
            return "{\"pack\":{\"min_format\":" + min + ",\"max_format\":" + min + ",\"description\":" + quote(description) + "}}";
        }
        String v264 = "[" + FORMAT_26_4 + ",0]";
        return "{\"pack\":{\"min_format\":" + min + ",\"max_format\":" + v264 + ",\"description\":" + quote(description) + "},"
                + "\"overlays\":{\"entries\":[{\"min_format\":" + v264 + ",\"max_format\":" + v264 + ",\"directory\":\"" + OVERLAY_26_4 + "\"}]}}";
    }

    public static Pack build(Path jar, List<Entry> models, java.util.Map<String, byte[]> extras, int[] format, String description) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        java.util.Set<String> written = new java.util.HashSet<>();
        try (ZipOutputStream zip = new ZipOutputStream(bytes) {
            @Override
            public void putNextEntry(ZipEntry e) throws IOException {
                // The engine's own files go in first; an extra at the same path is left out.
                if (!written.add(e.getName())) throw new Duplicate();
                super.putNextEntry(e);
            }
        }) {
            put(zip, "pack.mcmeta", mcmeta(format, description).getBytes(StandardCharsets.UTF_8));
            try (JarFile jf = new JarFile(jar.toFile())) {
                Enumeration<JarEntry> entries = jf.entries();
                while (entries.hasMoreElements()) {
                    JarEntry e = entries.nextElement();
                    if (e.isDirectory() || !e.getName().startsWith("pack/")) continue;
                    try (InputStream in = jf.getInputStream(e)) {
                        put(zip, e.getName().substring("pack/".length()), in.readAllBytes());
                    }
                }
            }
            List<java.util.Map.Entry<String, byte[]>> later = new java.util.ArrayList<>(extras.entrySet());
            for (Entry m : models) {
                for (String id : m.manifest().models.keySet()) {
                    String path = m.name() + "/" + id;
                    put(zip, "assets/" + NAMESPACE + "/textures/item/" + path + ".png", Files.readAllBytes(m.dir().resolve(id + ".png")));
                    put(zip, "assets/" + NAMESPACE + "/models/item/" + path + ".json", Files.readAllBytes(m.dir().resolve(id + ".json")));
                    String tints = "\"tints\":[{\"type\":\"minecraft:custom_model_data\",\"index\":0,\"default\":-1}]";
                    String neutral = "{\"type\":\"minecraft:model\",\"model\":\"" + NAMESPACE + ":item/" + path + "\"," + tints + "}";
                    String body = neutral;
                    if (m.manifest().item) {
                        // A held item: a model per display context, each calibrated for it.
                        StringBuilder cases = new StringBuilder();
                        for (String slot : ai.resourcepack.engine3d.bake.ObjCubed.SLOTS) {
                            Path f = m.dir().resolve(id + "@" + slot + ".json");
                            if (!Files.exists(f)) continue;
                            put(zip, "assets/" + NAMESPACE + "/models/item/" + path + "_" + slot + ".json", Files.readAllBytes(f));
                            if (cases.length() > 0) cases.append(',');
                            cases.append("{\"when\":\"").append(slot).append("\",\"model\":{\"type\":\"minecraft:model\",\"model\":\"")
                                    .append(NAMESPACE).append(":item/").append(path).append('_').append(slot).append("\",").append(tints).append("}}");
                        }
                        body = "{\"type\":\"minecraft:select\",\"property\":\"minecraft:display_context\",\"cases\":[" + cases + "],\"fallback\":" + neutral + "}";
                    }
                    String item = "{\"model\":" + body + ",\"hand_animation_on_swap\":false}";
                    put(zip, "assets/" + NAMESPACE + "/items/" + path + ".json", item.getBytes(StandardCharsets.UTF_8));
                }
            }
            for (var e : later) {
                try {
                    put(zip, e.getKey(), e.getValue());
                } catch (Duplicate d) {
                    // a path the engine has already written
                }
            }
        }
        byte[] zip = bytes.toByteArray();
        try {
            byte[] sha1 = MessageDigest.getInstance("SHA-1").digest(zip);
            StringBuilder hex = new StringBuilder();
            for (byte b : sha1) hex.append(String.format("%02x", b));
            return new Pack(zip, sha1, hex.toString());
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    /** An entry at a path already in the zip. */
    private static final class Duplicate extends IOException {
        Duplicate() {
            super(null, null);
        }
    }

    private static void put(ZipOutputStream zip, String name, byte[] data) throws IOException {
        ZipEntry e = new ZipEntry(name);
        e.setTime(0); // the same models make the same pack, and the same hash
        zip.putNextEntry(e);
        zip.write(data);
        zip.closeEntry();
    }

    private static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
