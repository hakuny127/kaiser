package com.kaiser.teamplugin;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Color;

public enum TeamColor {
    RED("빨강", NamedTextColor.RED, Color.fromRGB(255, 85, 85)),
    GOLD("주황", NamedTextColor.GOLD, Color.fromRGB(255, 170, 0)),
    YELLOW("노랑", NamedTextColor.YELLOW, Color.fromRGB(255, 255, 85)),
    GREEN("연두", NamedTextColor.GREEN, Color.fromRGB(85, 255, 85)),
    DARK_GREEN("초록", NamedTextColor.DARK_GREEN, Color.fromRGB(0, 170, 0)),
    AQUA("하늘", NamedTextColor.AQUA, Color.fromRGB(85, 255, 255)),
    DARK_AQUA("청록", NamedTextColor.DARK_AQUA, Color.fromRGB(0, 170, 170)),
    BLUE("파랑", NamedTextColor.BLUE, Color.fromRGB(85, 85, 255)),
    LIGHT_PURPLE("분홍", NamedTextColor.LIGHT_PURPLE, Color.fromRGB(255, 85, 255)),
    DARK_PURPLE("보라", NamedTextColor.DARK_PURPLE, Color.fromRGB(170, 0, 170)),
    WHITE("하양", NamedTextColor.WHITE, Color.fromRGB(255, 255, 255)),
    GRAY("회색", NamedTextColor.GRAY, Color.fromRGB(170, 170, 170));

    private final String koreanName;
    private final NamedTextColor color;
    private final Color bukkitColor;

    TeamColor(String koreanName, NamedTextColor color, Color bukkitColor) {
        this.koreanName = koreanName;
        this.color = color;
        this.bukkitColor = bukkitColor;
    }

    public String getKoreanName() {
        return koreanName;
    }

    public NamedTextColor getColor() {
        return color;
    }

    public Color getBukkitColor() {
        return bukkitColor;
    }

    public static TeamColor parse(String input) {
        if (input == null) return null;
        String trimmed = input.trim();
        for (TeamColor tc : values()) {
            if (tc.name().equalsIgnoreCase(trimmed) || tc.koreanName.equalsIgnoreCase(trimmed)) {
                return tc;
            }
        }
        return null;
    }
}
