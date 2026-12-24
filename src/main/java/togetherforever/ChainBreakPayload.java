package togetherforever;

import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record ChainBreakPayload(UUID player1, UUID player2) implements CustomPacketPayload {
   public static final Type<ChainBreakPayload> TYPE = new Type(Identifier.fromNamespaceAndPath("together-forever", "link_break"));
   public static final StreamCodec<RegistryFriendlyByteBuf, ChainBreakPayload> CODEC = StreamCodec.composite(
      UUIDUtil.STREAM_CODEC, ChainBreakPayload::player1, UUIDUtil.STREAM_CODEC, ChainBreakPayload::player2, ChainBreakPayload::new
   );

   public Type<ChainBreakPayload> type() {
      return TYPE;
   }
}
