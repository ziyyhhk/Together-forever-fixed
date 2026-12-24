package togetherforever;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record ChainResetPayload() implements CustomPacketPayload {
   public static final Type<ChainResetPayload> TYPE = new Type(Identifier.fromNamespaceAndPath("together-forever", "link_reset"));
   public static final StreamCodec<RegistryFriendlyByteBuf, ChainResetPayload> CODEC = StreamCodec.unit(new ChainResetPayload());

   public Type<ChainResetPayload> type() {
      return TYPE;
   }
}
