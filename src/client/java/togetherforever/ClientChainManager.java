package togetherforever;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;

public final class ClientChainManager {
   public static final List<ChainPayload> links = new ArrayList<>();

   private ClientChainManager() {
   }

   public static void register() {
      ClientPlayNetworking.registerGlobalReceiver(
         ChainPayload.TYPE,
         (payload, context) -> context.client().execute(() -> {
            for (int i = 0; i < links.size(); i++) {
               ChainPayload current = links.get(i);
               if (samePair(current.player1(), current.player2(), payload.player1(), payload.player2())) {
                  links.set(i, payload);
                  return;
               }
            }
            links.add(payload);
         })
      );
      ClientPlayNetworking.registerGlobalReceiver(
         ChainBreakPayload.TYPE,
         (payload, context) -> context.client().execute(() -> links.removeIf(c -> samePair(c.player1(), c.player2(), payload.player1(), payload.player2())))
      );
      ClientPlayNetworking.registerGlobalReceiver(
         ChainResetPayload.TYPE,
         (payload, context) -> context.client().execute(() -> links.clear())
      );
      ClientTickEvents.END_CLIENT_TICK.register((ClientTickEvents.EndTick)client -> {
         if (client.level != null && client.player != null) {
            apply(client);
         }
      });
   }

   private static boolean samePair(UUID a1, UUID a2, UUID b1, UUID b2) {
      return a1.equals(b1) && a2.equals(b2) || a1.equals(b2) && a2.equals(b1);
   }

   private static void apply(Minecraft client) {
      LocalPlayer me = client.player;
      if (me == null || me.getVehicle() != null) {
         return;
      }
      UUID myId = me.getUUID();
      for (ChainPayload link : links) {
         UUID partnerId;
         if (link.player1().equals(myId)) {
            partnerId = link.player2();
         } else if (link.player2().equals(myId)) {
            partnerId = link.player1();
         } else {
            continue;
         }
         Entity partner = client.level.getPlayerByUUID(partnerId);
         if (partner == null || partner.getVehicle() != null) {
            continue;
         }
         Vec3 myPos = waist(me);
         Vec3 partnerPos = waist(partner);
         double dist = myPos.distanceTo(partnerPos);
         if (dist <= link.length()) {
            continue;
         }
         Vec3 toPartner = partnerPos.subtract(myPos).normalize();
         double excess = dist - link.length();
         Vec3 velocity = me.getDeltaMovement();
         double radial = velocity.dot(toPartner);
         if (radial < 0.0) {
            velocity = velocity.subtract(toPartner.scale(radial));
         }
         double pull = Math.min(0.35, excess * 0.10);
         me.setDeltaMovement(velocity.add(toPartner.scale(pull)));
         me.move(MoverType.PLAYER, toPartner.scale(Math.min(excess * 0.5, 0.6)));
      }
   }

   private static Vec3 waist(Entity entity) {
      return entity.position().add(0.0, Math.min(0.9, entity.getBbHeight() * 0.5), 0.0);
   }
}
