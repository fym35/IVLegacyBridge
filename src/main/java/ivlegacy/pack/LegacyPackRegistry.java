package ivlegacy.pack;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import ivlegacy.IVLegacy;
import ivlegacy.LegacyConfig;
import ivlegacy.resource.LegacyPackResources;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackSelectionConfig;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackCompatibility;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.world.flag.FeatureFlagSet;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.AddPackFindersEvent;

public final class LegacyPackRegistry {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Pattern LOADER_VERSION = Pattern.compile("loaderVersion\\s*=\\s*\"\\[?([0-9]+)");
    private static final Pattern VERSION_IN_NAME = Pattern.compile("(1\\.12\\.2|1\\.16\\.5|1\\.20\\.1|1\\.21\\.1)");
    private static final List<String> VERSION_FOLDERS = List.of(
            "1.4.7", "1.5.2", "1.6.4", "1.7.10", "1.12.2", "1.16.5", "1.20.1", "1.2.5", "b1.7.3"
    );
    private static final Object LOCK = new Object();
    private static final List<LegacyPack> PACKS = new CopyOnWriteArrayList<>();
    private static final Map<String, LegacyPack> BY_NAMESPACE = new ConcurrentHashMap<>();
    private static final List<File> EXTRA_DIRS = new CopyOnWriteArrayList<>();
    private static final List<String> NOTES = new CopyOnWriteArrayList<>();
    private static final Map<Path, LegacyPackResources.Contents> MODEL_CACHE = new ConcurrentHashMap<>();
    private static volatile boolean scanned;

    private LegacyPackRegistry() {
    }

    public static void ensureScanned() {
        if (scanned) {
            return;
        }
        synchronized (LOCK) {
            if (scanned) {
                return;
            }
            scan();
            scanned = true;
        }
    }

    public static void rescan() {
        synchronized (LOCK) {
            PACKS.clear();
            BY_NAMESPACE.clear();
            EXTRA_DIRS.clear();
            NOTES.clear();
            MODEL_CACHE.clear();
            scan();
            scanned = true;
        }
    }

    private static void scan() {
        LegacyConfig.Data config = LegacyConfig.get();
        Path gameDirectory = FMLPaths.GAMEDIR.get();
        Set<Path> visited = new HashSet<>();
        if (config.scanModsFolder) {
            Path mods = gameDirectory.resolve("mods");
            scanRoot(mods, visited);
            for (String folder : VERSION_FOLDERS) {
                scanRoot(mods.resolve(folder), visited);
            }
        }
        for (String folder : config.packFolders) {
            Path path = Path.of(folder);
            if (!path.isAbsolute()) {
                path = LegacyConfig.baseDir().resolve(folder);
            }
            scanRoot(path, visited);
        }
        Path cache = PackCache.directory();
        if (Files.isDirectory(cache)) {
            EXTRA_DIRS.add(cache.toFile());
        }
        writeReport();
        logSummary();
    }

    private static void scanRoot(Path root, Set<Path> visited) {
        if (!Files.isDirectory(root)) {
            return;
        }
        Path normalized = root.toAbsolutePath().normalize();
        if (!visited.add(normalized)) {
            return;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(root)) {
            for (Path child : stream) {
                if (Files.isDirectory(child)) {
                    if (hasPackDefinition(child)) {
                        inspectFolder(child);
                    }
                    continue;
                }
                String name = child.getFileName().toString().toLowerCase();
                if (name.endsWith(".jar") || name.endsWith(".zip")) {
                    inspectArchive(child, child, true);
                }
            }
        } catch (IOException exception) {
            IVLegacy.LOGGER.warn("Could not scan pack directory {}", root, exception);
        }
    }

    private static boolean hasPackDefinition(Path directory) {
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

    private static void inspectFolder(Path folder) {
        try {
            Path archive = PackCache.cacheFolder(folder);
            inspectArchive(archive, folder, false);
        } catch (IOException exception) {
            NOTES.add("Could not package folder pack " + folder + ": " + exception.getMessage());
            IVLegacy.LOGGER.warn("Could not package folder pack {}", folder, exception);
        }
    }

    private static void inspectArchive(Path archive, Path origin, boolean copyZip) {
        Path source = archive;
        try {
            String lower = archive.getFileName().toString().toLowerCase();
            if (copyZip && lower.endsWith(".zip")) {
                source = PackCache.cacheZip(archive);
            }
        } catch (IOException exception) {
            NOTES.add("Could not cache " + archive + ": " + exception.getMessage());
            IVLegacy.LOGGER.warn("Could not cache pack archive {}", archive, exception);
            return;
        }
        try (ZipFile zipFile = new ZipFile(source.toFile(), StandardCharsets.UTF_8)) {
            if (zipFile.getEntry("META-INF/legacyconnector/provenance.json") != null) {
                IVLegacy.LOGGER.debug("Skipping Legacy Connector translated copy {}", origin);
                return;
            }
            List<PackDefinition> definitions = readDefinitions(zipFile, source, origin);
            if (definitions.isEmpty()) {
                definitions = readLoaderFallback(zipFile);
            }
            if (definitions.isEmpty()) {
                IVLegacy.LOGGER.debug("No Immersive Vehicles pack definition in {}", origin);
                return;
            }
            PackVersion version = detectVersion(zipFile, origin);
            for (PackDefinition definition : definitions) {
                if (!hasAssets(zipFile, definition.packId)) {
                    NOTES.add("Pack " + definition.packId + " in " + origin.getFileName() + " has no assets/" + definition.packId + " directory");
                    continue;
                }
                if (!definition.packId.matches("[a-z0-9_.-]+")) {
                    NOTES.add("Pack ID " + definition.packId + " in " + origin.getFileName() + " is not a valid resource namespace");
                }
                addPack(new LegacyPack(definition.packId, definition.packName, source, origin, version));
                if (source.getParent() != null) {
                    EXTRA_DIRS.add(source.toFile().getParentFile());
                }
            }
        } catch (IOException exception) {
            NOTES.add("Could not read " + origin + ": " + exception.getMessage());
            IVLegacy.LOGGER.warn("Could not read pack archive {}", origin, exception);
        }
    }

    private static List<PackDefinition> readDefinitions(ZipFile zipFile, Path source, Path origin) {
        List<PackDefinition> definitions = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Enumeration<? extends ZipEntry> entries = zipFile.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            String name = entry.getName();
            if (!name.endsWith("/packdefinition.json") && !name.equals("packdefinition.json")) {
                continue;
            }
            try {
                String text = readEntry(zipFile, entry, 1024 * 1024);
                JsonObject object = JsonParser.parseString(text).getAsJsonObject();
                String packId = string(object, "packID");
                if (packId == null || packId.isBlank()) {
                    packId = derivePackId(name, origin);
                }
                if (packId == null || packId.isBlank()) {
                    continue;
                }
                packId = packId.trim();
                if (!seen.add(packId)) {
                    continue;
                }
                String packName = string(object, "packName");
                if (packName == null || packName.isBlank()) {
                    packName = packId;
                }
                definitions.add(new PackDefinition(packId, packName));
            } catch (Exception exception) {
                NOTES.add("Invalid packdefinition.json in " + origin.getFileName() + ": " + exception.getMessage());
            }
        }
        return definitions;
    }

    private static List<PackDefinition> readLoaderFallback(ZipFile zipFile) {
        List<PackDefinition> definitions = new ArrayList<>();
        Enumeration<? extends ZipEntry> entries = zipFile.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            String name = entry.getName();
            if (!name.endsWith("ForgePackLoader.class") && !name.endsWith("MTSPackLoader.class") && !name.endsWith("IVPackLoader.class")) {
                continue;
            }
            String[] parts = name.split("/");
            if (parts.length < 2) {
                continue;
            }
            String packId = parts[parts.length - 2];
            if (packId.matches("[a-z0-9_.-]+")) {
                definitions.add(new PackDefinition(packId, packId));
            }
        }
        return definitions;
    }

    private static String derivePackId(String entryName, Path origin) {
        String[] parts = entryName.split("/");
        if (entryName.equals("packdefinition.json")) {
            return origin.getFileName().toString().replaceFirst("\\.[^.]+$", "");
        }
        if (parts.length >= 3 && parts[0].equals("assets")) {
            return parts[1];
        }
        return null;
    }

    private static boolean hasAssets(ZipFile zipFile, String packId) {
        String prefix = "assets/" + packId + "/";
        Enumeration<? extends ZipEntry> entries = zipFile.entries();
        while (entries.hasMoreElements()) {
            if (entries.nextElement().getName().startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static void addPack(LegacyPack pack) {
        LegacyPack existing = BY_NAMESPACE.get(pack.packId());
        if (existing == null) {
            BY_NAMESPACE.put(pack.packId(), pack);
            PACKS.add(pack);
            return;
        }
        PACKS.add(pack);
        NOTES.add("Duplicate pack ID " + pack.packId() + " in " + pack.origin().getFileName() + " and " + existing.origin().getFileName());
        if (pack.version().priority > existing.version().priority) {
            BY_NAMESPACE.put(pack.packId(), pack);
        }
    }

    private static PackVersion detectVersion(ZipFile zipFile, Path origin) {
        if (zipFile.getEntry("META-INF/neoforge.mods.toml") != null) {
            return PackVersion.MC_1_21_1;
        }
        String modsToml = readEntryQuietly(zipFile, "META-INF/mods.toml", 1024 * 1024);
        if (modsToml != null) {
            Matcher matcher = LOADER_VERSION.matcher(modsToml);
            if (matcher.find()) {
                int loader = Integer.parseInt(matcher.group(1));
                if (loader >= 47) {
                    return PackVersion.MC_1_20_1;
                }
                if (loader >= 36) {
                    return PackVersion.MC_1_16_5;
                }
            }
        }
        String metadata = readEntryQuietly(zipFile, "pack.mcmeta", 1024 * 1024);
        if (metadata == null) {
            Enumeration<? extends ZipEntry> entries = zipFile.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.getName().endsWith("/pack.mcmeta")) {
                    metadata = readEntryQuietly(zipFile, entry, 1024 * 1024);
                    break;
                }
            }
        }
        if (metadata != null) {
            try {
                JsonObject object = JsonParser.parseString(metadata).getAsJsonObject();
                JsonObject pack = object.has("pack") ? object.getAsJsonObject("pack") : object;
                if (pack.has("pack_format")) {
                    PackVersion version = PackVersion.fromPackFormat(pack.get("pack_format").getAsInt());
                    if (version != PackVersion.UNKNOWN) {
                        return version;
                    }
                }
            } catch (Exception exception) {
                IVLegacy.LOGGER.debug("Could not read pack.mcmeta in {}", origin, exception);
            }
        }
        if (zipFile.getEntry("mcmod.info") != null) {
            return PackVersion.MC_1_12_2;
        }
        Enumeration<? extends ZipEntry> entries = zipFile.entries();
        while (entries.hasMoreElements()) {
            String name = entries.nextElement().getName();
            if (name.endsWith("ForgePackLoader.class") || name.endsWith("MTSPackLoader.class") || name.endsWith("IVPackLoader.class")) {
                return PackVersion.MC_1_12_2;
            }
        }
        Matcher matcher = VERSION_IN_NAME.matcher(origin.getFileName().toString());
        if (matcher.find()) {
            return switch (matcher.group(1)) {
                case "1.12.2" -> PackVersion.MC_1_12_2;
                case "1.16.5" -> PackVersion.MC_1_16_5;
                case "1.20.1" -> PackVersion.MC_1_20_1;
                case "1.21.1" -> PackVersion.MC_1_21_1;
                default -> PackVersion.UNKNOWN;
            };
        }
        return PackVersion.UNKNOWN;
    }

    private static String readEntryQuietly(ZipFile zipFile, String name, int limit) {
        ZipEntry entry = zipFile.getEntry(name);
        if (entry == null) {
            return null;
        }
        return readEntryQuietly(zipFile, entry, limit);
    }

    private static String readEntryQuietly(ZipFile zipFile, ZipEntry entry, int limit) {
        try {
            return readEntry(zipFile, entry, limit);
        } catch (IOException exception) {
            return null;
        }
    }

    private static String readEntry(ZipFile zipFile, ZipEntry entry, int limit) throws IOException {
        try (InputStream stream = zipFile.getInputStream(entry)) {
            byte[] bytes = stream.readNBytes(limit);
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }

    private static String string(JsonObject object, String key) {
        JsonElement element = object.get(key);
        return element == null || element.isJsonNull() ? null : element.getAsString();
    }

    public static void addScanDirectories(List<File> directories) {
        ensureScanned();
        List<File> additions = new ArrayList<>();
        for (File directory : EXTRA_DIRS) {
            if (directory.isDirectory() && !containsDirectory(directories, directory)) {
                additions.add(directory);
            }
        }
        if (!additions.isEmpty()) {
            directories.addAll(0, additions);
        }
    }

    private static boolean containsDirectory(List<File> directories, File directory) {
        String absolute = directory.getAbsolutePath();
        for (File existing : directories) {
            if (existing.getAbsolutePath().equals(absolute)) {
                return true;
            }
        }
        return false;
    }

    public static void registerResourcePacks(AddPackFindersEvent event) {
        LegacyConfig.Data config = LegacyConfig.get();
        if (!config.registerResourcePacks) {
            return;
        }
        ensureScanned();
        Map<Path, List<LegacyPack>> bySource = new LinkedHashMap<>();
        for (LegacyPack pack : BY_NAMESPACE.values()) {
            bySource.computeIfAbsent(pack.source().toAbsolutePath().normalize(), key -> new ArrayList<>()).add(pack);
        }
        for (Map.Entry<Path, List<LegacyPack>> entry : bySource.entrySet()) {
            Path source = entry.getKey();
            if (isLoadedMod(source)) {
                continue;
            }
            List<LegacyPack> packs = entry.getValue();
            packs.sort(Comparator.comparing(LegacyPack::packId));
            String names = String.join(", ", packs.stream().map(LegacyPack::packName).toList());
            String identifier = "ivlegacy/" + sanitizeName(source.getFileName().toString()) + "/"
                    + Integer.toHexString(source.toString().hashCode());
            Component title = Component.literal(names.isBlank() ? source.getFileName().toString() : names);
            Component description = Component.literal("Legacy Immersive Vehicles assets from " + source.getFileName());
            PackLocationInfo location = new PackLocationInfo(identifier, title, PackSource.DEFAULT, Optional.empty());
            Pack.Metadata metadata = new Pack.Metadata(description, PackCompatibility.COMPATIBLE, FeatureFlagSet.of(), List.of(), false);
            PackSelectionConfig selection = new PackSelectionConfig(true, Pack.Position.BOTTOM, false);
            LegacyPackResources.Contents contents = MODEL_CACHE.computeIfAbsent(source, path -> LegacyPackResources.buildContents(path, BY_NAMESPACE.keySet()));
            Pack resourcePack = new Pack(location, new LegacyPackResources.Supplier(source, contents), metadata, selection);
            event.addRepositorySource(consumer -> consumer.accept(resourcePack));
            IVLegacy.LOGGER.info("Registered legacy resource pack {} ({}) from {}", names, identifier, source);
        }
    }

    private static boolean isLoadedMod(Path path) {
        try {
            Path normalized = path.toAbsolutePath().normalize();
            for (var info : ModList.get().getModFiles()) {
                Path modPath = info.getFile().getFilePath().toAbsolutePath().normalize();
                if (modPath.equals(normalized)) {
                    return true;
                }
            }
        } catch (Exception exception) {
            IVLegacy.LOGGER.debug("Could not inspect loaded mod files", exception);
        }
        return false;
    }

    private static String sanitizeName(String name) {
        return name.toLowerCase().replaceAll("[^a-z0-9_.-]", "_");
    }

    public static LegacyPack byNamespace(String namespace) {
        ensureScanned();
        return BY_NAMESPACE.get(namespace);
    }

    public static List<LegacyPack> packs() {
        ensureScanned();
        return List.copyOf(PACKS);
    }

    public static Path reportPath() {
        return LegacyConfig.baseDir().resolve("report.json");
    }

    public static void writeReport() {
        JsonObject root = new JsonObject();
        root.addProperty("bridge", "ivlegacy");
        root.addProperty("generated", Instant.now().toString());
        root.addProperty("packCount", PACKS.size());
        root.addProperty("uniquePackCount", BY_NAMESPACE.size());
        var packs = new com.google.gson.JsonArray();
        for (LegacyPack pack : PACKS) {
            JsonObject object = new JsonObject();
            object.addProperty("packId", pack.packId());
            object.addProperty("packName", pack.packName());
            object.addProperty("version", pack.version().displayName);
            object.addProperty("origin", pack.origin().toAbsolutePath().toString());
            object.addProperty("assets", pack.source().toAbsolutePath().toString());
            object.addProperty("loadedAsMod", isLoadedMod(pack.source()));
            packs.add(object);
        }
        root.add("packs", packs);
        var notes = new com.google.gson.JsonArray();
        for (String note : new LinkedHashSet<>(NOTES)) {
            notes.add(note);
        }
        root.add("notes", notes);
        try {
            Files.createDirectories(reportPath().getParent());
            Files.writeString(reportPath(), GSON.toJson(root), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            IVLegacy.LOGGER.warn("Could not write {}", reportPath(), exception);
        }
    }

    private static void logSummary() {
        Map<PackVersion, Integer> counts = new LinkedHashMap<>();
        for (LegacyPack pack : BY_NAMESPACE.values()) {
            counts.merge(pack.version(), 1, Integer::sum);
        }
        StringBuilder summary = new StringBuilder();
        for (Map.Entry<PackVersion, Integer> entry : counts.entrySet()) {
            if (!summary.isEmpty()) {
                summary.append(", ");
            }
            summary.append(entry.getKey().displayName).append(": ").append(entry.getValue());
        }
        IVLegacy.LOGGER.info("Detected {} legacy Immersive Vehicles pack(s) [{}]", BY_NAMESPACE.size(), summary);
        for (LegacyPack pack : BY_NAMESPACE.values()) {
            IVLegacy.LOGGER.info("  {} ({}) <- {}", pack.packId(), pack.version().displayName, pack.origin().getFileName());
        }
        for (String note : new LinkedHashSet<>(NOTES)) {
            IVLegacy.LOGGER.warn("Note: {}", note);
        }
    }

    private record PackDefinition(String packId, String packName) {
    }
}
