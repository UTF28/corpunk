package dev.utf28.corpunk.core;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code core/**} is the only part of the mod that is cheap to test, because it is the part with no
 * Minecraft in it. Once one stray import lands there, every future test needs a game. This gate
 * keeps that from decaying through convenience.
 */
class PurityGateTest {

    private static final List<String> FORBIDDEN = List.of(
            "import net.minecraft",
            "import net.minecraftforge",
            "import software.bernie.geckolib");

    @Test
    void coreHasNoGameImports() throws IOException {
        Path root = Path.of("src", "main", "java", "dev", "utf28", "corpunk", "core");
        if (!Files.isDirectory(root)) return; // source layout not present when tests run from a jar

        List<String> offenders = new ArrayList<>();
        try (Stream<Path> files = Files.walk(root)) {
            files.filter(p -> p.toString().endsWith(".java")).forEach(p -> {
                try {
                    for (String line : Files.readAllLines(p)) {
                        for (String forbidden : FORBIDDEN) {
                            if (line.startsWith(forbidden)) offenders.add(p + " -> " + line);
                        }
                    }
                } catch (IOException e) {
                    offenders.add(p + " -> unreadable: " + e.getMessage());
                }
            });
        }
        assertTrue(offenders.isEmpty(), () -> "core/ must stay game-free:\n" + String.join("\n", offenders));
    }
}
