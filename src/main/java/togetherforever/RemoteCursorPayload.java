package togetherforever;

import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

public record RemoteCursorPayload(UUID player, String name, float x, float y, boolean open, ItemStack carried)
   implements CustomPacketPayload {
   public static final CustomPacketPayload.Type<RemoteCursorPayload> TYPE = new CustomPacketPayload.Type<>(
      Identifier.fromNamespaceAndPath("together-forever", "remote_cursor")
   );
   public static final StreamCodec<RegistryFriendlyByteBuf, RemoteCursorPayload> CODEC = StreamCodec.composite(
      UUIDUtil.STREAM_CODEC,
      RemoteCursorPayload::player,
      ByteBufCodecs.STRING_UTF8,
      RemoteCursorPayload::name,
      ByteBufCodecs.FLOAT,
      RemoteCursorPayload::x,
      ByteBufCodecs.FLOAT,
      RemoteCursorPayload::y,
      ByteBufCodecs.BOOL,
      RemoteCursorPayload::open,
      ItemStack.OPTIONAL_STREAM_CODEC,
      RemoteCursorPayload::carried,
      RemoteCursorPayload::new
   );

   @Override
   public CustomPacketPayload.Type<RemoteCursorPayload> type() {
      return TYPE;
   }
}
