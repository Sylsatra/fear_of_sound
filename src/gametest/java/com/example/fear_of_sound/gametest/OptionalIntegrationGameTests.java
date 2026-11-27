package com.example.fear_of_sound.gametest;

import com.example.fear_of_sound.FearofSoundMod;
import com.example.fear_of_sound.ai.FearGoal;
import com.example.fear_of_sound.config.FearofSoundConfig;
import com.example.fear_of_sound.integration.ScentAttractIntegration;
import com.example.fear_of_sound.integration.SoundAttractIntegration;
import com.example.fear_of_sound.integration.SoundAttractLOSIntegration;
import com.example.fear_of_sound.quantified.QuantifiedCacheCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import com.mojang.authlib.GameProfile;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

@GameTestHolder(FearofSoundMod.MOD_ID)
public final class OptionalIntegrationGameTests {
    private static final String SOUND_ATTRACT = "com.example.soundattract.";
    private static final String QUANTIFIED_API = "org.admany.quantified.api.QuantifiedAPI";

    private OptionalIntegrationGameTests() {
    }

    @GameTestGenerator
    public static List<TestFunction> integrations() {
        List<TestFunction> tests = new ArrayList<>();
        ModList mods = ModList.get();
        if (mods.isLoaded("soundattract")) {
            tests.add(test("sound_attract_tracker", OptionalIntegrationGameTests::soundAttractTrackerRoundTrip));
            tests.add(test("sound_attract_scent", OptionalIntegrationGameTests::soundAttractScentEvidence));
            tests.add(test("sound_attract_walk_scent_fear", OptionalIntegrationGameTests::walkScentTriggersFear));
            tests.add(test("sound_attract_known_scent_memory", 180, OptionalIntegrationGameTests::knownScentMemoryExpires));
            tests.add(test("sound_attract_sight", OptionalIntegrationGameTests::soundAttractDeniesVisibleTarget));
        }
        if (mods.isLoaded("quantified")) {
            tests.add(test("quantified_cache", OptionalIntegrationGameTests::quantifiedReusesCachedValue));
        }
        return tests;
    }

    private static TestFunction test(String name, Consumer<GameTestHelper> body) {
        return test(name, 60, body);
    }

    private static TestFunction test(String name, int maxTicks, Consumer<GameTestHelper> body) {
        return new TestFunction(name, "optionalintegrationgametests." + name,
                FearofSoundMod.MOD_ID + ":empty", maxTicks, 0, true, body);
    }

    private static void soundAttractTrackerRoundTrip(GameTestHelper helper) {
        var observer = createMob(helper, EntityType.COW, new BlockPos(5, 2, 3));
        var sound = SoundEvents.BELL_BLOCK;
        BlockPos position = helper.absolutePos(new BlockPos(3, 2, 3));
        String dimension = helper.getLevel().dimension().location().toString();
        helper.assertTrue(SoundAttractIntegration.addSoundDirect(sound, position, dimension, 8.0, 3.0, 80),
                "The Fear of Sound bridge should add the bell sound to Sound Attract");

        helper.startSequence().thenWaitUntil(() -> {
            var record = SoundAttractIntegration.findNearestSound(observer);
            helper.assertTrue(record != null && record.sound == sound && position.equals(record.pos),
                    "The Fear of Sound bridge should read back the bell sound from Sound Attract");
            helper.assertTrue(dimension.equals(record.dimensionKey) && record.ticksRemaining > 0
                            && record.range > 0.0 && record.weight > 0.0,
                    "The translated sound record should keep its dimension and usable tracking fields");
        }).thenExecute(() -> {
            try {
                Class.forName(SOUND_ATTRACT + "tracking.SoundTracker")
                        .getMethod("removeSoundAt", BlockPos.class, String.class).invoke(null, position, dimension);
            } catch (ReflectiveOperationException error) {
                helper.fail("Could not remove the fixture sound: " + error);
            }
        }).thenSucceed();
    }

    private static void soundAttractScentEvidence(GameTestHelper helper) {
        var observer = createMob(helper, EntityType.COW, new BlockPos(3, 2, 3));
        BlockPos freshPosition = helper.absolutePos(new BlockPos(5, 2, 3));
        BlockPos stalePosition = helper.absolutePos(new BlockPos(6, 2, 3));
        long now = helper.getLevel().getGameTime();
        UUID owner = UUID.randomUUID();
        try {
            Class<?> managerType = Class.forName(SOUND_ATTRACT + "scents.ScentManager");
            var manager = ((Optional<?>) managerType.getMethod("get", Level.class).invoke(null, helper.getLevel()))
                    .orElseThrow();
            Class<?> nodeType = Class.forName(SOUND_ATTRACT + "scents.ScentNode");
            Class<?> sourceType = Class.forName(SOUND_ATTRACT + "scents.ScentSourceType");
            var windSource = sourceType.getField("PLAYER_WIND").get(null);
            var constructor = nodeType.getConstructor(Vec3.class, long.class, float.class, UUID.class, sourceType);
            var fresh = constructor.newInstance(Vec3.atCenterOf(freshPosition), now, 0.5F, owner, windSource);
            var stale = constructor.newInstance(Vec3.atCenterOf(stalePosition), now - 21, 0.9F, owner, windSource);
            var clearWind = managerType.getMethod("clearWindNodes", UUID.class);
            try {
                managerType.getMethod("replaceWindNodes", UUID.class, List.class)
                        .invoke(manager, owner, List.of(fresh, stale));
                ScentAttractIntegration.clearCache();
                List<ScentAttractIntegration.Evidence> evidence = ScentAttractIntegration.sample(observer, now, 20, 8)
                        .stream().filter(value -> owner.equals(value.owner())).toList();
                helper.assertValueEqual(evidence.size(), 1, "Only the recent scent from the fixture should be returned");
                var node = evidence.getFirst();
                helper.assertTrue(freshPosition.equals(node.position()) && node.timestamp() == now
                                && node.strength() == 0.5F && windSource.toString().equals(node.sourceType()),
                        "The scent bridge should translate the Sound Attract node fields");
                helper.assertFalse(ScentAttractIntegration.sample(observer, now, 20, 1).stream()
                                .anyMatch(value -> owner.equals(value.owner())),
                        "The fixture scent should be excluded by a shorter radius");
            } finally {
                try {
                    clearWind.invoke(manager, owner);
                } finally {
                    ScentAttractIntegration.clearCache();
                }
            }
        } catch (ReflectiveOperationException error) {
            helper.fail("Could not use the Sound Attract scent fixture API: " + error);
        }
        helper.succeed();
    }

    private static void soundAttractDeniesVisibleTarget(GameTestHelper helper) {
        var observer = createMob(helper, EntityType.ZOMBIE, new BlockPos(2, 2, 3));
        var target = createMob(helper, EntityType.COW, new BlockPos(14, 2, 3));
        helper.assertTrue(observer.hasLineOfSight(target), "The fixture target must be visible to vanilla");
        try {
            var common = Class.forName(SOUND_ATTRACT + "config.SoundAttractConfig").getField("COMMON").get(null);
            var maxRange = (ModConfigSpec.DoubleValue) common.getClass().getField("maxStealthDetectionRange").get(common);
            double originalRange = maxRange.get();
            try {
                maxRange.set(8.0);
                var detection = Class.forName(SOUND_ATTRACT + "event.StealthDetectionEvents")
                        .getMethod("canMobDetectLivingEntity", Mob.class, LivingEntity.class);
                helper.assertFalse((boolean) detection.invoke(null, observer, target),
                        "The configured Sound Attract detection range should reject the visible fixture target");
                helper.assertFalse(SoundAttractLOSIntegration.canDetect(observer, target),
                        "The Fear of Sound sight bridge should honor Sound Attract's denial of a visible target");
            } finally {
                maxRange.set(originalRange);
            }
        } catch (ReflectiveOperationException error) {
            helper.fail("Could not use the Sound Attract sight fixture API: " + error);
        }
        helper.succeed();
    }

    private static void walkScentTriggersFear(GameTestHelper helper) {
        var observer = createMob(helper, EntityType.COW, new BlockPos(3, 2, 3));
        BlockPos playerPosition = helper.absolutePos(new BlockPos(8, 2, 3));
        UUID playerId = UUID.randomUUID();
        FakePlayer player = FakePlayerFactory.get((net.minecraft.server.level.ServerLevel) helper.getLevel(),
                new GameProfile(playerId, "ScentFixture" + playerId.toString().substring(0, 8)));
        player.setPos(Vec3.atBottomCenterOf(playerPosition));
        FearGoal goal = new FearGoal(observer, 0.8);
        boolean originalFearScent = FearofSoundConfig.SCENT_AWARENESS_ENABLED_CACHE;
        int originalRadius = FearofSoundConfig.SCENT_AWARENESS_RADIUS_CACHE;
        Object common = null;
        ModConfigSpec.BooleanValue enabled = null;
        ModConfigSpec.DoubleValue interval = null;
        ModConfigSpec.BooleanValue waterStops = null;
        boolean originalEnabled = false;
        double originalInterval = 0.0;
        boolean originalWaterStops = false;
        try {
            common = Class.forName(SOUND_ATTRACT + "config.SoundAttractConfig").getField("COMMON").get(null);
            enabled = (ModConfigSpec.BooleanValue) common.getClass().getField("enableScentSystem").get(common);
            interval = (ModConfigSpec.DoubleValue) common.getClass().getField("scentCreationIntervalBlocks").get(common);
            waterStops = (ModConfigSpec.BooleanValue) common.getClass().getField("waterStopsScent").get(common);
            originalEnabled = enabled.get();
            originalInterval = interval.get();
            originalWaterStops = waterStops.get();
            enabled.set(true);
            interval.set(1.0);
            waterStops.set(false);
            FearofSoundConfig.SCENT_AWARENESS_ENABLED_CACHE = true;
            FearofSoundConfig.SCENT_AWARENESS_RADIUS_CACHE = 16;
            NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(player));
            player.setPos(playerPosition.getX() + 0.5, playerPosition.getY(), playerPosition.getZ());
            NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(player));
            ScentAttractIntegration.clearCache();
            helper.assertFalse(ScentAttractIntegration.sample(observer, helper.getLevel().getGameTime(), 600, 16)
                            .stream().anyMatch(evidence -> playerId.equals(evidence.owner())),
                    "Movement below the configured threshold must not create player-walk scent");
            player.setPos(playerPosition.getX() + 1.5, playerPosition.getY(), playerPosition.getZ());
            NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(player));
            ScentAttractIntegration.clearCache();
            List<ScentAttractIntegration.Evidence> evidence = ScentAttractIntegration.sample(
                    observer, helper.getLevel().getGameTime(), 600, 16);
            helper.assertTrue(evidence.stream().anyMatch(node -> playerId.equals(node.owner())
                            && "PLAYER_WALK".equals(node.sourceType())),
                    "Sound Attract should publish fresh PLAYER_WALK scent after threshold movement");
            helper.assertTrue(goal.canUse(), "A nearby unfamiliar player-walk scent should activate Fear of Sound");
            helper.assertTrue(threatKeys(goal).contains("scent-ambiguous:local"),
                    "Unrecognized player-walk scent should be represented as ambiguous scent evidence");
        } catch (ReflectiveOperationException error) {
            helper.fail("Could not configure or inspect the Sound Attract scent producer: " + error);
        } finally {
            FearofSoundConfig.SCENT_AWARENESS_ENABLED_CACHE = originalFearScent;
            FearofSoundConfig.SCENT_AWARENESS_RADIUS_CACHE = originalRadius;
            if (enabled != null) enabled.set(originalEnabled);
            if (interval != null) interval.set(originalInterval);
            if (waterStops != null) waterStops.set(originalWaterStops);
            ScentAttractIntegration.clearCache();
        }
        helper.succeed();
    }

    private static void knownScentMemoryExpires(GameTestHelper helper) {
        var observer = createMob(helper, EntityType.COW, new BlockPos(3, 2, 3));
        BlockPos playerPosition = helper.absolutePos(new BlockPos(8, 2, 3));
        UUID playerId = UUID.randomUUID();
        FakePlayer player = FakePlayerFactory.get((net.minecraft.server.level.ServerLevel) helper.getLevel(),
                new GameProfile(playerId, "KnownScent" + playerId.toString().substring(0, 8)));
        player.setPos(Vec3.atBottomCenterOf(playerPosition));
        FearGoal goal = new FearGoal(observer, 0.8);
        boolean originalFearScent = FearofSoundConfig.SCENT_AWARENESS_ENABLED_CACHE;
        int originalRadius = FearofSoundConfig.SCENT_AWARENESS_RADIUS_CACHE;
        FearofSoundConfig.SCENT_AWARENESS_ENABLED_CACHE = true;
        FearofSoundConfig.SCENT_AWARENESS_RADIUS_CACHE = 16;
        try {
            observer.setTarget(player);
            helper.assertTrue(goal.canUse(), "The visible fixture player should be recorded as an entity threat");
            helper.assertTrue(SoundAttractLOSIntegration.canDetect(observer, player),
                    "The fixture player should be detectable before the wall is added");
            observer.setTarget(null);
            BlockPos wall = helper.absolutePos(new BlockPos(5, 2, 3));
            helper.getLevel().setBlock(wall, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
            helper.getLevel().setBlock(wall.above(), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
            Vec3 scentPosition = Vec3.atBottomCenterOf(playerPosition);
            long timestamp = helper.getLevel().getGameTime();
            Object manager = ((Optional<?>) Class.forName(SOUND_ATTRACT + "scents.ScentManager")
                    .getMethod("get", Level.class).invoke(null, helper.getLevel())).orElseThrow();
            Class<?> nodeType = Class.forName(SOUND_ATTRACT + "scents.ScentNode");
            Class<?> sourceType = Class.forName(SOUND_ATTRACT + "scents.ScentSourceType");
            Object windSource = sourceType.getField("PLAYER_WIND").get(null);
            Object node = nodeType.getConstructor(Vec3.class, long.class, float.class, UUID.class, sourceType)
                    .newInstance(scentPosition, timestamp, 0.6F, playerId, windSource);
            Class<?> managerType = manager.getClass();
            var replaceWind = managerType.getMethod("replaceWindNodes", UUID.class, List.class);
            var clearWind = managerType.getMethod("clearWindNodes", UUID.class);
            replaceWind.invoke(manager, playerId, List.of(node));
            ScentAttractIntegration.clearCache();
            helper.startSequence().thenExecuteAfter(12, () -> {
                    observer.tickCount += 3;
                    helper.assertFalse(observer.hasLineOfSight(player), "The wall should occlude the fixture player");
                    ScentAttractIntegration.clearCache();
                    helper.assertFalse(SoundAttractLOSIntegration.canDetect(observer, player),
                            "The occluded fixture player must not be currently detectable");
                    helper.assertTrue(goal.canUse(), "Recent entity memory plus owner scent should remain active through occlusion");
                    var known = threatKeys(goal).stream().filter(key -> key.startsWith("scent-known:" + playerId + ":")).findFirst();
                    helper.assertTrue(known.isPresent(), "The owner's fresh scent should be recognized while entity memory is active");
                    helper.assertFalse(threatVisibility(goal, known.orElse("")),
                            "Owner scent behind a wall must remain non-visible evidence");
            }).thenExecuteAfter(125, () -> {
                    ScentAttractIntegration.clearCache();
                    helper.assertTrue(goal.canUse(), "The fresh trail should remain cautionary after direct entity memory expires");
                    helper.assertFalse(threatKeys(goal).stream().anyMatch(key -> key.equals("entity:" + playerId)
                                    || key.startsWith("scent-known:" + playerId + ":")),
                            "Expired owner memory should remove entity and known-owner threat keys");
                    helper.assertTrue(threatKeys(goal).contains("scent-ambiguous:local"),
                            "The still-fresh scent should become ambiguous after owner threat memory expires");
                    try {
                        clearWind.invoke(manager, playerId);
                    } catch (ReflectiveOperationException error) {
                        helper.fail("Could not clear the owner-scent fixture: " + error);
                    }
                    ScentAttractIntegration.clearCache();
            }).thenSucceed();
        } catch (ReflectiveOperationException error) {
            helper.fail("Could not use the Sound Attract owner-scent fixture API: " + error);
        } finally {
            FearofSoundConfig.SCENT_AWARENESS_ENABLED_CACHE = originalFearScent;
            FearofSoundConfig.SCENT_AWARENESS_RADIUS_CACHE = originalRadius;
            observer.setTarget(null);
        }
    }

    private static List<String> threatKeys(FearGoal goal) {
        try {
            var field = FearGoal.class.getDeclaredField("threats");
            field.setAccessible(true);
            return ((java.util.Map<String, ?>) field.get(goal)).keySet().stream().toList();
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    private static boolean threatVisibility(FearGoal goal, String key) {
        try {
            var field = FearGoal.class.getDeclaredField("threats");
            field.setAccessible(true);
            Object threat = ((java.util.Map<?, ?>) field.get(goal)).get(key);
            if (threat == null) return false;
            var visible = threat.getClass().getDeclaredMethod("visible");
            visible.setAccessible(true);
            return (boolean) visible.invoke(threat);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    private static void quantifiedReusesCachedValue(GameTestHelper helper) {
        helper.assertTrue(QuantifiedCacheCompat.isUsable(), "The loaded Quantified cache bridge should be usable");
        String cacheName = "fear_of_sound_gametest";
        String key = UUID.randomUUID().toString();
        AtomicInteger loads = new AtomicInteger();
        try {
            var cacheRequest = Class.forName(QUANTIFIED_API).getMethod("cache", String.class, String.class)
                    .invoke(null, FearofSoundMod.MOD_ID, cacheName);
            var remove = cacheRequest.getClass().getMethod("remove", String.class);
            try {
                String first = QuantifiedCacheCompat.getCached(cacheName, key, () -> "value " + loads.incrementAndGet(),
                        Duration.ofSeconds(30), 16, false);
                String second = QuantifiedCacheCompat.getCached(cacheName, key, () -> "value " + loads.incrementAndGet(),
                        Duration.ofSeconds(30), 16, false);
                helper.assertValueEqual(first, "value 1", "The first read should load and store a value");
                helper.assertValueEqual(second, first, "The second read should reuse the Quantified value");
                helper.assertValueEqual(loads.get(), 1, "Only the cache miss should call the loader");
            } finally {
                remove.invoke(cacheRequest, key);
            }
        } catch (ReflectiveOperationException error) {
            helper.fail("Could not use the Quantified cache fixture API: " + error);
        }
        helper.succeed();
    }

    private static <T extends Mob> T createMob(GameTestHelper helper, EntityType<T> type, BlockPos pos) {
        T mob = Objects.requireNonNull(type.create(helper.getLevel()), "Could not create fixture mob " + type);
        Vec3 center = Vec3.atBottomCenterOf(helper.absolutePos(pos));
        mob.moveTo(center.x, center.y, center.z);
        return mob;
    }
}
