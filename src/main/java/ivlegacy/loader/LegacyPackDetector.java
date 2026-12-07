package ivlegacy.loader;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public final class LegacyPackDetector {
    private static final String[] LOADER_SUFFIXES = {
            "/ForgePackLoader.class",
            "/MTSPackLoader.class",
            "/IVPackLoader.class"
    };

    private LegacyPackDetector() {
    }

    public static boolean isArchive(Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".jar") || name.endsWith(".zip");
    }

    public static boolean isPackArchive(Path path) {
        if (!isArchive(path) || !Files.isRegularFile(path)) {
            return false;
        }
        try (ZipFile zip = new ZipFile(path.toFile())) {
            if (zip.getEntry("META-INF/neoforge.mods.toml") != null) {
                return false;
            }
            if (zip.getEntry("META-INF/legacyconnector/provenance.json") != null) {
                return false;
            }
            if (zip.getEntry("org/kylepitcock/legacyconnector/loader/LegacyModLocator.class") != null) {
                return false;
            }
            boolean loader = false;
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if (name.equals("packdefinition.json") || name.endsWith("/packdefinition.json")) {
                    return true;
                }
                for (String suffix : LOADER_SUFFIXES) {
                    if (name.endsWith(suffix)) {
                        loader = true;
                    }
                }
            }
            return loader;
        } catch (IOException | RuntimeException exception) {
            return false;
        }
    }

    public static boolean isPackFolder(Path directory) {
        if (Files.isRegularFile(directory.resolve("packdefinition.json"))) {
            return true;
        }
        Path assets = directory.resolve("assets");
        if (!Files.isDirectory(assets)) {
            return false;
        }
        try (DirectoryStream<Path> namespaces = Files.newDirectoryStream(assets)) {
            for (Path namespace : namespaces) {
                if (Files.isRegularFile(namespace.resolve("packdefinition.json"))) {
                    return true;
                }
            }
        } catch (IOException exception) {
            return false;
        }
        return false;
    }
}
