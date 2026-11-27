package com.example.fear_of_sound.integration;

import com.example.fear_of_sound.SoundTracker.SoundRecord;
import com.example.fear_of_sound.config.AdvancedFearOverrideRegistry;
import com.example.fear_of_sound.config.FearofSoundConfig;
import com.example.fear_of_sound.config.FearofSoundConfig.SoundConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.registries.BuiltInRegistries;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

public class SoundAttractIntegration {
    private static final AtomicBoolean WARNED = new AtomicBoolean();
    public static boolean addSoundDirect(SoundEvent sound, BlockPos pos, String dimensionKey, double range, double weight, int lifetime) {
        if (pos == null || dimensionKey == null || !Double.isFinite(range) || !Double.isFinite(weight)
                || range <= 0.0 || weight <= 0.0 || lifetime <= 0) return false;
        try {
            Class<?> trackerClass = Class.forName("com.example.soundattract.tracking.SoundTracker");
            try {
                trackerClass.getMethod(
                        "addSound",
                        SoundEvent.class,
                        BlockPos.class,
                        String.class,
                        double.class,
                        double.class,
                        int.class
                ).invoke(null, sound, pos, dimensionKey, range, weight, lifetime);
                return true;
            } catch (NoSuchMethodException ignored) {
                trackerClass.getMethod(
                        "addSound",
                        SoundEvent.class,
                        BlockPos.class,
                        String.class
                ).invoke(null, sound, pos, dimensionKey);
                return true;
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            warnOnce(e);
            return false;
        }
    }

    public static SoundRecord findNearestSound(Mob mob) {
        try {
            Class<?> trackerClass = Class.forName("com.example.soundattract.tracking.SoundTracker");
            Level level = mob.level();
            if (level == null || level.isClientSide || !mob.isAlive()) return null;
            BlockPos mobPos = mob.blockPosition();
            Vec3 mobEyePos = mob.getEyePosition();

            Object attractSound = trackerClass.getMethod("findNearestSound", 
                    Mob.class, Level.class, BlockPos.class, Vec3.class)
                    .invoke(null, mob, level, mobPos, mobEyePos);

            if (attractSound == null) {
                return null;
            }

            Class<?> soundRecordClass = Class.forName("com.example.soundattract.tracking.SoundTracker$SoundRecord");
            SoundEvent soundEventKey = (SoundEvent) soundRecordClass.getField("sound").get(attractSound);
            String soundId;
            try {
                soundId = (String) soundRecordClass.getField("soundId").get(attractSound);
            } catch (NoSuchFieldException oldApi) {
                soundId = soundEventKey == null ? null : soundEventKey.getLocation().toString();
            }
            double finalRange = (Double) soundRecordClass.getField("range").get(attractSound);
            double finalWeight = (Double) soundRecordClass.getField("weight").get(attractSound);

            if (!Double.isFinite(finalRange) || !Double.isFinite(finalWeight) || finalRange <= 0 || finalWeight <= 0) {
                if (soundEventKey != null && FearofSoundConfig.SOUND_CONFIGS_CACHE.containsKey(soundEventKey)) {
                    SoundConfig fearConfig = FearofSoundConfig.SOUND_CONFIGS_CACHE.get(soundEventKey);
                    if (fearConfig != null) {
                        finalRange = fearConfig.range;
                        finalWeight = fearConfig.weight;
                    }
                }
            }

            if (!Double.isFinite(finalRange) || !Double.isFinite(finalWeight) || finalRange <= 0 || finalWeight <= 0) {
                return null;
            }

            ResourceLocation sid = ResourceLocation.tryParse(soundId);
            if (sid == null && soundId != null) {
                try {
                    sid = (ResourceLocation) trackerClass.getMethod("extractBaseSoundLocation", String.class)
                            .invoke(null, soundId);
                } catch (ReflectiveOperationException ignored) {
                    // Older Sound Attract builds may not expose integration sound ID parsing.
                }
            }
            if (sid == null && soundEventKey != null) sid = BuiltInRegistries.SOUND_EVENT.getKey(soundEventKey);
            if (!AdvancedFearOverrideRegistry.shouldFear(mob, sid)) {
                return null;
            }
            
            Object posObj = soundRecordClass.getField("pos").get(attractSound);
            BlockPos pos;
            if (posObj instanceof BlockPos bp) {
                pos = bp;
            } else if (posObj instanceof Vec3 v) {
                pos = BlockPos.containing(v);
            } else {
                return null;
            }
            int ticksRemaining = (Integer) soundRecordClass.getField("ticksRemaining").get(attractSound);
            String dimensionKey = (String) soundRecordClass.getField("dimensionKey").get(attractSound);
            if (dimensionKey == null || !dimensionKey.equals(level.dimension().location().toString())) return null;
            if (ticksRemaining <= 0 || ticksRemaining > 20 * 60 * 10) return null;
            
            SoundRecord result = new SoundRecord(
                    soundEventKey,
                    soundId,
                    pos,
                    ticksRemaining,
                    dimensionKey,
                    finalRange,
                    finalWeight
            );
            return result;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            warnOnce(e);
            return null;
        }
    }

    private static void warnOnce(Throwable error) {
        if (WARNED.compareAndSet(false, true)) {
            com.example.fear_of_sound.FearofSoundMod.LOGGER.warn(
                    "Sound Attract adapter unavailable; using Fear of Sound's standalone sound tracker: {}", error.toString());
        }
    }

}
