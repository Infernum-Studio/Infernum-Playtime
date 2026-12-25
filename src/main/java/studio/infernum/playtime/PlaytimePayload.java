package studio.infernum.playtime;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record PlaytimePayload(long totalSeconds) implements CustomPacketPayload {
    public static final Type<PlaytimePayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(InfernumPlaytime.MODID, "total"));
    public static final StreamCodec<ByteBuf, PlaytimePayload> STREAM_CODEC =
            StreamCodec.composite(ByteBufCodecs.VAR_LONG, PlaytimePayload::totalSeconds, PlaytimePayload::new);

    @Override
    public Type<PlaytimePayload> type() {
        return TYPE;
    }
}
