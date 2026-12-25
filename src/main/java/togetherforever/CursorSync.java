package togetherforever;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

public final class CursorSync {
   private static final long MIN_INTERVAL_MS = 50L;
   private static final Map<UUID, Long> lastSentMs = new HashMap<>();

   private CursorSync() {
   }

   public static void register() {
      ServerPlayNetworking.registerGlobalReceiver(
         CursorPayload.TYPE,
         (payload, context) -> context.server().execute(() -> handle(context.player(), payload))
      );
   }

   public static void onDisconnect(UUID playerId) {
      lastSentMs.remove(playerId);
   }

   public static void clear() {
      lastSentMs.clear();
   }

   private static void handle(ServerPlayer sender, CursorPayload payload) {
      if (sender == null || payload == null) {
         return;
      }
      if (!Float.isFinite(payload.x()) || !Float.isFinite(payload.y())) {
         return;
      }
      Set<UUID> group = ChainManager.groupOf(sender.getUUID());
      if (group == null || group.size() < 2) {
         return;
      }
      long now = System.currentTimeMillis();
      Long last = lastSentMs.get(sender.getUUID());
      if (payload.open() && last != null && now - last < MIN_INTERVAL_MS) {
         return;
      }
      lastSentMs.put(sender.getUUID(), now);

      float x = Math.max(0.0F, Math.min(1.0F, payload.x()));
      float y = Math.max(0.0F, Math.min(1.0F, payload.y()));
      ItemStack carried = payload.carried() == null ? ItemStack.EMPTY : payload.carried().copy();
      RemoteCursorPayload remote = new RemoteCursorPayload(
         sender.getUUID(),
         sender.getName().getString(),
         x,
         y,
         payload.open(),
         carried
      );
      for (UUID id : group) {
         if (id.equals(sender.getUUID())) {
            continue;
         }
         ServerPlayer member = sender.level().getServer().getPlayerList().getPlayer(id);
         if (member != null && ServerPlayNetworking.canSend(member, RemoteCursorPayload.TYPE)) {
            ServerPlayNetworking.send(member, remote);
         }
      }
   }
}
