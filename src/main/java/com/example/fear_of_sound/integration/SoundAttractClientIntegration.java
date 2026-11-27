package com.example.fear_of_sound.integration;

import com.example.fear_of_sound.FearofSoundMod;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

import java.lang.reflect.Constructor;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/** Client-only bridge for Sound Attract's registered serverbound payload. */
public final class SoundAttractClientIntegration {
    private static final AtomicBoolean WARNED = new AtomicBoolean();
    private static volatile Constructor<?> actionConstructor;
    private static volatile Constructor<?> defaultConstructor;
    private static volatile boolean resolved;

    private SoundAttractClientIntegration() {
    }

    public static boolean sendSound(ResourceLocation soundId, double x, double y, double z, ResourceLocation dimension,
                                    Optional<UUID> sourcePlayerUUID, String playerAction) {
        try {
            resolve();
            Constructor<?> constructor = playerAction == null ? defaultConstructor : actionConstructor;
            if (constructor == null) constructor = defaultConstructor;
            if (constructor == null) return false;
            Object message = playerAction != null && constructor == actionConstructor
                    ? constructor.newInstance(soundId, x, y, z, dimension, sourcePlayerUUID, playerAction)
                    : constructor.newInstance(soundId, x, y, z, dimension, sourcePlayerUUID);
            if (!(message instanceof CustomPacketPayload payload)) return false;
            var connection = Minecraft.getInstance().getConnection();
            if (connection == null || !connection.hasChannel(payload)) return false;
            PacketDistributor.sendToServer(payload);
            return true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            if (WARNED.compareAndSet(false, true)) {
                FearofSoundMod.LOGGER.warn("Sound Attract client bridge unavailable; using the local sound payload: {}", error.toString());
            }
            return false;
        }
    }

    private static void resolve() throws ReflectiveOperationException {
        if (resolved) return;
        synchronized (SoundAttractClientIntegration.class) {
            if (resolved) return;
            Class<?> messageClass = Class.forName("com.example.soundattract.network.SoundMessage", false,
                    SoundAttractClientIntegration.class.getClassLoader());
            actionConstructor = findConstructor(messageClass, ResourceLocation.class, double.class, double.class,
                    double.class, ResourceLocation.class, Optional.class, String.class);
            defaultConstructor = findConstructor(messageClass, ResourceLocation.class, double.class, double.class,
                    double.class, ResourceLocation.class, Optional.class);
            resolved = true;
        }
    }

    private static Constructor<?> findConstructor(Class<?> type, Class<?>... parameterTypes) {
        try {
            return type.getConstructor(parameterTypes);
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }
}
