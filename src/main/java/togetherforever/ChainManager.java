package togetherforever;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

public final class ChainManager {
   private static final Map<ChainManager.LinkKey, PlayerChain> linksByKey = new LinkedHashMap<>();
   private static final List<Set<UUID>> connectedGroups = new ArrayList<>();
   private static final Map<UUID, Set<UUID>> groupByPlayer = new HashMap<>();
   private static final Set<UUID> deathHandled = new HashSet<>();
   private static int tickCounter;

   private ChainManager() {
   }

   private record LinkKey(UUID first, UUID second) {
      private static ChainManager.LinkKey of(UUID a, UUID b) {
         return a.compareTo(b) <= 0 ? new ChainManager.LinkKey(a, b) : new ChainManager.LinkKey(b, a);
      }
   }

   public static void register() {
      ServerTickEvents.END_SERVER_TICK.register(server -> tick(server));
      ServerLifecycleEvents.SERVER_STARTED.register(server -> {
         ServerLevel overworld = server.overworld();
         ChainState state = ChainState.getServerState(overworld);
         linksByKey.clear();
         deathHandled.clear();
         tickCounter = 0;
         for (PlayerChain chain : state.chains) {
            if (chain != null && !chain.player1.equals(chain.player2)) {
               linksByKey.putIfAbsent(ChainManager.LinkKey.of(chain.player1, chain.player2), chain);
            }
         }
         updateGroups();
         SharedInventoryManager.onServerStarted(overworld);
         SharedStatsManager.clear();
      });
      ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
         ServerLevel overworld = server.overworld();
         SharedInventoryManager.onServerStopping(overworld);
         saveState(overworld);
         linksByKey.clear();
         connectedGroups.clear();
         groupByPlayer.clear();
         deathHandled.clear();
         SharedStatsManager.clear();
         tickCounter = 0;
      });
   }

   public static boolean addChain(ServerLevel level, PlayerChain chain) {
      ChainManager.LinkKey key = ChainManager.LinkKey.of(chain.player1, chain.player2);
      if (chain.player1.equals(chain.player2) || linksByKey.containsKey(key)) {
         return false;
      }
      List<Set<UUID>> before = copyGroups();
      linksByKey.put(key, chain);
      updateGroups();
      SharedInventoryManager.onChainAdded(level, before, copyGroups(), chain);
      Set<UUID> group = groupOf(chain.player1);
      if (group != null) {
         SharedStatsManager.initializeGroup(level.getServer(), group);
      }
      saveState(level);
      broadcastLink(level.getServer(), chain);
      return true;
   }

   public static boolean removeChain(ServerLevel level, PlayerChain chain, ServerPlayer excludedPlayer) {
      ChainManager.LinkKey key = ChainManager.LinkKey.of(chain.player1, chain.player2);
      List<Set<UUID>> before = copyGroups();
      if (linksByKey.remove(key) == null) {
         return false;
      }
      updateGroups();
      SharedInventoryManager.onChainRemoved(level, before, copyGroups(), chain, excludedPlayer);
      Set<UUID> group1 = groupOf(chain.player1);
      if (group1 != null) {
         SharedStatsManager.initializeGroup(level.getServer(), group1);
      }
      Set<UUID> group2 = groupOf(chain.player2);
      if (group2 != null && group2 != group1) {
         SharedStatsManager.initializeGroup(level.getServer(), group2);
      }
      saveState(level);
      broadcastBreak(level.getServer(), chain);
      return true;
   }

   public static PlayerChain findChain(UUID player1, UUID player2) {
      return linksByKey.get(ChainManager.LinkKey.of(player1, player2));
   }

   public static List<PlayerChain> allChains() {
      return List.copyOf(linksByKey.values());
   }

   public static List<PlayerChain> chainsOf(UUID playerId) {
      List<PlayerChain> result = new ArrayList<>();
      for (PlayerChain chain : linksByKey.values()) {
         if (chain.involves(playerId)) {
            result.add(chain);
         }
      }
      return result;
   }

   public static boolean setChainLength(ServerLevel level, PlayerChain chain, double length) {
      if (chain == null) {
         return false;
      }
      double clamped = PlayerChain.clampLength(length);
      if (Math.abs(chain.length - clamped) < 1.0E-6) {
         return false;
      }
      chain.length = clamped;
      saveState(level);
      broadcastLink(level.getServer(), chain);
      return true;
   }

   public static List<Set<UUID>> groups() {
      return connectedGroups;
   }

   public static Set<UUID> groupOf(UUID playerId) {
      return groupByPlayer.get(playerId);
   }

   public static ChainPayload payloadFor(MinecraftServer server, PlayerChain chain) {
      return new ChainPayload(chain.player1, chain.player2, chain.length);
   }

   public static void sendLinksTo(ServerPlayer player) {
      if (ServerPlayNetworking.canSend(player, ChainResetPayload.TYPE)) {
         ServerPlayNetworking.send(player, new ChainResetPayload());
      }
      for (PlayerChain chain : linksByKey.values()) {
         if (ServerPlayNetworking.canSend(player, ChainPayload.TYPE)) {
            ServerPlayNetworking.send(player, payloadFor(player.level().getServer(), chain));
         }
      }
   }

   public static void onPlayerJoin(ServerPlayer player) {
      sendLinksTo(player);
      Set<UUID> group = groupOf(player.getUUID());
      if (group == null) {
         return;
      }
      MinecraftServer server = player.level().getServer();
      ServerPlayer partner = null;
      for (UUID id : group) {
         if (!id.equals(player.getUUID())) {
            partner = server.getPlayerList().getPlayer(id);
            if (partner != null) {
               break;
            }
         }
      }
      if (partner != null) {
         boolean shouldTeleport = player.level().dimension() != partner.level().dimension();
         if (!shouldTeleport) {
            PlayerChain chain = findChain(player.getUUID(), partner.getUUID());
            double length = chain == null ? PlayerChain.LINK_LENGTH : chain.length;
            shouldTeleport = player.distanceTo(partner) > length;
         }
         if (shouldTeleport) {
            player.teleportTo(partner.level(), partner.getX(), partner.getY(), partner.getZ(), Set.of(), player.getYRot(), player.getXRot(), true);
            player.sendSystemMessage(Component.literal("Teleported to your lead partner."));
            partner.sendSystemMessage(Component.literal("Your lead partner logged in and was teleported to you."));
         }
      }
      SharedStatsManager.initializeGroup(server, group);
   }

   public static void onDisconnect(UUID playerId) {
      deathHandled.remove(playerId);
   }

   public static void onDimensionChange(ServerPlayer player, ServerLevel destination) {
      Set<UUID> group = groupOf(player.getUUID());
      if (group == null) {
         return;
      }
      MinecraftServer server = destination.getServer();
      for (UUID id : group) {
         if (id.equals(player.getUUID())) {
            continue;
         }
         ServerPlayer partner = server.getPlayerList().getPlayer(id);
         if (partner != null && partner.level().dimension() != destination.dimension()) {
            partner.teleportTo(destination, player.getX(), player.getY(), player.getZ(), Set.of(), partner.getYRot(), partner.getXRot(), true);
            partner.setPortalCooldown();
         }
      }
   }

   public static void onPlayerDeath(ServerPlayer player) {
      UUID id = player.getUUID();
      if (!deathHandled.add(id)) {
         return;
      }
      Set<UUID> group = groupOf(id);
      SharedStatsManager.remove(id);
      if (group == null) {
         return;
      }
      MinecraftServer server = player.level().getServer();
      for (UUID otherId : group) {
         if (otherId.equals(id)) {
            continue;
         }
         ServerPlayer other = server.getPlayerList().getPlayer(otherId);
         if (other != null && other.isAlive() && !other.isCreative() && !other.isSpectator()) {
            other.sendSystemMessage(Component.literal("Fate is shared. You died because your lead partner died."));
            other.kill(other.level());
         }
      }
   }

   public static void onPlayerRespawn(ServerPlayer player) {
      deathHandled.remove(player.getUUID());
      SharedInventoryManager.onRespawn(player);
      sendLinksTo(player);
      Set<UUID> group = groupOf(player.getUUID());
      if (group == null) {
         return;
      }
      MinecraftServer server = player.level().getServer();
      for (UUID id : group) {
         if (id.equals(player.getUUID())) {
            continue;
         }
         ServerPlayer partner = server.getPlayerList().getPlayer(id);
         if (partner != null && partner.isAlive() && !partner.isSpectator()) {
            player.teleportTo(partner.level(), partner.getX(), partner.getY(), partner.getZ(), Set.of(), player.getYRot(), player.getXRot(), true);
            player.sendSystemMessage(Component.literal("Respawned with your lead partner."));
            break;
         }
      }
      SharedStatsManager.initializeGroup(server, group);
   }

   public static void tick(MinecraftServer server) {
      tickCounter++;
      SharedStatsManager.tick(server, tickCounter);
      SharedInventoryManager.tick(server, tickCounter);
      if (linksByKey.isEmpty()) {
         return;
      }
      for (PlayerChain chain : linksByKey.values()) {
         ServerPlayer first = server.getPlayerList().getPlayer(chain.player1);
         ServerPlayer second = server.getPlayerList().getPlayer(chain.player2);
         if (!constrainable(first) || !constrainable(second) || first.level() != second.level()) {
            continue;
         }
         double ax = first.getX();
         double ay = first.getY() + waistOffset(first);
         double az = first.getZ();
         double bx = second.getX();
         double by = second.getY() + waistOffset(second);
         double bz = second.getZ();
         double dx = bx - ax;
         double dy = by - ay;
         double dz = bz - az;
         double distSq = dx * dx + dy * dy + dz * dz;
         if (distSq <= chain.length * chain.length) {
            continue;
         }
         double dist = Math.sqrt(distSq);
         double dirX = dx / dist;
         double dirY = dy / dist;
         double dirZ = dz / dist;
         cancelOutwardVelocity(first, dirX, dirY, dirZ);
         cancelOutwardVelocity(second, -dirX, -dirY, -dirZ);

         if (dist <= chain.length + 10.0) {
            continue;
         }
         boolean firstBrace = first.isCrouching();
         boolean secondBrace = second.isCrouching();
         if (firstBrace && secondBrace) {
            continue;
         }
         if (firstBrace) {
            teleportToEdge(second, ax, ay, az, dirX, dirY, dirZ, chain.length);
         } else if (secondBrace) {
            teleportToEdge(first, bx, by, bz, -dirX, -dirY, -dirZ, chain.length);
         } else if (first.onGround() && !second.onGround()) {
            teleportToEdge(second, ax, ay, az, dirX, dirY, dirZ, chain.length);
         } else if (second.onGround() && !first.onGround()) {
            teleportToEdge(first, bx, by, bz, -dirX, -dirY, -dirZ, chain.length);
         } else {
            teleportToEdge(second, ax, ay, az, dirX, dirY, dirZ, chain.length);
         }
      }
   }

   private static void teleportToEdge(ServerPlayer mover, double anchorX, double anchorY, double anchorZ, double dirX, double dirY, double dirZ, double length) {
      mover.teleportTo(
         mover.level(),
         anchorX + dirX * length,
         anchorY + dirY * length - waistOffset(mover),
         anchorZ + dirZ * length,
         Set.of(),
         mover.getYRot(),
         mover.getXRot(),
         true
      );
      mover.setDeltaMovement(Vec3.ZERO);
      mover.fallDistance = 0.0;
   }

   private static boolean constrainable(ServerPlayer player) {
      return player != null
         && player.isAlive()
         && !player.isCreative()
         && !player.isSpectator()
         && player.getVehicle() == null
         && !player.isVehicle();
   }

   private static void cancelOutwardVelocity(ServerPlayer player, double dirX, double dirY, double dirZ) {
      Vec3 toward = new Vec3(dirX, dirY, dirZ);
      Vec3 velocity = player.getDeltaMovement();
      double radial = velocity.dot(toward);
      if (radial < 0.0) {
         player.setDeltaMovement(velocity.subtract(toward.scale(radial)));
         player.hurtMarked = true;
      }
   }

   private static double waistOffset(Entity entity) {
      return Math.min(0.9, entity.getBbHeight() * 0.5);
   }

   private static void updateGroups() {
      connectedGroups.clear();
      groupByPlayer.clear();
      Map<UUID, Set<UUID>> adjacency = new HashMap<>();
      for (PlayerChain chain : linksByKey.values()) {
         adjacency.computeIfAbsent(chain.player1, k -> new HashSet<>()).add(chain.player2);
         adjacency.computeIfAbsent(chain.player2, k -> new HashSet<>()).add(chain.player1);
      }
      Set<UUID> visited = new HashSet<>();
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
         Set<UUID> immutable = Set.copyOf(group);
         connectedGroups.add(immutable);
         for (UUID member : immutable) {
            groupByPlayer.put(member, immutable);
         }
      }
   }

   private static List<Set<UUID>> copyGroups() {
      List<Set<UUID>> copy = new ArrayList<>(connectedGroups.size());
      for (Set<UUID> group : connectedGroups) {
         copy.add(Set.copyOf(group));
      }
      return copy;
   }

   private static void saveState(ServerLevel level) {
      ChainState state = ChainState.getServerState(level);
      state.chains.clear();
      state.chains.addAll(linksByKey.values());
      state.setDirty();
   }

   private static void broadcastLink(MinecraftServer server, PlayerChain chain) {
      ChainPayload payload = payloadFor(server, chain);
      for (ServerPlayer player : server.getPlayerList().getPlayers()) {
         if (ServerPlayNetworking.canSend(player, ChainPayload.TYPE)) {
            ServerPlayNetworking.send(player, payload);
         }
      }
   }

   private static void broadcastBreak(MinecraftServer server, PlayerChain chain) {
      ChainBreakPayload payload = new ChainBreakPayload(chain.player1, chain.player2);
      for (ServerPlayer player : server.getPlayerList().getPlayers()) {
         if (ServerPlayNetworking.canSend(player, ChainBreakPayload.TYPE)) {
            ServerPlayNetworking.send(player, payload);
         }
      }
   }
}
