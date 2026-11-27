package com.example.fear_of_sound;

import com.example.fear_of_sound.config.FearofSoundConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.Optional;
import java.util.UUID;

public final class VoiceChatMessage implements CustomPacketPayload {
    private static final int MAX_RANGE = 512;
    public static final Type<VoiceChatMessage> TYPE = SoundNetwork.type("voice_chat");
    public static final StreamCodec<RegistryFriendlyByteBuf, VoiceChatMessage> STREAM_CODEC = StreamCodec.of(
            VoiceChatMessage::encode, VoiceChatMessage::new);

    private final double x;
    private final double y;
    private final double z;
    private final ResourceLocation dimension;
    private final Optional<UUID> sourcePlayerUUID;
    private final int range;
    private final double weight;

    public VoiceChatMessage(double x, double y, double z, ResourceLocation dimension,
                            Optional<UUID> sourcePlayerUUID, int range, double weight) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.dimension = dimension;
        this.sourcePlayerUUID = sourcePlayerUUID;
        this.range = range;
        this.weight = weight;
    }

    private VoiceChatMessage(RegistryFriendlyByteBuf buf) {
        this(buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readResourceLocation(),
                buf.readOptional(RegistryFriendlyByteBuf::readUUID), buf.readInt(), buf.readDouble());
    }

    private static void encode(RegistryFriendlyByteBuf buf, VoiceChatMessage msg) {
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

    public static void handle(VoiceChatMessage msg, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer sender)) return;
        context.enqueueWork(() -> {
            var serverLevel = sender.serverLevel();
            if (!serverLevel.dimension().location().equals(msg.dimension)
                    || !FearofSoundConfig.VOICE_CHAT_DETECTION_ENABLED_CACHE
                    || !Double.isFinite(msg.weight) || msg.weight <= 0.0 || msg.weight > 100.0
                    || msg.range <= 0 || msg.range > MAX_RANGE
                    || msg.sourcePlayerUUID.filter(id -> !id.equals(sender.getUUID())).isPresent()) return;

            BlockPos pos = sender.blockPosition();
            double serverWeight = FearofSoundConfig.VOICE_CHAT_WEIGHT_CACHE;
            if (!Double.isFinite(serverWeight) || serverWeight <= 0.0) return;
            SoundTracker.addSound(null, pos, msg.dimension.toString(), msg.range, serverWeight,
                    FearofSoundConfig.COMMON.soundLifetimeTicks.get());
        });
    }
}
