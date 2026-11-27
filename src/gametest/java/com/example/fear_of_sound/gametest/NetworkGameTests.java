package com.example.fear_of_sound.gametest;

import com.example.fear_of_sound.FearofSoundMod;
import com.example.fear_of_sound.SoundMessage;
import com.example.fear_of_sound.SoundTracker;
import com.example.fear_of_sound.VoiceChatMessage;
import com.example.fear_of_sound.config.FearofSoundConfig;
import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

@GameTestHolder(FearofSoundMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class NetworkGameTests {
    private NetworkGameTests() {
    }

    @GameTest(batch = "fear_of_sound_sound_payload_validation", template = "empty")
    public static void soundPayloadValidation(GameTestHelper helper) {
        SoundTracker.clearTransientState();
        try {
            ServerPlayer sender = createSender(helper);
            ResourceLocation dimension = helper.getLevel().dimension().location();
            ResourceLocation soundId = SoundEvents.BELL_BLOCK.getLocation();
            UUID senderId = sender.getUUID();
            IPayloadContext context = payloadContext(sender);

            SoundMessage packet = new SoundMessage(soundId, sender.getX(), sender.getY(), sender.getZ(),
                    dimension, Optional.of(senderId), 12, 1.0);
            SoundMessage.handle(roundTrip(helper, SoundMessage.STREAM_CODEC, packet), context);
            SoundTracker.SoundRecord accepted = SoundTracker.findNearestSound(helper.getLevel(), sender.blockPosition());
            helper.assertTrue(accepted != null && accepted.sound == SoundEvents.BELL_BLOCK && accepted.range == 12.0,
                    "A valid serverbound sound payload should enter the sound tracker");

            SoundTracker.clearTransientState();
            SoundMessage.handle(new SoundMessage(soundId, sender.getX(), sender.getY(), sender.getZ(),
                    dimension, Optional.of(UUID.randomUUID()), 12, 1.0), context);
            helper.assertTrue(SoundTracker.findNearestSound(helper.getLevel(), sender.blockPosition()) == null,
                    "A sound payload cannot claim a different source player");

            var nether = helper.getLevel().getServer().getLevel(Level.NETHER);
            helper.assertTrue(nether != null, "The sound payload test requires the Nether level");
            SoundMessage.handle(new SoundMessage(soundId, sender.getX(), sender.getY(), sender.getZ(),
                    nether.dimension().location(), Optional.of(senderId), 12, 1.0), context);
            helper.assertTrue(SoundTracker.findNearestSound(nether, sender.blockPosition()) == null,
                    "A sound payload from another dimension should be rejected");

            SoundMessage.handle(new SoundMessage(soundId, sender.getX(), sender.getY(), sender.getZ(),
                    dimension, Optional.of(senderId), 21, 1.0), context);
            helper.assertTrue(SoundTracker.findNearestSound(helper.getLevel(), sender.blockPosition()) == null,
                    "Sound payload ranges above 20 should be rejected");
            SoundMessage.handle(new SoundMessage(soundId, sender.getX(), sender.getY(), sender.getZ(),
                    dimension, Optional.of(senderId), 12, 0.0), context);
            helper.assertTrue(SoundTracker.findNearestSound(helper.getLevel(), sender.blockPosition()) == null,
                    "Nonpositive sound payload weights should be rejected");

            Vec3 source = sender.position();
            sender.setPos(source.x + 513.0, source.y, source.z);
            SoundMessage.handle(packet, context);
            helper.assertTrue(SoundTracker.findNearestSound(helper.getLevel(), BlockPos.containing(source)) == null,
                    "A sound payload beyond the sender's distance limit should be rejected");

            sender.setPos(source.x, 2049.0, source.z);
            SoundMessage.handle(new SoundMessage(soundId, sender.getX(), sender.getY(), sender.getZ(),
                    dimension, Optional.of(senderId), 12, 1.0), context);
            helper.assertTrue(SoundTracker.findNearestSound(helper.getLevel(), sender.blockPosition()) == null,
                    "A sound payload above the world position bound should be rejected close to the sender too");
        } finally {
            SoundTracker.clearTransientState();
        }
        helper.succeed();
    }

    @GameTest(batch = "fear_of_sound_configured_payload", template = "empty")
    public static void soundPayloadUsesConfiguredRangeAndWeight(GameTestHelper helper) {
        SoundTracker.clearTransientState();
        Map<SoundEvent, FearofSoundConfig.SoundConfig> previousConfigs = FearofSoundConfig.SOUND_CONFIGS_CACHE;
        try {
            ServerPlayer sender = createSender(helper);
            ResourceLocation dimension = helper.getLevel().dimension().location();
            IPayloadContext context = payloadContext(sender);
            FearofSoundConfig.SOUND_CONFIGS_CACHE = Map.of(SoundEvents.BELL_BLOCK,
                    new FearofSoundConfig.SoundConfig(9, 2.5));

            SoundMessage packet = new SoundMessage(SoundEvents.BELL_BLOCK.getLocation(),
                    sender.getX(), sender.getY(), sender.getZ(), dimension, Optional.empty(), -1, 1.0);
            SoundMessage.handle(roundTrip(helper, SoundMessage.STREAM_CODEC, packet), context);
            SoundTracker.SoundRecord accepted = SoundTracker.findNearestSound(helper.getLevel(), sender.blockPosition());
            helper.assertTrue(accepted != null && accepted.range == 9.0 && accepted.weight == 2.5,
                    "A sound payload with range -1 should use the server's sound configuration");

            SoundTracker.clearTransientState();
            FearofSoundConfig.SOUND_CONFIGS_CACHE = Map.of();
            SoundMessage.handle(packet, context);
            helper.assertTrue(SoundTracker.findNearestSound(helper.getLevel(), sender.blockPosition()) == null,
                    "A sound payload with range -1 should be ignored when its sound has no configuration");
        } finally {
            FearofSoundConfig.SOUND_CONFIGS_CACHE = previousConfigs;
            SoundTracker.clearTransientState();
        }
        helper.succeed();
    }

    @GameTest(batch = "fear_of_sound_voice_payload_authority", template = "empty")
    public static void voicePayloadUsesServerAuthority(GameTestHelper helper) {
        SoundTracker.clearTransientState();
        boolean wasEnabled = FearofSoundConfig.VOICE_CHAT_DETECTION_ENABLED_CACHE;
        double oldWeight = FearofSoundConfig.VOICE_CHAT_WEIGHT_CACHE;
        try {
            ServerPlayer sender = createSender(helper);
            ResourceLocation dimension = helper.getLevel().dimension().location();
            IPayloadContext context = payloadContext(sender);
            FearofSoundConfig.VOICE_CHAT_DETECTION_ENABLED_CACHE = true;
            FearofSoundConfig.VOICE_CHAT_WEIGHT_CACHE = 7.0;

            VoiceChatMessage packet = new VoiceChatMessage(30_000_001.0, 3000.0, -30_000_001.0,
                    dimension, Optional.of(sender.getUUID()), 32, 99.0);
            VoiceChatMessage.handle(roundTrip(helper, VoiceChatMessage.STREAM_CODEC, packet), context);
            SoundTracker.SoundRecord accepted = SoundTracker.findNearestSound(helper.getLevel(), sender.blockPosition());
            helper.assertTrue(accepted != null && accepted.sound == null,
                    "An enabled voice payload within the supported loudness range should be tracked");
            helper.assertTrue(accepted.pos.equals(sender.blockPosition()),
                    "The server should use the sender's position instead of payload coordinates");
            helper.assertTrue(accepted.weight == 7.0,
                    "The server should use its configured voice weight instead of the payload weight");
            helper.assertTrue(accepted.range == 32.0,
                    "Default loud voice reports should be accepted through their 32-block peak range");

            SoundTracker.clearTransientState();
            FearofSoundConfig.VOICE_CHAT_DETECTION_ENABLED_CACHE = false;
            VoiceChatMessage.handle(new VoiceChatMessage(sender.getX(), sender.getY(), sender.getZ(),
                    dimension, Optional.of(sender.getUUID()), 8, 1.0), context);
            helper.assertTrue(SoundTracker.findNearestSound(helper.getLevel(), sender.blockPosition()) == null,
                    "The server integration switch should reject voice payloads when disabled");

            FearofSoundConfig.VOICE_CHAT_DETECTION_ENABLED_CACHE = true;
            VoiceChatMessage.handle(new VoiceChatMessage(sender.getX(), sender.getY(), sender.getZ(),
                    dimension, Optional.of(sender.getUUID()), 513, 1.0), context);
            helper.assertTrue(SoundTracker.findNearestSound(helper.getLevel(), sender.blockPosition()) == null,
                    "Voice ranges beyond the hard server bound should be rejected");
        } finally {
            FearofSoundConfig.VOICE_CHAT_DETECTION_ENABLED_CACHE = wasEnabled;
            FearofSoundConfig.VOICE_CHAT_WEIGHT_CACHE = oldWeight;
            SoundTracker.clearTransientState();
        }
        helper.succeed();
    }

    private static ServerPlayer createSender(GameTestHelper helper) {
        var level = helper.getLevel();
        ServerPlayer sender = new ServerPlayer(level.getServer(), level,
                new GameProfile(UUID.randomUUID(), "payload-test"), ClientInformation.createDefault());
        Vec3 position = helper.absoluteVec(new Vec3(2.5, 1.0, 2.5));
        sender.setPos(position.x, position.y, position.z);
        return sender;
    }

    private static <T> T roundTrip(GameTestHelper helper, StreamCodec<RegistryFriendlyByteBuf, T> codec, T payload) {
        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), helper.getLevel().registryAccess());
        try {
            codec.encode(buffer, payload);
            T decoded = codec.decode(buffer);
            helper.assertTrue(!buffer.isReadable(), "The payload codec should read the entire buffer");
            return decoded;
        } finally {
            buffer.release();
        }
    }

    private static IPayloadContext payloadContext(ServerPlayer sender) {
        return (IPayloadContext) Proxy.newProxyInstance(IPayloadContext.class.getClassLoader(),
                new Class<?>[]{IPayloadContext.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "player" -> sender;
                    case "enqueueWork" -> {
                        Object work = args[0];
                        if (work instanceof Runnable runnable) {
                            runnable.run();
                            yield CompletableFuture.completedFuture(null);
                        }
                        if (work instanceof Supplier<?> supplier) {
                            yield CompletableFuture.completedFuture(supplier.get());
                        }
                        throw new IllegalArgumentException("Unsupported payload work " + work);
                    }
                    case "flow" -> net.minecraft.network.protocol.PacketFlow.SERVERBOUND;
                    case "toString" -> "GameTestPayloadContext[" + sender.getGameProfile().getName() + "]";
                    default -> null;
                });
    }
}
