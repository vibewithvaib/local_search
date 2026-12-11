package com.example.searchengine.support;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Helpers for building small document directories in tests.
 */
public final class TestFiles {

    private TestFiles() {
    }

    public static Path writeTextFile(Path directory, String fileName, String content) throws IOException {
        Files.createDirectories(directory);
        Path file = directory.resolve(fileName);
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }

    public static Path writeEmptyFile(Path directory, String fileName) throws IOException {
        Files.createDirectories(directory);
        Path file = directory.resolve(fileName);
        Files.write(file, new byte[0]);
        return file;
    }

    /** Repeats the given tokens into a body long enough to look like a real document. */
    public static String body(String... tokens) {
        StringBuilder builder = new StringBuilder();
        for (int repeat = 0; repeat < 4; repeat++) {
            for (String token : tokens) {
                builder.append(token).append(' ');
            }
        }
        return builder.toString();
    }
}
