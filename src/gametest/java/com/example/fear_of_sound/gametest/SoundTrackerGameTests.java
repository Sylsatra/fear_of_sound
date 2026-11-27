package com.example.fear_of_sound.gametest;

import com.example.fear_of_sound.FearofSoundMod;
import com.example.fear_of_sound.SoundTracker;
import com.example.fear_of_sound.config.FearofSoundConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

@GameTestHolder(FearofSoundMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SoundTrackerGameTests {
    private SoundTrackerGameTests() {
    }

    @GameTest(template = "empty", batch = "fear_of_sound_tracker_spatial", timeoutTicks = 40)
    public static void spatialRangeDimensionAndRanking(GameTestHelper helper) {
        SoundTracker.clearTransientState();
        try {
            clearLane(helper, 7);
            var level = helper.getLevel();
            String dimension = level.dimension().location().toString();
            BlockPos listener = helper.absolutePos(new BlockPos(7, 1, 7));
            BlockPos nearby = helper.absolutePos(new BlockPos(7, 1, 5));
            BlockPos distant = helper.absolutePos(new BlockPos(7, 1, 11));
            BlockPos outside = helper.absolutePos(new BlockPos(7, 1, 10));
            BlockPos closest = helper.absolutePos(new BlockPos(7, 1, 8));

            SoundTracker.addSound(SoundEvents.BELL_BLOCK, nearby, dimension, 2.0, 2.0, 20);
            helper.assertTrue(SoundTracker.findNearestSound(level, listener) != null,
                    "The tracker should include the range boundary");
            helper.assertTrue(SoundTracker.findNearestSound(level, outside) == null,
                    "The tracker should reject positions beyond range");

            SoundTracker.addSound(SoundEvents.BELL_BLOCK, listener, "fear_of_sound:other_dimension", 10.0, 100.0, 20);
            var local = SoundTracker.findNearestSound(level, listener);
            helper.assertTrue(local != null && local.pos.equals(nearby) && local.dimensionKey.equals(dimension),
                    "A louder sound at the listener's coordinates should be ignored in a different dimension");

            SoundTracker.addSound(SoundEvents.ANVIL_LAND, distant, dimension, 4.0, 5.0, 20);
            var louder = SoundTracker.findNearestSound(level, listener);
            helper.assertTrue(louder != null && louder.pos.equals(distant),
                    "The higher weight should beat a closer sound");

            SoundTracker.addSound(SoundEvents.ANVIL_USE, closest, dimension, 2.0, 5.0, 20);
            var nearerTie = SoundTracker.findNearestSound(level, listener);
            helper.assertTrue(nearerTie != null && nearerTie.pos.equals(closest),
                    "The closest sound should break a tie in weight");
        } finally {
            SoundTracker.clearTransientState();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "fear_of_sound_tracker_lifecycle", timeoutTicks = 40)
    public static void mergeExpiryAndCapacity(GameTestHelper helper) {
        int oldMergeRadius = FearofSoundConfig.MERGE_RADIUS_BLOCKS_CACHE;
        int oldCapacity = FearofSoundConfig.MAX_SOUNDS_TRACKED_CACHE;
        SoundTracker.clearTransientState();
        try {
            FearofSoundConfig.MERGE_RADIUS_BLOCKS_CACHE = 2;
            FearofSoundConfig.MAX_SOUNDS_TRACKED_CACHE = 64;
            clearLane(helper, 2);
            var level = helper.getLevel();
            String dimension = level.dimension().location().toString();
            BlockPos original = helper.absolutePos(new BlockPos(2, 1, 8));
            BlockPos duplicate = helper.absolutePos(new BlockPos(2, 1, 10));
            BlockPos distinct = helper.absolutePos(new BlockPos(2, 1, 11));

            SoundTracker.addSound(SoundEvents.BELL_BLOCK, original, dimension, 0.5, 2.0, 3);
            SoundTracker.tick();
            var record = SoundTracker.findNearestSound(level, original);
            helper.assertTrue(record != null && record.ticksRemaining == 2,
                    "An active sound should lose exactly one tick of life per tracker tick");
            SoundTracker.addSound(SoundEvents.BELL_BLOCK, duplicate, dimension, 1.0, 10.0, 5);
            SoundTracker.addSound(SoundEvents.BELL_BLOCK, duplicate, dimension, 1.0, 10.0, 1);
            helper.assertTrue(SoundTracker.findNearestSound(level, original) == record
                            && record.ticksRemaining == 5 && record.range == 0.5 && record.weight == 2.0
                            && SoundTracker.findNearestSound(level, duplicate) == null,
                    "A duplicate should extend the original lifetime without shortening or replacing the sound");

            SoundTracker.addSound(SoundEvents.BELL_BLOCK, distinct, dimension, 0.5, 3.0, 2);
            var independent = SoundTracker.findNearestSound(level, distinct);
            helper.assertTrue(independent != null && independent != record && independent.pos.equals(distinct),
                    "The same sound outside the merge radius should be a separate record");
            for (int i = 0; i < 4; i++) {
                SoundTracker.tick();
            }
            helper.assertTrue(SoundTracker.findNearestSound(level, distinct) == null
                            && SoundTracker.findNearestSound(level, original) == record && record.ticksRemaining == 1,
                    "Each sound should reach expiry on its own lifetime");
            SoundTracker.tick();
            helper.assertTrue(SoundTracker.findNearestSound(level, original) == null,
                    "An expired sound should no longer be indexed");

            SoundTracker.clearTransientState();
            FearofSoundConfig.MERGE_RADIUS_BLOCKS_CACHE = 0;
            for (int i = 0; i < 65; i++) {
                helper.setBlock(new BlockPos(i % 16, 1, i / 16), Blocks.AIR);
            }
            BlockPos weakest = helper.absolutePos(new BlockPos(0, 1, 0));
            BlockPos retained = helper.absolutePos(new BlockPos(1, 1, 0));
            BlockPos overflow = helper.absolutePos(new BlockPos(0, 1, 4));
            SoundTracker.addSound(SoundEvents.BELL_BLOCK, weakest, dimension, 0.5, 1.0, 20);
            for (int i = 1; i < 64; i++) {
                BlockPos pos = helper.absolutePos(new BlockPos(i % 16, 1, i / 16));
                SoundTracker.addSound(SoundEvents.BELL_BLOCK, pos, dimension, 0.5, 5.0, 20);
            }
            helper.assertTrue(SoundTracker.findNearestSound(level, weakest) != null,
                    "A sound should remain indexed when tracker capacity is reached exactly");
            SoundTracker.addSound(SoundEvents.BELL_BLOCK, overflow, dimension, 0.5, 10.0, 20);
            helper.assertTrue(SoundTracker.findNearestSound(level, weakest) == null
                            && SoundTracker.findNearestSound(level, retained) != null
                            && SoundTracker.findNearestSound(level, overflow) != null,
                    "Exceeding capacity should evict the weakest record and retain the stronger sounds");
        } finally {
            FearofSoundConfig.MERGE_RADIUS_BLOCKS_CACHE = oldMergeRadius;
            FearofSoundConfig.MAX_SOUNDS_TRACKED_CACHE = oldCapacity;
            SoundTracker.clearTransientState();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "fear_of_sound_tracker_muffling", timeoutTicks = 40)
    public static void woolAndSolidBlockMuffling(GameTestHelper helper) {
        int oldWoolRange = FearofSoundConfig.WOOL_BLOCK_RANGE_REDUCTION_CACHE;
        double oldWoolWeight = FearofSoundConfig.WOOL_BLOCK_WEIGHT_REDUCTION_CACHE;
        int oldSolidRange = FearofSoundConfig.SOLID_BLOCK_RANGE_REDUCTION_CACHE;
        double oldSolidWeight = FearofSoundConfig.SOLID_BLOCK_WEIGHT_REDUCTION_CACHE;
        var oldCustomWool = FearofSoundConfig.CUSTOM_WOOL_BLOCKS_CACHE;
        var oldCustomSolid = FearofSoundConfig.CUSTOM_SOLID_BLOCKS_CACHE;
        var oldCustomThin = FearofSoundConfig.CUSTOM_THIN_BLOCKS_CACHE;
        var oldCustomNonSolid = FearofSoundConfig.CUSTOM_NON_SOLID_BLOCKS_CACHE;
        SoundTracker.clearTransientState();
        try {
            FearofSoundConfig.WOOL_BLOCK_RANGE_REDUCTION_CACHE = 16;
            FearofSoundConfig.WOOL_BLOCK_WEIGHT_REDUCTION_CACHE = 3.0;
            FearofSoundConfig.SOLID_BLOCK_RANGE_REDUCTION_CACHE = 12;
            FearofSoundConfig.SOLID_BLOCK_WEIGHT_REDUCTION_CACHE = 2.0;
            FearofSoundConfig.CUSTOM_WOOL_BLOCKS_CACHE = List.of();
            FearofSoundConfig.CUSTOM_SOLID_BLOCKS_CACHE = List.of();
            FearofSoundConfig.CUSTOM_THIN_BLOCKS_CACHE = List.of();
            FearofSoundConfig.CUSTOM_NON_SOLID_BLOCKS_CACHE = List.of();

            assertMufflingLane(helper, 2, Blocks.AIR, 20.0, 8.0, true);
            assertMufflingLane(helper, 6, Blocks.WHITE_WOOL, 4.0, 5.0, false);
            assertMufflingLane(helper, 10, Blocks.STONE, 8.0, 6.0, true);
        } finally {
            FearofSoundConfig.WOOL_BLOCK_RANGE_REDUCTION_CACHE = oldWoolRange;
            FearofSoundConfig.WOOL_BLOCK_WEIGHT_REDUCTION_CACHE = oldWoolWeight;
            FearofSoundConfig.SOLID_BLOCK_RANGE_REDUCTION_CACHE = oldSolidRange;
            FearofSoundConfig.SOLID_BLOCK_WEIGHT_REDUCTION_CACHE = oldSolidWeight;
            FearofSoundConfig.CUSTOM_WOOL_BLOCKS_CACHE = oldCustomWool;
            FearofSoundConfig.CUSTOM_SOLID_BLOCKS_CACHE = oldCustomSolid;
            FearofSoundConfig.CUSTOM_THIN_BLOCKS_CACHE = oldCustomThin;
            FearofSoundConfig.CUSTOM_NON_SOLID_BLOCKS_CACHE = oldCustomNonSolid;
            SoundTracker.clearTransientState();
        }
        helper.succeed();
    }

    private static void clearLane(GameTestHelper helper, int x) {
        for (int z = 0; z < 16; z++) {
            helper.setBlock(new BlockPos(x, 1, z), Blocks.AIR);
        }
    }

    private static void assertMufflingLane(GameTestHelper helper, int x, Block obstacle,
                                           double expectedRange, double expectedWeight, boolean audible) {
        SoundTracker.clearTransientState();
        clearLane(helper, x);
        helper.setBlock(new BlockPos(x, 1, 5), obstacle);
        var level = helper.getLevel();
        String dimension = level.dimension().location().toString();
        BlockPos source = helper.absolutePos(new BlockPos(x, 1, 2));
        BlockPos listener = helper.absolutePos(new BlockPos(x, 1, 8));
        var sound = SoundEvents.BELL_BLOCK;
        double[] result = SoundTracker.applyBlockMuffling(level, source, listener, 20.0, 8.0,
                sound.getLocation().toString());
        helper.assertTrue(result[0] == expectedRange && result[1] == expectedWeight,
                "The ray through " + obstacle + " should give range " + expectedRange + " and weight " + expectedWeight
                        + " but gave " + result[0] + " and " + result[1]);
        SoundTracker.addSound(sound, source, dimension, 20.0, 8.0, 20);
        helper.assertTrue((SoundTracker.findNearestSound(level, listener) != null) == audible,
                "Tracker selection should use the muffled range through " + obstacle);
    }
}
