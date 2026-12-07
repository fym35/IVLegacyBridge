package ivlegacy.loader;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforgespi.ILaunchContext;
import net.neoforged.neoforgespi.locating.IDiscoveryPipeline;
import net.neoforged.neoforgespi.locating.IModFileCandidateLocator;
import net.neoforged.neoforgespi.locating.IncompatibleFileReporting;
import net.neoforged.neoforgespi.locating.ModFileDiscoveryAttributes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class LegacyPackLocator implements IModFileCandidateLocator {
    private static final Logger LOGGER = LoggerFactory.getLogger("ivlegacy");
    private static final String EMBEDDED_RUNTIME = "/META-INF/ivlegacy/runtime.jar";
    private static final String RUNTIME_PREFIX = "ivlegacy-runtime-";
    private static final List<String> VERSION_FOLDERS = List.of(
            "1.4.7", "1.5.2", "1.6.4", "1.7.10", "1.12.2", "1.16.5", "1.20.1", "1.2.5", "b1.7.3"
    );

    @Override
    public int getPriority() {
        return 150;
    }

    @Override
    public void findCandidates(ILaunchContext context, IDiscoveryPipeline pipeline) {
        Path runtime = extractRuntime();
        if (runtime != null) {
            pipeline.addPath(runtime, ModFileDiscoveryAttributes.DEFAULT, IncompatibleFileReporting.ERROR);
            LOGGER.info("Loading embedded IVLegacy runtime mod from {}", runtime);
        }
        if (!Boolean.parseBoolean(System.getProperty("ivlegacy.claimPackArchives", "true"))) {
            return;
        }
        Path mods = FMLPaths.MODSDIR.get();
        Set<Path> directories = new LinkedHashSet<>();
        directories.add(mods);
        for (String name : VERSION_FOLDERS) {
            directories.add(mods.resolve(name));
        }
        int claimed = 0;
        for (Path directory : directories) {
            if (!Files.isDirectory(directory)) {
                continue;
            }
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory)) {
                for (Path child : stream) {
                    if (Files.isDirectory(child)) {
                        if (VERSION_FOLDERS.contains(child.getFileName().toString())) {
                            continue;
                        }
                        if (LegacyPackDetector.isPackFolder(child) && context.addLocated(child)) {
                            claimed++;
                            LOGGER.info("Claimed legacy Immersive Vehicles pack folder {} so Legacy Connector leaves it alone", child.getFileName());
                        }
                        continue;
                    }
                    if (!LegacyPackDetector.isArchive(child) || context.isLocated(child)) {
                        continue;
                    }
                    if (!LegacyPackDetector.isPackArchive(child)) {
                        continue;
                    }
                    if (context.addLocated(child)) {
                        claimed++;
                        LOGGER.info("Claimed legacy Immersive Vehicles pack {} so Legacy Connector leaves it alone", child.getFileName());
                    }
                }
            } catch (IOException | RuntimeException exception) {
                LOGGER.debug("Could not inspect {} while claiming legacy Immersive Vehicles packs", directory, exception);
            }
        }
        if (claimed > 0) {
            LOGGER.info("IVLegacy claimed {} legacy pack archive(s) before mod discovery", claimed);
        }
    }

    private static Path extractRuntime() {
        try (InputStream stream = LegacyPackLocator.class.getResourceAsStream(EMBEDDED_RUNTIME)) {
            if (stream == null) {
                return null;
            }
            byte[] bytes = stream.readAllBytes();
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)).substring(0, 16);
            Path directory = FMLPaths.GAMEDIR.get().resolve(".ivlegacy");
            Files.createDirectories(directory);
            Path target = directory.resolve(RUNTIME_PREFIX + hash + ".jar");
            if (!Files.isRegularFile(target) || Files.size(target) != bytes.length) {
                Path temporary = directory.resolve(target.getFileName() + ".tmp");
                Files.write(temporary, bytes);
                try {
                    Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException exception) {
                    Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
            pruneRuntime(directory, target.getFileName().toString());
            return target;
        } catch (IOException | NoSuchAlgorithmException exception) {
            LOGGER.warn("Could not extract the embedded IVLegacy runtime mod", exception);
            return null;
        }
    }

    private static void pruneRuntime(Path directory, String keep) {
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory, RUNTIME_PREFIX + "*.jar")) {
            for (Path path : stream) {
                if (path.getFileName().toString().equals(keep)) {
                    continue;
                }
                try {
                    Files.deleteIfExists(path);
                } catch (IOException exception) {
                    LOGGER.debug("Could not remove old runtime jar {}", path, exception);
                }
            }
        } catch (IOException exception) {
            LOGGER.debug("Could not inspect old runtime jars in {}", directory, exception);
        }
    }
}
