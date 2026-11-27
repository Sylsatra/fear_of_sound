package com.example.fear_of_sound.gametest;

import com.example.fear_of_sound.FearofSoundMod;
import com.example.fear_of_sound.SoundTracker;
import com.example.fear_of_sound.SoundSystemFacade;
import com.example.fear_of_sound.ai.FearGoal;
import com.example.fear_of_sound.ai.FearSignals;
import com.example.fear_of_sound.config.FearofSoundConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.animal.goat.Goat;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(FearofSoundMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FearOfSoundGameTests {
    private FearOfSoundGameTests() {
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void soundFearCoreLoop(GameTestHelper helper) {
        SoundTracker.clearTransientState();
        FearSignals.clear();

        var level = helper.getLevel();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
            }
        }
        BlockPos soundPos = helper.absolutePos(new BlockPos(1, 1, 1));
        BlockPos nearbyPos = helper.absolutePos(new BlockPos(6, 1, 1));
        String dimension = level.dimension().location().toString();
        SoundTracker.addSound(SoundEvents.BELL_BLOCK, soundPos, dimension, 8.0, 3.0, 10);

        SoundTracker.SoundRecord nearby = SoundTracker.findNearestSound(level, nearbyPos);
        helper.assertTrue(nearby != null && nearby.sound == SoundEvents.BELL_BLOCK,
                "A tracked sound inside its range should be returned");
        helper.assertTrue(SoundTracker.findNearestSound(level, soundPos.offset(9, 0, 0)) == null,
                "A tracked sound outside its range should be ignored");

        SoundTracker.clearTransientState();
        SoundTracker.addSound(SoundEvents.BELL_BLOCK, soundPos, dimension, 8.0, 3.0, 1);
        SoundTracker.tick();
        helper.assertTrue(SoundTracker.findNearestSound(level, nearbyPos) == null,
                "A sound should expire when its lifetime elapses");

        Goat goat = helper.spawn(EntityType.GOAT, new BlockPos(8, 1, 1));
        FearGoal goatFearGoal = fearGoal(goat);
        helper.assertTrue(goatFearGoal != null, "Configured legacy-profile mobs should receive a FearGoal");
        helper.assertTrue(FearofSoundConfig.PLAY_DEAD_ENTITIES_CACHE.contains("minecraft:goat"),
                "The default legacy profile should be loaded for goats");
        SoundTracker.addSound(SoundEvents.BELL_BLOCK, soundPos, dimension, 12.0, 3.0, 20);
        helper.assertTrue(SoundTracker.findNearestSound(goat.level(), goat.blockPosition()) != null,
                "The goat's position should be inside the tracked sound radius");
        helper.assertTrue(SoundSystemFacade.findNearestSoundFor(goat) != null,
                "The sound facade should expose the nearby tracked sound");
        helper.assertTrue(goatFearGoal.canUse(), "A nearby sound should activate the goat's FearGoal");
        goatFearGoal.start();
        helper.assertTrue(goat.getPose() == Pose.SWIMMING,
                "The legacy profile should enter its play-dead pose while threatened");
        goatFearGoal.stop();
        helper.assertTrue(goat.getPose() == Pose.STANDING,
                "Stopping the FearGoal should restore the mob's previous pose");

        PathfinderMob mob = helper.spawn(EntityType.COW, new BlockPos(10, 1, 1));
        FearGoal signalGoal = fearGoal(mob);
        helper.assertTrue(signalGoal != null, "Configured affected mobs should receive a FearGoal");
        FearSignals.trigger(mob, soundPos, 8, level.getGameTime());
        helper.assertTrue(signalGoal.canUse(), "A short-lived fear signal should activate the FearGoal");

        SoundTracker.clearTransientState();
        FearSignals.clear();
        helper.succeed();
    }

    private static FearGoal fearGoal(PathfinderMob mob) {
        return mob.goalSelector.getAvailableGoals().stream()
                .map(wrapped -> wrapped.getGoal())
                .filter(FearGoal.class::isInstance)
                .map(FearGoal.class::cast)
                .findFirst()
                .orElse(null);
    }
}
