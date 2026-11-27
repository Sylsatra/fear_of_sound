package com.example.fear_of_sound.gametest;

import com.example.fear_of_sound.FearofSoundMod;
import com.example.fear_of_sound.ai.FearSignals;
import com.example.fear_of_sound.config.AdvancedFearOverrideRegistry;
import com.example.fear_of_sound.config.FearofSoundConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Objects;

@GameTestHolder(FearofSoundMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ConfigAndSignalsGameTests {
    private ConfigAndSignalsGameTests() {
    }

    @GameTest(batch = "fear_of_sound_static_override", template = "empty")
    public static void staticOverrideMatchesEntityAndSound(GameTestHelper helper) {
        var originalRules = List.copyOf(FearofSoundConfig.COMMON.fearofsoundadvance.get());
        var cow = createMob(EntityType.COW, helper);
        var goat = createMob(EntityType.GOAT, helper);
        var bell = SoundEvents.BELL_BLOCK.getLocation();
        var cowAmbient = SoundEvents.COW_AMBIENT.getLocation();

        try {
            AdvancedFearOverrideRegistry.rebuild(List.of("bell_fear;minecraft:cow;-;minecraft:block.bell.use"));
            helper.assertTrue(AdvancedFearOverrideRegistry.hasAnyRuleFor(EntityType.COW),
                    "The configured entity should have an override");
            helper.assertFalse(AdvancedFearOverrideRegistry.hasAnyRuleFor(EntityType.GOAT),
                    "Another entity type should have no override");
            helper.assertTrue(AdvancedFearOverrideRegistry.shouldFear(cow, bell),
                    "The configured entity and sound should match");
            helper.assertFalse(AdvancedFearOverrideRegistry.shouldFear(cow, cowAmbient),
                    "A different sound should fail the cow override");
            helper.assertTrue(AdvancedFearOverrideRegistry.shouldFear(goat, cowAmbient),
                    "An entity without overrides should retain default sound behavior");
        } finally {
            AdvancedFearOverrideRegistry.rebuild(originalRules);
        }
        helper.succeed();
    }

    @GameTest(batch = "fear_of_sound_dynamic_override", template = "empty")
    public static void dynamicOverrideReevaluatesHealth(GameTestHelper helper) {
        var originalRules = List.copyOf(FearofSoundConfig.COMMON.fearofsoundadvance.get());
        var cow = createMob(EntityType.COW, helper);
        var bell = SoundEvents.BELL_BLOCK.getLocation();
        float maxHealth = cow.getMaxHealth();

        try {
            AdvancedFearOverrideRegistry.rebuild(List.of("injured_cow;minecraft:cow;health_pct<0.5;minecraft:block.bell.use"));
            cow.setHealth(maxHealth * 0.5F);
            helper.assertFalse(AdvancedFearOverrideRegistry.shouldFear(cow, bell),
                    "Health at the strict threshold should not match");
            cow.setHealth(maxHealth * 0.25F);
            helper.assertTrue(AdvancedFearOverrideRegistry.shouldFear(cow, bell),
                    "The same cow should match below the threshold");
            helper.assertFalse(AdvancedFearOverrideRegistry.shouldFear(cow, SoundEvents.COW_AMBIENT.getLocation()),
                    "Low health should still require the configured sound");
            cow.setHealth(maxHealth);
            helper.assertFalse(AdvancedFearOverrideRegistry.shouldFear(cow, bell),
                    "Healing should make the same override stop matching");
        } finally {
            AdvancedFearOverrideRegistry.rebuild(originalRules);
        }
        helper.succeed();
    }

    @GameTest(batch = "fear_of_sound_signal_lifetime", template = "empty")
    public static void fearSignalValidationExpiryAndConsumption(GameTestHelper helper) {
        var cow = createMob(EntityType.COW, helper);
        var goat = createMob(EntityType.GOAT, helper);
        BlockPos position = helper.absolutePos(new BlockPos(1, 1, 1));
        long now = helper.getLevel().getGameTime();

        try {
            FearSignals.trigger(null, position, 8, now);
            FearSignals.trigger(cow, null, 8, now);
            FearSignals.trigger(cow, position, 0, now);
            FearSignals.trigger(cow, position, -1, now);
            helper.assertTrue(FearSignals.consume(null, now) == null, "A null mob has no signal");
            helper.assertTrue(FearSignals.consume(cow, now) == null, "Invalid signals should be ignored");

            BlockPos.MutableBlockPos mutablePosition = position.mutable();
            FearSignals.trigger(cow, mutablePosition, 8, now);
            mutablePosition.set(position.offset(1, 0, 0));
            helper.assertTrue(FearSignals.consume(goat, now) == null, "A different mob should not receive the signal");
            FearSignals.Trigger signal = FearSignals.consume(cow, now + 9);
            helper.assertTrue(signal != null, "A valid signal should be available before its deadline");
            helper.assertTrue(position.equals(signal.pos) && signal.range == 8 && signal.expiresAtTick == now + 10,
                    "A signal should preserve a copy of the position, range, and deadline");
            helper.assertTrue(FearSignals.consume(cow, now + 9) == null, "A delivered signal should be consumed once");

            FearSignals.trigger(cow, position, 8, now);
            helper.assertTrue(FearSignals.consume(cow, now + 10) == null, "The expiry tick should reject the signal");
            helper.assertTrue(FearSignals.consume(cow, now + 9) == null, "An expired signal should be removed");
        } finally {
            FearSignals.clear(cow);
            FearSignals.clear(goat);
        }
        helper.succeed();
    }

    private static <T extends PathfinderMob> T createMob(EntityType<T> type, GameTestHelper helper) {
        return Objects.requireNonNull(type.create(helper.getLevel()), "Could not create fixture mob " + type);
    }
}
