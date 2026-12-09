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
 * {@code core/**} is the cheap half of the mod to test, because it is the half with no Minecraft in
 * it. Once one stray import lands there, every future test needs a game. This gate keeps that from
 * decaying through convenience, and covers the three {@code shape/} classes that were deliberately
 * written game-free for the same reason. The shipped read chain is not one of them: {@code data/} needs
 * Gson and {@code ResourceLocation}, so its tests belong to L2.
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

    /**
     * The offline layer (L1.5 in {@code docs/test/}) compiles this exact list next to {@code core/}.
     * The list is the layer: the moment one of them grows a game import, the offline run stops
     * compiling, and the only warning is an unreadable javac error three steps away from the cause.
     * Naming the files here turns that into a failure with the file in it, and keeps "the read chain
     * is game-free" a tested claim instead of a sentence in a doc.
     */
    @Test
    void theOfflineLayerClassesStayGameFree() throws IOException {
        List<String> layer = List.of(
                "shape/BoneBox.java",
                "shape/BoneSample.java",
                "shape/Observation.java",
                "shape/ShapeComposer.java",
                "shape/ShapeTemplate.java",
                "shape/LimbTemplates.java",
                "shape/GeneratedShapeIndex.java");
        Path root = Path.of("src", "main", "java", "dev", "utf28", "corpunk");
        if (!Files.isDirectory(root)) return; // source layout not present when tests run from a jar

        List<String> offenders = new ArrayList<>();
        for (String relative : layer) {
            Path file = root.resolve(relative);
            if (!Files.isRegularFile(file)) {
                offenders.add(relative + " -> no longer exists, so the offline layer lost a class");
                continue;
            }
            for (String line : Files.readAllLines(file)) {
                for (String forbidden : FORBIDDEN) {
                    if (line.startsWith(forbidden)) offenders.add(relative + " -> " + line);
                }
            }
        }
        assertTrue(offenders.isEmpty(),
                () -> "these classes are what L1.5 can run without a game, so they must stay game-free:\n"
                        + String.join("\n", offenders));
    }
}
