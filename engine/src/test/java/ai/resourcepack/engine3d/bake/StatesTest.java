package ai.resourcepack.engine3d.bake;

import ai.resourcepack.engine3d.bake.mesh.Atlas;
import ai.resourcepack.engine3d.bake.rig.Rig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The states a door gets, with and without a .yml, and what its picture becomes. */
class StatesTest {

    private static final String TEXTURED = "\"pbrMetallicRoughness\": {\"baseColorTexture\": {\"index\": 0}}";

    @TempDir
    Path folder;

    private Manifest bake(String yml) throws IOException {
        return Baker.bake(DoorModel.write(folder, "door", 1, TEXTURED), Spec.parse(yml), "door", x -> { }).manifest();
    }

    /** Where the leaf's far edge is on frame {@code frame} of a state, seen from above: 0 = shut, 90 = open. */
    private static long angle(Manifest m, String state, int frame) {
        List<float[]> edge = m.models.get(m.states.get(state).model).points.get("edge");
        List<float[]> hinge = m.models.get(m.states.get(state).model).points.get("hinge");
        float[] e = edge.get(frame), h = hinge.get(frame);
        return Math.round(Math.toDegrees(Math.atan2(Math.abs(e[2] - h[2]), Math.abs(e[0] - h[0]))));
    }

    private static final String POINTS = """
            points:
              edge: {bone: Leaf, at: [1, 1, 0]}
              hinge: {bone: Leaf, at: [0, 1, 0]}
            """;

    @Test
    void aFileWithAnimationsCanAlsoStandStill() throws IOException {
        Manifest m = bake("");
        assertEquals(Set.of("open", "rest"), m.states.keySet());
        assertEquals("open", m.defaultState, "what a bare file starts in has not changed");
        assertEquals(1, m.states.get("rest").ticks);
        assertEquals("rest", bake("default-state: rest").defaultState);
    }

    @Test
    void statesInTheYmlAreTheOnlyOnes() throws IOException {
        assertEquals(Set.of("ajar"), bake("states: {ajar: {clip: Open}}").states.keySet());
    }

    @Test
    void playedOnceItEndsWhereItsClipDoes() throws IOException {
        Manifest m = bake(POINTS + """
                default-state: shut
                states:
                  shut: {}
                  open: {clip: Open, loop: false}
                  close: {clip: Open, reverse: true, then: shut}
                  quick: {clip: Open, loop: false, speed: 2}
                  half: {clip: Open, freeze: 0.5}
                  swing: {clip: Open, fps: 20}
                """);
        Manifest.State open = m.states.get("open");
        assertTrue(open.once);
        assertNull(open.then);
        assertEquals(21, open.ticks, "a second, and the frame it ends on");
        assertEquals(open.ticks, m.models.get("open").frames, "a frame a tick, which is how the shader plays once");
        assertEquals(0, angle(m, "open", 0));
        assertEquals(90, angle(m, "open", 20));
        assertEquals(90, angle(m, "close", 0));
        assertEquals(0, angle(m, "close", 20));
        assertEquals("shut", m.states.get("close").then);
        assertTrue(m.states.get("close").once, "a then means it ends");
        assertEquals(11, m.states.get("quick").ticks);
        assertEquals(90, angle(m, "quick", 10));
        assertEquals(1, m.models.get("half").frames);
        assertEquals(45, angle(m, "half", 0));
        assertFalse(m.states.get("swing").once);
        assertEquals(20, m.states.get("swing").ticks);
    }

    @Test
    void aTransitionOutOfOneStartsFromItsEnd() throws IOException {
        Manifest m = bake(POINTS + """
                states:
                  shut: {}
                  open: {clip: Open, loop: false}
                transitions: [open -> shut]
                """);
        assertEquals(List.of(20), m.states.get("open").syncs);
        List<float[]> edge = m.models.get("open_to_shut").points.get("edge");
        List<float[]> last = m.models.get("open").points.get("edge");
        assertEquals(last.get(20)[2], edge.get(0)[2], 1e-4);
    }

    @Test
    void namesThatDoNotExistAreSaid() {
        for (String yml : new String[]{"states: {open: {clip: Open, then: nowhere}}", "click: [open, nowhere]", "click: {play: nowhere}",
                "states: {open: {clip: Open, sound: Not A Sound}}"})
            assertThrows(IOException.class, () -> bake(yml), yml);
    }

    // ---- pictures ---------------------------------------------------------------------

    private Atlas atlas(double repeat, String material) throws IOException {
        Rig rig = Baker.load(DoorModel.write(folder, "door", repeat, material));
        return Atlas.build(rig, rig.tris, 64);
    }

    private static int[] pixel(Atlas a, int x, int y) {
        int d = (y * a.image.width() + x) * 4;
        return new int[]{a.image.rgba()[d] & 255, a.image.rgba()[d + 1] & 255, a.image.rgba()[d + 2] & 255, a.image.rgba()[d + 3] & 255};
    }

    private static void assertColour(String colour, Atlas a, int x, int y) {
        int[] p = pixel(a, x, y);
        assertEquals(colour, p[3] == 0 ? "hole" : p[0] > 200 ? "red" : p[2] > 200 ? "blue" : "other", x + "," + y);
    }

    @Test
    void aPictureThatRepeatsIsDrawnThatManyTimes() throws IOException {
        Atlas once = atlas(1, TEXTURED), twice = atlas(2, TEXTURED);
        assertColour("red", once, 8, 8);
        assertColour("red", once, 24, 8);
        assertColour("red", twice, 8, 8);
        assertColour("blue", twice, 24, 8);
        assertColour("red", twice, 40, 8);
        assertColour("blue", twice, 56, 8);
        assertTrue(twice.uvOf(1)[0] > 0.98, "the leaf still runs right across it");
    }

    @Test
    void cutOutMaterialsHaveHoles() throws IOException {
        assertEquals(255, pixel(atlas(1, TEXTURED), 48, 48)[3], "solid unless the file says otherwise");
        Atlas cut = atlas(1, TEXTURED + ", \"alphaMode\": \"MASK\", \"alphaCutoff\": 0.4");
        assertColour("hole", cut, 48, 48);
        assertColour("blue", cut, 48, 16);
    }

    @Test
    void olderAndShadelessMaterialsKeepTheirPicture() throws IOException {
        assertColour("blue", atlas(1, "\"extensions\": {\"KHR_materials_pbrSpecularGlossiness\": {\"diffuseTexture\": {\"index\": 0}}}"), 48, 16);
        assertColour("blue", atlas(1, "\"pbrMetallicRoughness\": {\"baseColorFactor\": [0, 0, 0, 1]}, \"emissiveTexture\": {\"index\": 0}, \"emissiveFactor\": [1, 1, 1]"), 48, 16);
    }

    @Test
    void aTextureTransformMovesThePicture() throws IOException {
        // Half the picture across the whole leaf.
        Atlas a = atlas(1, "\"pbrMetallicRoughness\": {\"baseColorTexture\": {\"index\": 0, \"extensions\": {\"KHR_texture_transform\": {\"scale\": [0.5, 1]}}}}");
        assertEquals(0.5, a.uvOf(1)[0], 0.02);
    }
}
