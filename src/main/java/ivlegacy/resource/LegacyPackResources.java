package ivlegacy.resource;

import ivlegacy.IVLegacy;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.FilePackResources;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.metadata.MetadataSectionSerializer;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.resources.IoSupplier;

public final class LegacyPackResources implements PackResources {
    private static final String MODEL_PREFIX = "models/item/";
    private static final String ITEM_TEXTURE_PREFIX = "textures/item/";

    private final PackResources delegate;
    private final Contents contents;

    private LegacyPackResources(PackResources delegate, Contents contents) {
        this.delegate = delegate;
        this.contents = contents;
    }

    public static Contents buildContents(Path source, Set<String> packIds) {
        Map<String, Candidate> candidates = new HashMap<>();
        Set<String> existingModels = new HashSet<>();
        try (ZipFile zipFile = new ZipFile(source.toFile(), StandardCharsets.UTF_8)) {
            Enumeration<? extends ZipEntry> entries = zipFile.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if (name.startsWith("assets/mts/" + MODEL_PREFIX) && name.endsWith(".json")) {
                    existingModels.add(name.substring("assets/mts/".length()));
                }
            }
            entries = zipFile.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if (!name.startsWith("assets/") || !name.toLowerCase().endsWith(".png")) {
                    continue;
                }
                int namespaceEnd = name.indexOf('/', "assets/".length());
                if (namespaceEnd < 0) {
                    continue;
                }
                String namespace = name.substring("assets/".length(), namespaceEnd);
                if (!packIds.contains(namespace)) {
                    continue;
                }
                String remainder = name.substring(namespaceEnd + 1);
                if (!remainder.startsWith("textures/")) {
                    continue;
                }
                String texturePath = remainder.substring("textures/".length());
                int categoryEnd = texturePath.indexOf('/');
                if (categoryEnd < 0) {
                    continue;
                }
                String category = texturePath.substring(0, categoryEnd);
                if (category.equals("gui") || category.equals("mcfont") || category.equals("fonts")) {
                    continue;
                }
                String rest = texturePath.substring(categoryEnd + 1);
                rest = rest.substring(0, rest.length() - ".png".length());
                int slash = rest.lastIndexOf('/');
                String base = slash < 0 ? rest : rest.substring(slash + 1);
                if (!base.matches("[a-z0-9_.-]+") || !rest.matches("[a-z0-9_.-]+(/[a-z0-9_.-]+)*")) {
                    continue;
                }
                String modelPath = MODEL_PREFIX + namespace + "." + base + ".json";
                if (existingModels.contains(modelPath)) {
                    continue;
                }
                boolean itemTexture = category.equals("items") || category.equals("item");
                String alias = itemTexture ? rest : category + "/" + rest;
                String aliasPath = namespace + "/" + ITEM_TEXTURE_PREFIX + alias + ".png";
                String actualPath = "textures/" + category + "/" + rest + ".png";
                int priority = category.equals("item") ? 3 : itemTexture ? 2 : 1;
                Candidate previous = candidates.get(modelPath);
                if (previous == null || priority > previous.priority) {
                    candidates.put(modelPath, new Candidate(priority, namespace, alias, aliasPath, actualPath));
                }
            }
        } catch (IOException exception) {
            IVLegacy.LOGGER.debug("Could not build legacy item models for {}", source, exception);
        }
        Map<String, byte[]> models = new HashMap<>();
        Map<String, String> textureAliases = new HashMap<>();
        for (Map.Entry<String, Candidate> entry : candidates.entrySet()) {
            Candidate candidate = entry.getValue();
            String json = "{\"parent\":\"mts:item/basic\",\"textures\":{\"layer0\":\""
                    + candidate.namespace + ":item/" + candidate.alias + "\"}}";
            models.put(entry.getKey(), json.getBytes(StandardCharsets.UTF_8));
            textureAliases.put(candidate.aliasPath, candidate.actualPath);
        }
        return new Contents(models, textureAliases);
    }

    @Override
    public IoSupplier<InputStream> getRootResource(String... elements) {
        return delegate.getRootResource(elements);
    }

    @Override
    public IoSupplier<InputStream> getResource(PackType type, ResourceLocation location) {
        if (type == PackType.CLIENT_RESOURCES) {
            if (location.getNamespace().equals("mts")) {
                byte[] data = contents.models.get(location.getPath());
                if (data != null) {
                    return () -> new ByteArrayInputStream(data);
                }
            }
            String actual = contents.textureAliases.get(location.getNamespace() + "/" + location.getPath());
            if (actual != null) {
                ResourceLocation target = ResourceLocation.tryBuild(location.getNamespace(), actual);
                if (target != null) {
                    return delegate.getResource(type, target);
                }
            }
        }
        return delegate.getResource(type, location);
    }

    @Override
    public void listResources(PackType type, String namespace, String path, ResourceOutput output) {
        delegate.listResources(type, namespace, path, output);
        if (type != PackType.CLIENT_RESOURCES) {
            return;
        }
        String prefix = path.isEmpty() ? "" : path + "/";
        if (namespace.equals("mts")) {
            for (Map.Entry<String, byte[]> entry : contents.models.entrySet()) {
                if (!entry.getKey().startsWith(prefix)) {
                    continue;
                }
                ResourceLocation location = ResourceLocation.tryBuild(namespace, entry.getKey());
                if (location != null) {
                    byte[] data = entry.getValue();
                    output.accept(location, () -> new ByteArrayInputStream(data));
                }
            }
        }
        if (!path.startsWith("textures/item")) {
            return;
        }
        String aliasPrefix = namespace + "/" + prefix;
        for (Map.Entry<String, String> entry : contents.textureAliases.entrySet()) {
            if (!entry.getKey().startsWith(aliasPrefix)) {
                continue;
            }
            String aliasPath = entry.getKey().substring(namespace.length() + 1);
            ResourceLocation location = ResourceLocation.tryBuild(namespace, aliasPath);
            if (location == null) {
                continue;
            }
            ResourceLocation target = ResourceLocation.tryBuild(namespace, entry.getValue());
            if (target == null) {
                continue;
            }
            IoSupplier<InputStream> supplier = delegate.getResource(type, target);
            if (supplier != null) {
                output.accept(location, supplier);
            }
        }
    }

    @Override
    public Set<String> getNamespaces(PackType type) {
        Set<String> namespaces = new HashSet<>(delegate.getNamespaces(type));
        if (type == PackType.CLIENT_RESOURCES && !contents.models.isEmpty()) {
            namespaces.add("mts");
        }
        return namespaces;
    }

    @Override
    public <T> T getMetadataSection(MetadataSectionSerializer<T> serializer) throws IOException {
        return delegate.getMetadataSection(serializer);
    }

    @Override
    public PackLocationInfo location() {
        return delegate.location();
    }

    @Override
    public void close() {
        delegate.close();
    }

    private record Candidate(int priority, String namespace, String alias, String aliasPath, String actualPath) {
    }

    public record Contents(Map<String, byte[]> models, Map<String, String> textureAliases) {
    }

    public static final class Supplier implements Pack.ResourcesSupplier {
        private final Path source;
        private final Contents contents;

        public Supplier(Path source, Contents contents) {
            this.source = source;
            this.contents = contents;
        }

        @Override
        public PackResources openPrimary(PackLocationInfo location) {
            return new LegacyPackResources(new FilePackResources.FileResourcesSupplier(source).openPrimary(location), contents);
        }

        @Override
        public PackResources openFull(PackLocationInfo location, Pack.Metadata metadata) {
            return new LegacyPackResources(new FilePackResources.FileResourcesSupplier(source).openFull(location, metadata), contents);
        }
    }
}
