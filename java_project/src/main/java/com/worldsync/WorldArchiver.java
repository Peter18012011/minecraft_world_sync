package com.worldsync;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class WorldArchiver {
    private static final Logger log = LoggerFactory.getLogger("WorldSync-Archiver");

    public static boolean createZipArchive(Path worldDir, Path zipPath) {
        if (worldDir == null || !Files.isDirectory(worldDir)) {
            log.error("[WorldSync] Папка мира не найдена: {}", worldDir);
            return false;
        }

        long start = System.currentTimeMillis();

        try {
            if (zipPath.getParent() != null) {
                Files.createDirectories(zipPath.getParent());
            }
            Files.deleteIfExists(zipPath);

            List<Path> files = new ArrayList<>();
            try (Stream<Path> walk = Files.walk(worldDir)) {
                for (Path p : walk.toList()) {
                    if (Files.isRegularFile(p)) {
                        files.add(p);
                    }
                }
            }

            try (OutputStream out = Files.newOutputStream(zipPath);
                 ZipOutputStream zip = new ZipOutputStream(out)) {

                for (Path file : files) {
                    String name = file.getFileName().toString();
                    if (name.equals("session.lock") || name.endsWith(".tmp") || name.endsWith(".lock")) {
                        continue;
                    }

                    String entryName = worldDir.relativize(file).toString().replace('\\', '/');

                    try {
                        ZipEntry entry = new ZipEntry(entryName);
                        entry.setTime(Files.getLastModifiedTime(file).toMillis());
                        zip.putNextEntry(entry);

                        try (InputStream in = Files.newInputStream(file)) {
                            in.transferTo(zip);
                        }
                        zip.closeEntry();
                    } catch (IOException e) {
                        log.warn("[WorldSync] Пропущен файл {}: {}", entryName, e.getMessage());
                    }
                }
            }

            log.info("[WorldSync] Архив готов за {} мс", System.currentTimeMillis() - start);
            return true;
        } catch (Exception e) {
            log.error("[WorldSync] Ошибка архивации {}", worldDir, e);
            return false;
        }
    }
}