package togetherforever;

import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record ChainPayload(UUID player1, UUID player2, double length) implements CustomPacketPayload {
   public static final Type<ChainPayload> TYPE = new Type(Identifier.fromNamespaceAndPath("together-forever", "link_sync"));
   public static final StreamCodec<RegistryFriendlyByteBuf, ChainPayload> CODEC = StreamCodec.composite(
      UUIDUtil.STREAM_CODEC,
      ChainPayload::player1,
      UUIDUtil.STREAM_CODEC,
      ChainPayload::player2,
      ByteBufCodecs.DOUBLE,
      ChainPayload::length,
      ChainPayload::new
   );

   public Type<ChainPayload> type() {
      return TYPE;
   }
}
