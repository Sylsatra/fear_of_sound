package com.example.fear_of_sound.config;

import com.example.fear_of_sound.FearofSoundMod;
import com.example.fear_of_sound.quantified.QuantifiedCacheCompat;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.core.registries.BuiltInRegistries;

import javax.annotation.Nullable;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;

public final class AdvancedFearOverrideRegistry {
    private AdvancedFearOverrideRegistry() {}

    private record Snapshot(Map<EntityType<?>, List<AdvancedFearOverride>> byType,
                            List<AdvancedFearOverride> wildcard, boolean hasDynamicConditions, long generation) {
    }

    private static final AtomicLong NEXT_GENERATION = new AtomicLong();
    private static volatile Snapshot CURRENT = new Snapshot(Map.of(), List.of(), false, 0L);

    public static void clear() {
        CURRENT = new Snapshot(Map.of(), List.of(), false, NEXT_GENERATION.incrementAndGet());
    }

    public static void rebuild(List<? extends String> raw) {
        Map<EntityType<?>, List<AdvancedFearOverride>> byType = new HashMap<>();
        List<AdvancedFearOverride> wildcard = new ArrayList<>();
        boolean hasDynamicConditions = false;

        int ok = 0, bad = 0;
        for (String line : raw == null ? List.<String>of() : raw) {
            if (line == null) continue;
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;
            try {
                AdvancedFearOverride rule = parseLine(trimmed);
                if (rule == null) { bad++; continue; }
                if ((rule.nbtMatchers != null && !rule.nbtMatchers.isEmpty()) || (rule.predicates != null && !rule.predicates.isEmpty())) {
                    hasDynamicConditions = true;
                }
                if (rule.entityWildcard) {
                    wildcard.add(rule);
                } else {
                    for (EntityType<?> et : rule.entityTypes) {
                        byType.computeIfAbsent(et, k -> new ArrayList<>()).add(rule);
                    }
                }
                ok++;
            } catch (Exception e) {
                bad++;
                FearofSoundMod.LOGGER.warn("[AdvancedFear] Failed to parse '{}': {}", trimmed, e.toString());
            }
        }
        if (ok > 0 || bad > 0) {
            FearofSoundMod.LOGGER.info("[AdvancedFear] Loaded {} advanced overrides ({} malformed).", ok, bad);
        }
        Map<EntityType<?>, List<AdvancedFearOverride>> immutableByType = new HashMap<>();
        byType.forEach((type, rules) -> immutableByType.put(type, List.copyOf(rules)));
        CURRENT = new Snapshot(Map.copyOf(immutableByType), List.copyOf(wildcard), hasDynamicConditions,
                NEXT_GENERATION.incrementAndGet());
    }

    @Nullable
    private static AdvancedFearOverride parseLine(String line) {
        String[] parts = line.split(";", 4);
        if (parts.length != 4) {
            FearofSoundMod.LOGGER.warn("[AdvancedFear] Malformed entry (need 4 ';' sections): {}", line);
            return null;
        }
        String name = parts[0].trim();
        String entitiesPart = parts[1].trim();
        String conditionsPart = parts[2].trim();
        String soundsPart = parts[3].trim();

        boolean entityWildcard = entitiesPart.equals("*");
        Set<EntityType<?>> entityTypes = new HashSet<>();
        if (!entityWildcard) {
            List<String> tokens = TopLevelCommaSplitter.split(entitiesPart);
            for (String t : tokens) {
                ResourceLocation rl = ResourceLocation.tryParse(t.trim());
                if (rl == null) { FearofSoundMod.LOGGER.warn("[AdvancedFear] Invalid entity id '{}' in '{}'.", t, line); continue; }
                EntityType<?> et = BuiltInRegistries.ENTITY_TYPE.getOptional(rl).orElse(null);
                if (et == null) { FearofSoundMod.LOGGER.warn("[AdvancedFear] Unknown entity '{}' in '{}'.", rl, line); continue; }
                entityTypes.add(et);
            }
            if (entityTypes.isEmpty()) {
                FearofSoundMod.LOGGER.warn("[AdvancedFear] No valid entities; rule will be ignored: {}", line);
                return null;
            }
        }

        List<CompoundTag> nbtMatchers = new ArrayList<>();
        List<Predicate<Mob>> predicates = new ArrayList<>();
        if (!conditionsPart.isEmpty() && !conditionsPart.equals("-")) {
            List<String> tokens = TopLevelCommaSplitter.split(conditionsPart);
            for (String token : tokens) {
                String t = token.trim();
                Predicate<Mob> pred = parseComparatorPredicate(t);
                if (pred != null) { predicates.add(pred); continue; }
                try {
                    CompoundTag tag = TagParser.parseTag(t);
                    nbtMatchers.add(tag);
                } catch (Exception e) {
                    FearofSoundMod.LOGGER.warn("[AdvancedFear] Bad condition token '{}' in '{}': {}", t, line, e.getMessage());
                }
            }
        }

        boolean soundWildcard = soundsPart.equals("*");
        Set<ResourceLocation> soundIds = new HashSet<>();
        if (!soundWildcard) {
            List<String> tokens = TopLevelCommaSplitter.split(soundsPart);
            for (String t : tokens) {
                ResourceLocation rl = ResourceLocation.tryParse(t.trim());
                if (rl == null) { FearofSoundMod.LOGGER.warn("[AdvancedFear] Invalid sound id '{}' in '{}'.", t, line); continue; }
                soundIds.add(rl);
            }
            if (soundIds.isEmpty()) {
                FearofSoundMod.LOGGER.warn("[AdvancedFear] No valid sounds; rule will be ignored: {}", line);
                return null;
            }
        }

        return new AdvancedFearOverride(name, entityTypes, entityWildcard, nbtMatchers, predicates, soundIds, soundWildcard);
    }

    private static Predicate<Mob> parseComparatorPredicate(String t) {
        String s = t.replace(" ", "");
        String[] ops = new String[]{"<=",">=","<",">"};
        String key = null; String op = null; String rhs = null;
        for (String candidate : ops) {
            int idx = s.indexOf(candidate);
            if (idx > 0) {
                key = s.substring(0, idx);
                op = candidate;
                rhs = s.substring(idx + candidate.length());
                break;
            }
        }
        if (key == null || op == null || rhs == null) return null;
        try {
            if ("health".equalsIgnoreCase(key)) {
                double val = Double.parseDouble(rhs);
                switch (op) {
                    case "<=": return mob -> mob.getHealth() <= val;
                    case ">=": return mob -> mob.getHealth() >= val;
                    case "<": return mob -> mob.getHealth() < val;
                    case ">": return mob -> mob.getHealth() > val;
                }
            } else if ("health_pct".equalsIgnoreCase(key)) {
                double val = Double.parseDouble(rhs);
                final double valCaptured = val;
                final String opCaptured = op;
                return mob -> {
                    float max = mob.getMaxHealth();
                    if (max <= 0) return false;
                    double pct = mob.getHealth() / max;
                    return switch (opCaptured) {
                        case "<=" -> pct <= valCaptured;
                        case ">=" -> pct >= valCaptured;
                        case "<" -> pct < valCaptured;
                        case ">" -> pct > valCaptured;
                        default -> false;
                    };
                };
            }
        } catch (NumberFormatException ignored) {}
        return null;
    }

    public static boolean shouldFear(Mob mob, @Nullable ResourceLocation soundId) {
        Snapshot snapshot = CURRENT;
        if (!snapshot.hasDynamicConditions() && (!snapshot.byType().isEmpty() || !snapshot.wildcard().isEmpty())) {
            boolean canCache = QuantifiedCacheCompat.isUsable();
            if (canCache) {
                String typeId = String.valueOf(BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()));
                String soundKey = (soundId != null ? soundId.toString() : "*");
                String key = snapshot.generation() + "|" + typeId + "|" + soundKey;
                return QuantifiedCacheCompat.getCached(
                        "fear_of_sound_should_fear",
                        key,
                        () -> shouldFearUncached(mob, soundId, snapshot),
                        Duration.ofSeconds(30),
                        2048L,
                        false
                );
            }
        }
        return shouldFearUncached(mob, soundId, snapshot);
    }

    private static boolean shouldFearUncached(Mob mob, @Nullable ResourceLocation soundId, Snapshot snapshot) {
        if (snapshot.byType().isEmpty() && snapshot.wildcard().isEmpty()) return true;
        List<AdvancedFearOverride> rules = new ArrayList<>(snapshot.wildcard());
        List<AdvancedFearOverride> specific = snapshot.byType().get(mob.getType());
        if (specific != null) rules.addAll(specific);
        if (rules.isEmpty()) return true;

        CompoundTag mobNbt = null;
        for (AdvancedFearOverride r : rules) {
            if (!r.soundWildcard) {
                if (soundId == null || !r.soundIds.contains(soundId)) continue;
            }
            boolean conditionsPass;
            if ((r.nbtMatchers == null || r.nbtMatchers.isEmpty()) && (r.predicates == null || r.predicates.isEmpty())) {
                conditionsPass = true;
            } else {
                boolean any = false;
                if (r.predicates != null) {
                    for (Predicate<Mob> p : r.predicates) { if (p.test(mob)) { any = true; break; } }
                }
                if (!any && r.nbtMatchers != null && !r.nbtMatchers.isEmpty()) {
                    if (mobNbt == null) mobNbt = mob.saveWithoutId(new CompoundTag());
                    for (CompoundTag matcher : r.nbtMatchers) { if (NbtMatchers.partialMatch(mobNbt, matcher)) { any = true; break; } }
                }
                conditionsPass = any;
            }
            if (conditionsPass) return true;
        }
        return false;
    }

    public static boolean hasAnyRuleFor(EntityType<?> type) {
        Snapshot snapshot = CURRENT;
        if (type == null) return !snapshot.wildcard().isEmpty();
        return !snapshot.wildcard().isEmpty() || snapshot.byType().containsKey(type);
    }
}
