package com.odeysys.common;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The direct GDS module can be deleted: no source of this module may name its package. Connectors are reached only
 * through the interfaces of {@code com.odeysys.common.connector}.
 */
class NoGdsReferenceTest {

    /** Built in two parts so that this file does not match itself. */
    private static final String GDS_PACKAGE = "com.odeysys" + ".gds";

    @Test
    void noSourceMentionsTheGdsModule() throws IOException {
        Path src = Path.of("src");
        assertThat(src).isDirectory();
        try (Stream<Path> files = Files.walk(src)) {
            List<Path> offenders = files.filter(Files::isRegularFile)
                    .filter(file -> read(file).contains(GDS_PACKAGE)).toList();
            assertThat(offenders).isEmpty();
        }
    }

    private static String read(Path file) {
        try {
            return new String(Files.readAllBytes(file), java.nio.charset.StandardCharsets.ISO_8859_1);
        } catch (IOException e) {
            throw new IllegalStateException(file.toString(), e);
        }
    }
}
