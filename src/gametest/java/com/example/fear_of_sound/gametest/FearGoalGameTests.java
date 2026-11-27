package com.example.fear_of_sound.gametest;

import com.example.fear_of_sound.FearofSoundMod;
import com.example.fear_of_sound.SoundTracker;
import com.example.fear_of_sound.ai.FearGoal;
import com.example.fear_of_sound.ai.FearSignals;
import com.example.fear_of_sound.config.FearofSoundConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.animal.goat.Goat;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(FearofSoundMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FearGoalGameTests {
    private FearGoalGameTests() {
    }

    @GameTest(batch = "fear_of_sound_legacy_episode", template = "empty", timeoutTicks = 80)
    public static void legacyProfileFaintsAndRecoversThroughGoalSelector(GameTestHelper helper) {
        SoundTracker.clearTransientState();
        FearSignals.clear();
        fillFloor(helper);
        Goat goat = helper.spawn(EntityType.GOAT, new BlockPos(8, 1, 8));
        helper.assertTrue(fearGoal(goat) != null,
                "The configured legacy mob should receive its FearGoal on join");
        FearSignals.trigger(goat, helper.absolutePos(new BlockPos(3, 1, 8)), 8,
                helper.getLevel().getGameTime());

        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(goat.getPose() == Pose.SWIMMING,
                        "The scheduled FearGoal should enter the legacy faint pose"))
                .thenWaitUntil(() -> helper.assertTrue(goat.getPose() == Pose.STANDING,
                        "The scheduled FearGoal should restore the pose after its threat expires"))
                .thenExecute(() -> {
                    SoundTracker.clearTransientState();
                    FearSignals.clear();
                })
                .thenSucceed();
    }

    @GameTest(batch = "fear_of_sound_custom_name_bypass", template = "empty")
    public static void customNameBypassPreventsGoalInjection(GameTestHelper helper) {
        Goat goat = EntityType.GOAT.create(helper.getLevel());
        helper.assertTrue(goat != null, "A goat fixture should be created");
        goat.setCustomName(Component.literal("Pet"));
        spawnAt(goat, helper.absolutePos(new BlockPos(5, 1, 5)));
        helper.assertTrue(fearGoal(goat) == null,
                "An entity matching the default custom-name bypass should not receive FearGoal");
        helper.succeed();
    }

    @GameTest(batch = "fear_of_sound_silent_nbt_bypass", template = "empty")
    public static void silentNbtBypassPreventsGoalInjection(GameTestHelper helper) {
        Goat goat = EntityType.GOAT.create(helper.getLevel());
        helper.assertTrue(goat != null, "A goat fixture should be created");
        goat.setSilent(true);
        spawnAt(goat, helper.absolutePos(new BlockPos(5, 1, 5)));
        helper.assertTrue(fearGoal(goat) == null,
                "An entity matching the default Silent NBT bypass should not receive FearGoal");
        helper.succeed();
    }

    @GameTest(batch = "fear_of_sound_hide_config", template = "empty")
    public static void hideAndFreezeConfigGatesNonLegacyFear(GameTestHelper helper) {
        boolean oldEnabled = FearofSoundConfig.ENABLE_HIDE_AND_FREEZE_CACHE;
        FearSignals.clear();
        try {
            PathfinderMob cow = helper.spawn(EntityType.COW, new BlockPos(8, 1, 8));
            FearGoal goal = fearGoal(cow);
            helper.assertTrue(goal != null, "An affected cow should receive FearGoal");
            FearofSoundConfig.ENABLE_HIDE_AND_FREEZE_CACHE = false;
            FearSignals.trigger(cow, helper.absolutePos(new BlockPos(3, 1, 8)), 8,
                    helper.getLevel().getGameTime());
            helper.assertTrue(!goal.canUse(),
                    "Disabling hide-and-freeze should prevent non-legacy mobs from starting this goal");
        } finally {
            FearofSoundConfig.ENABLE_HIDE_AND_FREEZE_CACHE = oldEnabled;
            FearSignals.clear();
        }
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

    private static void fillFloor(GameTestHelper helper) {
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
            }
        }
    }

    private static void spawnAt(PathfinderMob mob, BlockPos pos) {
        mob.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0.0F, 0.0F);
        mob.level().addFreshEntity(mob);
    }
}
