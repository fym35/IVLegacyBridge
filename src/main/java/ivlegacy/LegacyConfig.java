package ivlegacy;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.neoforged.fml.loading.FMLPaths;

public final class LegacyConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static volatile Data data;

    private LegacyConfig() {
    }

    public static Data get() {
        Data current = data;
        if (current == null) {
            synchronized (LegacyConfig.class) {
                current = data;
                if (current == null) {
                    current = load();
                    data = current;
                }
            }
        }
        return current;
    }

    public static Path configPath() {
        return FMLPaths.CONFIGDIR.get().resolve("ivlegacy").resolve("config.json");
    }

    public static Path baseDir() {
        return configPath().getParent();
    }

    public static void reload() {
        synchronized (LegacyConfig.class) {
            data = load();
        }
    }

    private static Data load() {
        Path path = configPath();
        Data loaded = null;
        if (Files.exists(path)) {
            try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                loaded = GSON.fromJson(reader, Data.class);
            } catch (IOException | JsonSyntaxException exception) {
                IVLegacy.LOGGER.warn("Could not read {}; using defaults", path, exception);
            }
        }
        if (loaded == null) {
            loaded = new Data();
        }
        loaded.normalize();
        save(path, loaded);
        return loaded;
    }

    private static void save(Path path, Data value) {
        try {
            Files.createDirectories(path.getParent());
            try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
                GSON.toJson(value, writer);
            }
        } catch (IOException exception) {
            IVLegacy.LOGGER.warn("Could not write {}", path, exception);
        }
    }

    public static final class Data {
        public boolean scanModsFolder = true;
        public boolean registerResourcePacks = true;
        public boolean repairJson = true;
        public boolean debug = false;
        public List<String> packFolders = new ArrayList<>(List.of("packs"));

        public void normalize() {
            if (packFolders == null) {
                packFolders = new ArrayList<>();
            }
            if (packFolders.isEmpty()) {
                packFolders.add("packs");
            }
        }
    }
}
