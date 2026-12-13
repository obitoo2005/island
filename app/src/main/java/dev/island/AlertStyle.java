package dev.island;

/** Presentation overrides only. Eligibility, exclusions and global privacy always win. */
public enum AlertStyle {
    DEFAULT, COMPACT, CARD, PRIVATE, OFF;

    public static final String PREFIX = "alert_style:";

    public static AlertStyle from(String value) {
        for (AlertStyle style : values()) if (style.name().equals(value)) return style;
        return DEFAULT;
    }

    public boolean compact(boolean smart, boolean important) {
        return this == COMPACT || this == PRIVATE || this == DEFAULT && smart && !important;
    }

    public boolean previews(boolean global) {
        return global && this != OFF && this != PRIVATE;
    }
}
