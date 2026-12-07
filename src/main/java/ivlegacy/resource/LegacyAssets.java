package ivlegacy.resource;

import ivlegacy.IVLegacy;
import ivlegacy.pack.LegacyPack;
import ivlegacy.pack.LegacyPackRegistry;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public final class LegacyAssets {
    private static final Map<Path, ZipFile> ZIP_FILES = new ConcurrentHashMap<>();

    private LegacyAssets() {
    }

    public static InputStream open(String resource) {
        if (resource == null) {
            return null;
        }
        String clean = resource.startsWith("/") ? resource.substring(1) : resource;
        if (!clean.startsWith("assets/")) {
            return null;
        }
        int separator = clean.indexOf('/', "assets/".length());
        if (separator < 0) {
            return null;
        }
        String namespace = clean.substring("assets/".length(), separator);
        LegacyPack pack = LegacyPackRegistry.byNamespace(namespace);
        if (pack == null) {
            return null;
        }
        ZipFile zipFile = zipFile(pack.source());
        if (zipFile == null) {
            return null;
        }
        ZipEntry entry = zipFile.getEntry(clean);
        if (entry == null || entry.isDirectory()) {
            return null;
        }
        try {
            return zipFile.getInputStream(entry);
        } catch (IOException exception) {
            IVLegacy.LOGGER.debug("Could not open {} from {}", clean, pack.source(), exception);
            return null;
        }
    }

    private static ZipFile zipFile(Path path) {
        Path normalized = path.toAbsolutePath().normalize();
        ZipFile existing = ZIP_FILES.get(normalized);
        if (existing != null) {
            return existing;
        }
        try {
            ZipFile created = new ZipFile(normalized.toFile(), StandardCharsets.UTF_8);
            ZipFile previous = ZIP_FILES.putIfAbsent(normalized, created);
            if (previous != null) {
                created.close();
                return previous;
            }
            return created;
        } catch (IOException exception) {
            IVLegacy.LOGGER.warn("Could not open legacy pack archive {}", normalized, exception);
            return null;
        }
    }
}
