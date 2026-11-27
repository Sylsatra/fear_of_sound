package com.example.fear_of_sound;

import com.example.fear_of_sound.config.ConfigAutoUpdater;
import com.example.fear_of_sound.config.FearofSoundConfig;
import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

@Mod(FearofSoundMod.MOD_ID)
public final class FearofSoundMod {
    public static final String MOD_ID = "fear_of_sound";
    public static final Logger LOGGER = LogUtils.getLogger();
    public static boolean isSoundAttractLoaded;

    public static void debug(String message, Object... arguments) {
        if (FearofSoundConfig.DEBUG_LOGGING_CACHE) {
            LOGGER.debug(message, arguments);
        }
    }

    public FearofSoundMod(IEventBus modEventBus, ModContainer modContainer) {
        modEventBus.addListener(this::commonSetup);
        modEventBus.addListener(this::onModConfigEvent);
        modContainer.registerConfig(ModConfig.Type.COMMON, FearofSoundConfig.COMMON_SPEC, "fear_of_sound-common.toml");
        SoundNetwork.register(modEventBus);
        NeoForge.EVENT_BUS.register(ForgeEvents.class);
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        try {
            ConfigAutoUpdater.migrateIfNeeded();
            FearofSoundConfig.bakeConfig();
        } catch (Throwable error) {
            LOGGER.error("[FearOfSound] Failed to bake config during common setup.", error);
        }

        isSoundAttractLoaded = ModList.get().isLoaded("soundattract");
        event.enqueueWork(() -> handleTaczIntegration());
        event.enqueueWork(() -> {
            try {
                com.example.fear_of_sound.quantified.QuantifiedIntegration.bootstrap();
            } catch (Throwable error) {
                LOGGER.error("[FearOfSound] Failed to bootstrap Quantified integration.", error);
            }
        });
    }

    private void handleTaczIntegration() {
        if (ModList.get().isLoaded("tacz") && FearofSoundConfig.TACZ_ENABLED_CACHE) {
            try {
                NeoForge.EVENT_BUS.register(com.example.fear_of_sound.integration.TaczIntegrationEvents.class);
            } catch (NoClassDefFoundError error) {
                LOGGER.error("Failed to register TaCZ integration events. The TaCZ API might be missing or has changed.", error);
            }
        }
    }

    private void onModConfigEvent(ModConfigEvent event) {
        if ((event instanceof ModConfigEvent.Loading || event instanceof ModConfigEvent.Reloading)
                && event.getConfig().getSpec() == FearofSoundConfig.COMMON_SPEC) {
            FearofSoundConfig.bakeConfig();
            handleTaczIntegration();
        }
    }

    public static final class ForgeEvents {
        private ForgeEvents() {
        }

        @SubscribeEvent
        public static void onServerTick(ServerTickEvent.Post event) {
            SoundTracker.tick();
        }
    }
}
