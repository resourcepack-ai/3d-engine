package ai.resourcepack.engine3d.runtime;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GameVersionTest {

    @Test
    void onlyServersWhosePlayersCanDrawTheModels() {
        assertFalse(GameVersion.serves("1.21.11-R0.1-SNAPSHOT"));
        assertFalse(GameVersion.serves("26.2-R0.1-SNAPSHOT"));
        assertTrue(GameVersion.serves("26.3-R0.1-SNAPSHOT"));
        assertTrue(GameVersion.serves("26.4.1.build.12-stable"));
        assertTrue(GameVersion.serves("27.1"));
        assertTrue(GameVersion.serves("something else"));
    }
}
