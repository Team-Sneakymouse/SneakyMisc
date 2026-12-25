package com.danidipp.sneakymisc;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Writes the datapacks SneakyMisc generates while Paper discovers packs. */
public final class GeneratedDatapack {
    private static final LocalDateTime ENTRY_TIME = LocalDateTime.of(1980, 1, 1, 0, 0);

    private GeneratedDatapack() {}

    /**
     * Makes {@code packPath} a zip of {@code entries}, which map paths inside the pack to file contents.
     * An unchanged pack is left alone: /minecraft:reload discovers packs again while the server has them open,
     * and Windows refuses to replace an open file.
     */
    public static void write(Path packPath, String packMcmeta, Map<String, String> entries) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            writeEntry(zip, "pack.mcmeta", packMcmeta);
            for (Map.Entry<String, String> entry : entries.entrySet()) writeEntry(zip, entry.getKey(), entry.getValue());
        }
        byte[] pack = bytes.toByteArray();
        if (Files.exists(packPath) && Arrays.equals(Files.readAllBytes(packPath), pack)) return;

        Files.createDirectories(packPath.getParent());
        Path temporary = Files.createTempFile(packPath.getParent(), "generated-", ".zip");
        try {
            Files.write(temporary, pack);
            try {
                Files.move(temporary, packPath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, packPath, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static void writeEntry(ZipOutputStream zip, String path, String contents) throws IOException {
        ZipEntry entry = new ZipEntry(path);
        entry.setTimeLocal(ENTRY_TIME); // The same contents must always give the same bytes.
        zip.putNextEntry(entry);
        zip.write(contents.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
