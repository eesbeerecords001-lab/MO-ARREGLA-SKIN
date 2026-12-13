package com.premiumskinfix;

import java.util.List;

import net.minecraftforge.common.ForgeConfigSpec;

public final class SkinFixConfig {

    public static final ForgeConfigSpec SPEC;

    public static final ForgeConfigSpec.BooleanValue ENABLED;
    public static final ForgeConfigSpec.IntValue LOOKUP_TIMEOUT_MS;
    public static final ForgeConfigSpec.IntValue CACHE_HOURS;
    public static final ForgeConfigSpec.IntValue NEGATIVE_CACHE_MINUTES;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> BLOCKED_NAMES;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();

        builder.push("general");

        ENABLED = builder
                .comment("Turn the skin fix on or off.")
                .define("enabled", true);

        LOOKUP_TIMEOUT_MS = builder
                .comment(
                        "How long (in milliseconds) the server waits for Mojang when a player joins and their skin",
                        "is not cached yet. This only blocks the server for names that were never looked up before.",
                        "If Mojang is slower than this, the player joins with the default skin and the lookup",
                        "finishes in the background, so the skin shows up the next time they join.",
                        "Set to 0 to never wait (skins then appear from the second join).")
                .defineInRange("lookupTimeoutMs", 3000, 0, 15000);

        CACHE_HOURS = builder
                .comment("How many hours a found skin stays cached before it is looked up again.")
                .defineInRange("cacheHours", 24, 1, 24 * 30);

        NEGATIVE_CACHE_MINUTES = builder
                .comment("How many minutes a name that is NOT a premium account stays cached before it is checked again.")
                .defineInRange("negativeCacheMinutes", 30, 1, 60 * 24);

        BLOCKED_NAMES = builder
                .comment(
                        "Names that never receive a premium skin (case-insensitive).",
                        "Stops people from joining a cracked server as a famous account to copy its skin.",
                        "Add the names of staff or well-known players you want to protect.")
                .defineListAllowEmpty("blockedNames",
                        List.of("notch", "jeb_", "dinnerbone", "grumm"),
                        o -> o instanceof String);

        builder.pop();

        SPEC = builder.build();
    }

    private SkinFixConfig() {
    }
}
