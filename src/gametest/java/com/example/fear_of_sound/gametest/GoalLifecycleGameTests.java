package com.example.fear_of_sound.gametest;

import com.example.fear_of_sound.FearofSoundMod;
import com.example.fear_of_sound.ai.FearGoal;
import com.example.fear_of_sound.ai.FearSignals;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(FearofSoundMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class GoalLifecycleGameTests {
    private GoalLifecycleGameTests() {
    }

    @GameTest(batch = "fear_of_sound_goal_reconciliation", template = "empty", timeoutTicks = 80)
    public static void loadedMobReconcilesBypassAndCleansUpOnLeave(GameTestHelper helper) {
        helper.setBlock(new BlockPos(8, 0, 8), Blocks.STONE);
        PathfinderMob goat = helper.spawn(EntityType.GOAT, new BlockPos(8, 1, 8));
        helper.assertTrue(goalCount(goat) == 1, "The goat should receive one FearGoal on join");
        goat.setCustomName(Component.literal("Pet"));

        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(goalCount(goat) == 0,
                        "Server reconciliation should remove FearGoal from a newly bypassed goat"))
                .thenExecute(() -> goat.setCustomName(null))
                .thenWaitUntil(() -> helper.assertTrue(goalCount(goat) == 1,
                        "Server reconciliation should restore one FearGoal when the bypass no longer matches"))
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(goalCount(goat) == 1, "Further ticks should not duplicate FearGoal");
                    long now = helper.getLevel().getGameTime();
                    FearSignals.trigger(goat, goat.blockPosition(), 8, now);
                    goat.discard();
                    helper.assertTrue(goalCount(goat) == 0, "Entity removal should detach FearGoal");
                    helper.assertTrue(FearSignals.consume(goat, now) == null,
                            "Entity removal should clear the goat's pending fear signal");
                })
                .thenSucceed();
    }

    @GameTest(batch = "fear_of_sound_cover_episode", template = "empty", timeoutTicks = 235)
    public static void cowSeeksConcealmentFreezesAndRecovers(GameTestHelper helper) {
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
            }
            if (x != 8) {
                for (int y = 1; y <= 3; y++) {
                    helper.setBlock(new BlockPos(x, y, 4), Blocks.STONE);
                }
            }
        }

        PathfinderMob cow = helper.spawn(EntityType.COW, new BlockPos(8, 1, 8));
        Vec3 start = cow.position();
        BlockPos threat = helper.absolutePos(new BlockPos(8, 1, 3));
        helper.assertTrue(goalCount(cow) == 1, "The cow should receive one FearGoal on join");
        helper.assertTrue(!isConcealed(cow, threat), "The cow should start exposed through the gap in the wall");

        final int lastSignalTick = 100;
        for (int tick = 1; tick <= lastSignalTick; tick++) {
            helper.runAtTickTime(tick, () -> FearSignals.trigger(cow, threat, 16, helper.getLevel().getGameTime()));
        }

        helper.startSequence()
                .thenWaitUntil(() -> {
                    helper.assertTrue(isFearGoalRunning(cow), "The goal selector should start the cow's fear episode");
                    helper.assertTrue(start.distanceToSqr(cow.position()) > 4.0,
                            "The cow should travel away from its exposed starting position");
                    helper.assertTrue(isConcealed(cow, threat) && isStill(cow),
                            "The cow should stop where the wall conceals it from the threat");
                })
                .thenExecuteFor(10, () -> helper.assertTrue(isFearGoalRunning(cow)
                                && isConcealed(cow, threat) && isStill(cow),
                        "The cow should stay concealed with navigation stopped while the threat persists"))
                .thenWaitUntil(() -> helper.assertTrue(helper.getTick() >= lastSignalTick,
                        "The threat should remain active through the concealment phase"))
                .thenExecute(() -> helper.assertTrue(isFearGoalRunning(cow) && isConcealed(cow, threat),
                        "The cow should still be hiding before the last fear signal expires"))
                .thenWaitUntil(() -> helper.assertTrue(!isFearGoalRunning(cow),
                        "The cow's fear episode should end after the final fear signal expires"))
                .thenSucceed();
    }

    private static long goalCount(PathfinderMob mob) {
        return mob.goalSelector.getAvailableGoals().stream()
                .map(WrappedGoal::getGoal)
                .filter(FearGoal.class::isInstance)
                .count();
    }

    private static boolean isFearGoalRunning(PathfinderMob mob) {
        return mob.goalSelector.getAvailableGoals().stream()
                .anyMatch(goal -> goal.isRunning() && goal.getGoal() instanceof FearGoal);
    }

    private static boolean isStill(PathfinderMob mob) {
        return mob.getNavigation().isDone() && mob.getDeltaMovement().horizontalDistanceSqr() < 0.0004;
    }

    private static boolean isConcealed(PathfinderMob mob, BlockPos threat) {
        Vec3 start = mob.position().add(0.0, mob.getEyeHeight() * 0.8, 0.0);
        Vec3 end = Vec3.atCenterOf(threat).add(0.0, 0.9, 0.0);
        return mob.level().clip(new ClipContext(start, end, ClipContext.Block.VISUAL,
                ClipContext.Fluid.NONE, mob)).getType() == HitResult.Type.BLOCK;
    }
}
