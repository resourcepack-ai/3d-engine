package ai.resourcepack.engine3d.bake;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

/**
 * A door as a .gltf, made here so the tests need no model file: a post that
 * stands still and a leaf hung on it, whose one clip, Open, swings it a
 * quarter turn in a second. {@code repeat} is how many times its picture runs
 * across the leaf, and {@code material} goes into its material as it is.
 */
final class DoorModel {

    private DoorModel() {
    }

    static Path write(Path folder, String name, double repeat, String material) throws IOException {
        // A flat leaf, 1 wide and 2 tall, from its hinge at x = 0; then the post, 0.1 wide, to its left.
        float[] corners = {0, 0, 0, 1, 0, 0, 1, 2, 0, 0, 2, 0};
        float r = (float) repeat;
        float[] uvs = {0, 1, r, 1, r, 0, 0, 0};
        float[] times = {0, 1};
        float half = (float) Math.sqrt(0.5);
        float[] turns = {0, 0, 0, 1, 0, half, 0, half};
        ByteBuffer b = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN);
        for (float[] part : new float[][]{corners, uvs, times, turns}) for (float f : part) b.putFloat(f);
        for (int i : new int[]{0, 1, 2, 0, 2, 3}) b.putShort((short) i);
        int length = b.position();
        String json = """
                {"asset": {"version": "2.0"},
                 "nodes": [{"name": "Leaf", "mesh": 0}, {"name": "Post", "mesh": 0, "translation": [-0.1, 0, 0], "scale": [0.1, 1, 1]}],
                 "meshes": [{"primitives": [{"attributes": {"POSITION": 0, "TEXCOORD_0": 1}, "indices": 2, "material": 0}]}],
                 "materials": [{%s}],
                 "textures": [{"source": 0}],
                 "images": [{"uri": "data:image/png;base64,%s"}],
                 "animations": [{"name": "Open", "samplers": [{"input": 3, "output": 4}], "channels": [{"sampler": 0, "target": {"node": 0, "path": "rotation"}}]}],
                 "accessors": [
                   {"bufferView": 0, "componentType": 5126, "count": 4, "type": "VEC3"},
                   {"bufferView": 1, "componentType": 5126, "count": 4, "type": "VEC2"},
                   {"bufferView": 4, "componentType": 5123, "count": 6, "type": "SCALAR"},
                   {"bufferView": 2, "componentType": 5126, "count": 2, "type": "SCALAR"},
                   {"bufferView": 3, "componentType": 5126, "count": 2, "type": "VEC4"}],
                 "bufferViews": [
                   {"buffer": 0, "byteOffset": 0, "byteLength": 48}, {"buffer": 0, "byteOffset": 48, "byteLength": 32},
                   {"buffer": 0, "byteOffset": 80, "byteLength": 8}, {"buffer": 0, "byteOffset": 88, "byteLength": 32},
                   {"buffer": 0, "byteOffset": 120, "byteLength": 12}],
                 "buffers": [{"byteLength": %d, "uri": "data:application/octet-stream;base64,%s"}]}
                """.formatted(material, picture(), length, Base64.getEncoder().encodeToString(java.util.Arrays.copyOf(b.array(), length)));
        Path file = folder.resolve(name + ".gltf");
        Files.writeString(file, json);
        return file;
    }

    /** Left half red, right half blue, with a hole through the bottom right quarter. */
    private static String picture() throws IOException {
        BufferedImage img = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 64; y++)
            for (int x = 0; x < 64; x++)
                img.setRGB(x, y, x < 32 ? Color.RED.getRGB() : y < 32 ? Color.BLUE.getRGB() : 0);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }
}
