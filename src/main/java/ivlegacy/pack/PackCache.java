package ivlegacy.pack;

import ivlegacy.IVLegacy;
import ivlegacy.LegacyConfig;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class PackCache {
    private PackCache() {
    }

    static Path directory() {
        return LegacyConfig.baseDir().resolve("cache");
    }

    static Path cacheZip(Path source) throws IOException {
        Path directory = directory();
        Files.createDirectories(directory);
        String name = source.getFileName().toString().replaceAll("[^A-Za-z0-9._-]", "_");
        if (name.length() > 48) {
            name = name.substring(0, 48);
        }
        String hash = Integer.toHexString(source.toAbsolutePath().normalize().toString().hashCode());
        Path target = directory.resolve(name + "-" + hash + ".jar");
        if (isFresh(target, source)) {
            return target;
        }
        Path temporary = directory.resolve(target.getFileName() + ".tmp");
        try (OutputStream output = Files.newOutputStream(temporary)) {
            Files.copy(source, output);
        }
        move(temporary, target);
        return target;
    }

    static Path cacheFolder(Path source) throws IOException {
        Path directory = directory();
        Files.createDirectories(directory);
        String name = source.getFileName().toString().replaceAll("[^A-Za-z0-9._-]", "_");
        if (name.isBlank()) {
            name = "pack";
        }
        if (name.length() > 48) {
            name = name.substring(0, 48);
        }
        String hash = Integer.toHexString(source.toAbsolutePath().normalize().toString().hashCode());
        Path target = directory.resolve(name + "-" + hash + ".jar");
        if (isFresh(target, source)) {
            return target;
        }
        Path temporary = directory.resolve(target.getFileName() + ".tmp");
        try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(temporary), StandardCharsets.UTF_8);
             Stream<Path> paths = Files.walk(source)) {
            paths.filter(Files::isRegularFile).forEach(path -> {
                String entryName = source.relativize(path).toString().replace('\\', '/');
                try {
                    output.putNextEntry(new ZipEntry(entryName));
                    Files.copy(path, output);
                    output.closeEntry();
                } catch (IOException exception) {
                    throw new CacheException(exception);
                }
            });
        } catch (CacheException exception) {
            Files.deleteIfExists(temporary);
            throw exception.cause;
        }
        move(temporary, target);
        return target;
    }

    static boolean isFresh(Path cached, Path source) {
        try {
            if (!Files.isRegularFile(cached)) {
                return false;
            }
            long cachedTime = Files.getLastModifiedTime(cached).toMillis();
            if (!Files.isDirectory(source)) {
                return Files.getLastModifiedTime(source).toMillis() <= cachedTime;
            }
            try (Stream<Path> paths = Files.walk(source)) {
                return paths.filter(Files::isRegularFile)
                        .allMatch(path -> {
                            try {
                                return Files.getLastModifiedTime(path).toMillis() <= cachedTime;
                            } catch (IOException exception) {
                                return false;
                            }
                        });
            }
        } catch (IOException exception) {
            IVLegacy.LOGGER.debug("Could not check cache freshness for {}", source, exception);
            return false;
        }
    }

    static void move(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException exception) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static final class CacheException extends RuntimeException {
        private final IOException cause;

        private CacheException(IOException cause) {
            super(cause);
            this.cause = cause;
        }
    }
}
