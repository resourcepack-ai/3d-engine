package ai.resourcepack.engine3d.text;

import ai.resourcepack.common.text.MessagesAudit;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MessagesTest {

    @Test
    void theCodeAndMessagesYmlAgree() throws Exception {
        assertEquals(List.of(), MessagesAudit.of(Path.of("src/main/java"))
                .within("commands").within("problems").within("console")
                .built("help.")
                .filledElsewhere("commands.quality-baking", "commands.quality-baking-both", "commands.info-seats",
                        "commands.info-seats-driven", "commands.effects", "commands.ready", "commands.ready-some-failed")
                .problems());
    }
}
