package ivlegacy.pack;

import java.util.Locale;

public enum PackVersion {
    MC_1_12_2("1.12.2", 1),
    MC_1_16_5("1.16.5", 2),
    MC_1_20_1("1.20.1", 3),
    MC_1_21_1("1.21.1", 4),
    UNKNOWN("unknown", 0);

    public final String displayName;
    public final int priority;

    PackVersion(String displayName, int priority) {
        this.displayName = displayName;
        this.priority = priority;
    }

    public static PackVersion fromPackFormat(int format) {
        return switch (format) {
            case 3 -> MC_1_12_2;
            case 6 -> MC_1_16_5;
            case 15 -> MC_1_20_1;
            case 34 -> MC_1_21_1;
            default -> UNKNOWN;
        };
    }

    public boolean isTargetLegacy() {
        return this == MC_1_12_2 || this == MC_1_16_5 || this == MC_1_20_1;
    }

    @Override
    public String toString() {
        return displayName.toLowerCase(Locale.ROOT);
    }
}
