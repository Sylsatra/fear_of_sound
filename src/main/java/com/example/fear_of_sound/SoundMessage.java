package com.example.fear_of_sound;

import com.example.fear_of_sound.config.FearofSoundConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.Optional;
import java.util.UUID;

public final class SoundMessage implements CustomPacketPayload {
    public static final Type<SoundMessage> TYPE = SoundNetwork.type("sound");
    public static final StreamCodec<RegistryFriendlyByteBuf, SoundMessage> STREAM_CODEC = StreamCodec.of(
            SoundMessage::encode, SoundMessage::new);

    private final ResourceLocation soundId;
    private final double x;
    private final double y;
    private final double z;
    private final ResourceLocation dimension;
    private final Optional<UUID> sourcePlayerUUID;
    private final int range;
    private final double weight;

    public SoundMessage(ResourceLocation soundId, double x, double y, double z, ResourceLocation dimension,
                        Optional<UUID> sourcePlayerUUID, int range, double weight) {
        this.soundId = soundId;
        this.x = x;
        this.y = y;
        this.z = z;
        this.dimension = dimension;
        this.sourcePlayerUUID = sourcePlayerUUID;
        this.range = range;
        this.weight = weight;
    }

    private SoundMessage(RegistryFriendlyByteBuf buf) {
        this(buf.readResourceLocation(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readResourceLocation(), buf.readOptional(RegistryFriendlyByteBuf::readUUID),
                buf.readInt(), buf.readDouble());
    }

    private static void encode(RegistryFriendlyByteBuf buf, SoundMessage msg) {
        buf.writeResourceLocation(msg.soundId);
        buf.writeDouble(msg.x);
        buf.writeDouble(msg.y);
        buf.writeDouble(msg.z);
        buf.writeResourceLocation(msg.dimension);
        buf.writeOptional(msg.sourcePlayerUUID, RegistryFriendlyByteBuf::writeUUID);
        buf.writeInt(msg.range);
        buf.writeDouble(msg.weight);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(SoundMessage msg, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer sender)) return;
        context.enqueueWork(() -> {
            var serverLevel = sender.serverLevel();
            if (!serverLevel.dimension().location().equals(msg.dimension)
                    || !SoundNetwork.isValidWorldPosition(msg.x, msg.y, msg.z)
                    || msg.range < -1 || msg.range > 20
                    || !Double.isFinite(msg.weight) || msg.weight <= 0.0 || msg.weight > 1.0
                    || msg.sourcePlayerUUID.filter(id -> !id.equals(sender.getUUID())).isPresent()) return;

            SoundEvent sound = BuiltInRegistries.SOUND_EVENT.getOptional(msg.soundId).orElse(null);
            if (sound == null) return;

            BlockPos pos = BlockPos.containing(msg.x, msg.y, msg.z);
            if (pos.distToCenterSqr(sender.position()) > 512.0 * 512.0) return;
            int lifetime = FearofSoundConfig.COMMON.soundLifetimeTicks.get();
            if (msg.range >= 0) {
                if (msg.range > 0) SoundTracker.addSound(sound, pos, msg.dimension.toString(), msg.range, 1.0, lifetime);
            } else {
                FearofSoundConfig.SoundConfig config = FearofSoundConfig.SOUND_CONFIGS_CACHE.get(sound);
                if (config != null) {
                    SoundTracker.addSound(sound, pos, msg.dimension.toString(), config.range, config.weight, lifetime);
                }
            }
        });
    }
}
