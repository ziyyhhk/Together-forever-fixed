package togetherforever;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

public record CursorPayload(float x, float y, boolean open, ItemStack carried) implements CustomPacketPayload {
   public static final CustomPacketPayload.Type<CursorPayload> TYPE = new CustomPacketPayload.Type<>(
      Identifier.fromNamespaceAndPath("together-forever", "cursor")
   );
   public static final StreamCodec<RegistryFriendlyByteBuf, CursorPayload> CODEC = StreamCodec.composite(
      ByteBufCodecs.FLOAT,
      CursorPayload::x,
      ByteBufCodecs.FLOAT,
      CursorPayload::y,
      ByteBufCodecs.BOOL,
      CursorPayload::open,
      ItemStack.OPTIONAL_STREAM_CODEC,
      CursorPayload::carried,
      CursorPayload::new
   );

   @Override
   public CustomPacketPayload.Type<CursorPayload> type() {
      return TYPE;
   }
}
