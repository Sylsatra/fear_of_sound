package com.example.fear_of_sound;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public final class SoundNetwork {
    private SoundNetwork() {
    }

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(SoundNetwork::registerPayloads);
    }

    private static void registerPayloads(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToServer(SoundMessage.TYPE, SoundMessage.STREAM_CODEC, SoundMessage::handle);
        registrar.playToServer(VoiceChatMessage.TYPE, VoiceChatMessage.STREAM_CODEC, VoiceChatMessage::handle);
    }

    public static void sendToServer(CustomPacketPayload payload) {
        PacketDistributor.sendToServer(payload);
    }

    static boolean isValidWorldPosition(double x, double y, double z) {
        return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)
                && Math.abs(x) <= 30_000_000.0 && Math.abs(z) <= 30_000_000.0
                && y >= -2048.0 && y <= 2048.0;
    }

    static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> type(String path) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(FearofSoundMod.MOD_ID, path));
    }
}
