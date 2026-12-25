package togetherforever;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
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

   /**
    * Returns every pairwise lead connection within each connected group.
    * If A-B and B-C are linked, this returns A-B, B-C, and A-C so all three
    * players see leads to each other (a triangle instead of a chain).
    */
   public static List<ChainPayload> getGroupPairs() {
      Map<UUID, Set<UUID>> adjacency = new HashMap<>();
      for (ChainPayload link : links) {
         adjacency.computeIfAbsent(link.player1(), k -> new HashSet<>()).add(link.player2());
         adjacency.computeIfAbsent(link.player2(), k -> new HashSet<>()).add(link.player1());
      }
      Set<UUID> visited = new HashSet<>();
      List<ChainPayload> allPairs = new ArrayList<>();
      for (UUID start : adjacency.keySet()) {
         if (visited.contains(start)) {
            continue;
         }
         Set<UUID> group = new HashSet<>();
         Queue<UUID> queue = new ArrayDeque<>();
         queue.add(start);
         visited.add(start);
         group.add(start);
         while (!queue.isEmpty()) {
            UUID current = queue.poll();
            Set<UUID> neighbors = adjacency.get(current);
            if (neighbors != null) {
               for (UUID neighbor : neighbors) {
                  if (!visited.contains(neighbor)) {
                     visited.add(neighbor);
                     group.add(neighbor);
                     queue.add(neighbor);
                  }
               }
            }
         }
         List<UUID> members = new ArrayList<>(group);
         Set<String> seenPairs = new HashSet<>();
         for (int i = 0; i < members.size(); i++) {
            for (int j = i + 1; j < members.size(); j++) {
               UUID a = members.get(i);
               UUID b = members.get(j);
               String pairKey = a.compareTo(b) <= 0 ? a + "|" + b : b + "|" + a;
               if (!seenPairs.add(pairKey)) {
                  continue;
               }
               double length = PlayerChain.LINK_LENGTH;
               for (ChainPayload link : links) {
                  if ((link.player1().equals(a) && link.player2().equals(b))
                     || (link.player1().equals(b) && link.player2().equals(a))) {
                     length = link.length();
                     break;
                  }
               }
               allPairs.add(new ChainPayload(a, b, length));
            }
         }
      }
      return allPairs;
   }

   private static void apply(Minecraft client) {
      LocalPlayer me = client.player;
      if (me == null || me.getVehicle() != null || me.isCrouching()) {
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
         if (partner == null || (partner.getVehicle() != null && partner.getVehicle() != me)) {
            continue;
         }
         double mx = me.getX();
         double my = me.getY() + waistOffset(me);
         double mz = me.getZ();
         double px = partner.getX();
         double py = partner.getY() + waistOffset(partner);
         double pz = partner.getZ();
         double dx = px - mx;
         double dy = py - my;
         double dz = pz - mz;
         double distSq = dx * dx + dy * dy + dz * dz;
         double len = link.length();
         if (distSq <= len * len) {
            continue;
         }
         double dist = Math.sqrt(distSq);
         double dirX = dx / dist;
         double dirY = dy / dist;
         double dirZ = dz / dist;
         Vec3 currentVelocity = me.getDeltaMovement();
         double vx = currentVelocity.x;
         double vy = currentVelocity.y;
         double vz = currentVelocity.z;
         double radial = vx * dirX + vy * dirY + vz * dirZ;
         if (radial < 0.0) {
            vx -= dirX * radial;
            vy -= dirY * radial;
            vz -= dirZ * radial;
         }
         boolean airborne = !me.onGround();
         if (airborne) {
            double excess = dist - len;
            double inward = Math.min(0.075, 0.028 + excess * 0.004);
            vx += dirX * inward;
            vy += dirY * inward;
            vz += dirZ * inward;
            double tangentRadial = vx * dirX + vy * dirY + vz * dirZ;
            double tx = vx - dirX * tangentRadial;
            double ty = vy - dirY * tangentRadial;
            double tz = vz - dirZ * tangentRadial;
            double tangentSq = tx * tx + ty * ty + tz * tz;
            if (tangentSq > 0.0025) {
               double boost = (partner.onGround() ? 0.014 : 0.008) / Math.sqrt(tangentSq);
               vx += tx * boost;
               vy += ty * boost;
               vz += tz * boost;
            }
            double speedSq = vx * vx + vy * vy + vz * vz;
            if (speedSq > 16.0) {
               double scale = 4.0 / Math.sqrt(speedSq);
               vx *= scale;
               vy *= scale;
               vz *= scale;
            }
            me.setDeltaMovement(vx, vy, vz);
         } else if (radial < 0.0) {
            me.setDeltaMovement(vx, vy, vz);
         }
         double correction = Math.min((dist - len) * 0.5, airborne ? 0.18 : 0.35);
         if (me.onGround()) {
            double hl = Math.sqrt(dirX * dirX + dirZ * dirZ);
            if (hl < 1.0E-4) {
               continue;
            }
            me.move(MoverType.PLAYER, new Vec3(dirX / hl * correction, 0.0, dirZ / hl * correction));
         } else {
            me.move(MoverType.PLAYER, new Vec3(dirX * correction, dirY * correction, dirZ * correction));
         }
      }
   }

   private static double waistOffset(Entity entity) {
      return Math.min(0.9, entity.getBbHeight() * 0.5);
   }
}
