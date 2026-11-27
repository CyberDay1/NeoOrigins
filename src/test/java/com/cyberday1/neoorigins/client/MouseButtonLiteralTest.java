package com.cyberday1.neoorigins.client;

import com.cyberday1.neoorigins.rig.RealDatapack;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Mouse buttons are compared through {@code InputConstants.MOUSE_BUTTON_*}, never a
 * number. MC 26.3 moved to SDL3 and renumbered them (left 0 to 1), so a literal
 * carried over from an older line left the HUD editor and the origin screens'
 * scroll bars dead to the left button. The constant inlines to the same bytecode
 * as a literal, so this reads the source.
 */
class MouseButtonLiteralTest {

    private static final Pattern LITERAL = Pattern.compile(
        "\\bbutton\\(\\)\\s*[!=]=\\s*\\d|\\b(button|btn|mouseButton)\\s*[!=]=\\s*\\d");

    @Test
    void noMouseButtonIsComparedWithANumber() throws IOException {
        Path root = RealDatapack.projectPath("src/main/java");
        List<String> hits = new ArrayList<>();
        int scanned = 0;
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path p : walk.filter(f -> f.toString().endsWith(".java")).toList()) {
                scanned++;
                List<String> lines = Files.readAllLines(p, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    if (LITERAL.matcher(lines.get(i)).find()) {
                        hits.add(root.relativize(p) + ":" + (i + 1) + ": " + lines.get(i).trim());
                    }
                }
            }
        }
        assertTrue(scanned > 100, "the scan must see the mod's sources, saw " + scanned);
        assertEquals(List.of(), hits, "compare mouse buttons with InputConstants.MOUSE_BUTTON_*");
    }
}
