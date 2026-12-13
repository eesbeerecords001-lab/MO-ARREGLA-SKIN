package com.premiumskinfix;

import java.util.regex.Pattern;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.logging.LogUtils;

import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.loading.FMLPaths;

import org.slf4j.Logger;

@Mod(PremiumSkinFix.MOD_ID)
public class PremiumSkinFix {

    public static final String MOD_ID = "premiumskinfix";
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Pattern VALID_NAME = Pattern.compile("^[A-Za-z0-9_]{1,16}$");

    public PremiumSkinFix() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, SkinFixConfig.SPEC);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {
        SkinService.init(FMLPaths.CONFIGDIR.get().resolve("premiumskinfix-cache.json"));
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        SkinService.shutdown();
    }

    @SubscribeEvent
    public void onPlayerLoad(PlayerEvent.LoadFromFile event) {
        if (!SkinFixConfig.ENABLED.get()) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }

        GameProfile profile = player.getGameProfile();
        if (profile.getProperties().containsKey("textures")) {
            return;
        }

        String name = profile.getName();
        if (name == null || !VALID_NAME.matcher(name).matches()) {
            return;
        }

        for (String blocked : SkinFixConfig.BLOCKED_NAMES.get()) {
            if (blocked.equalsIgnoreCase(name)) {
                LOGGER.info("[PremiumSkinFix] '{}' is on the blocked list, no skin applied.", name);
                return;
            }
        }

        SkinService.Entry entry = SkinService.lookup(name, SkinFixConfig.LOOKUP_TIMEOUT_MS.get());
        if (entry == null || !entry.found) {
            LOGGER.info("[PremiumSkinFix] No premium skin applied for '{}' (not a premium name, or Mojang did not answer in time).", name);
            return;
        }

        profile.getProperties().removeAll("textures");
        profile.getProperties().put("textures", new Property("textures", entry.value, entry.signature));
        LOGGER.info("[PremiumSkinFix] Applied the premium skin of '{}'.", name);
    }
}
