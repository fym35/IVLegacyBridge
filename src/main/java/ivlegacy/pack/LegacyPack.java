package ivlegacy.pack;

import java.nio.file.Path;

public record LegacyPack(String packId, String packName, Path source, Path origin, PackVersion version) {
    public String sourceName() {
        return origin.getFileName().toString();
    }
}
