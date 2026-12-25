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
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

public final class ChainManager {
   private static final Map<ChainManager.LinkKey, PlayerChain> linksByKey = new LinkedHashMap<>();
   private static final List<Set<UUID>> connectedGroups = new ArrayList<>();
   private static final Map<UUID, Set<UUID>> groupByPlayer = new HashMap<>();
   private static final Set<UUID> deathHandled = new HashSet<>();
   private static final Map<UUID, double[]> lastPositions = new HashMap<>();
   private static final Map<UUID, ResourceKey<Level>> lastDimensions = new HashMap<>();
   private static final Map<UUID, Long> followCooldowns = new HashMap<>();
   private static final Map<UUID, UUID> dimensionLeaders = new HashMap<>();
   private static int tickCounter;
   private static long elapsedTicks;
   private static boolean dimensionFollowActive;
   private static boolean unlinkLocked;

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
         unlinkLocked = state.unlinkLocked;
         linksByKey.clear();
         deathHandled.clear();
         lastPositions.clear();
         lastDimensions.clear();
         followCooldowns.clear();
         dimensionLeaders.clear();
         tickCounter = 0;
         elapsedTicks = 0L;
         dimensionFollowActive = false;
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
         lastPositions.clear();
         lastDimensions.clear();
         followCooldowns.clear();
         dimensionLeaders.clear();
         SharedStatsManager.clear();
         CursorSync.clear();
         tickCounter = 0;
         elapsedTicks = 0L;
         dimensionFollowActive = false;
         unlinkLocked = false;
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
         awardLinkAchievement(level.getServer(), group, null);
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
      MinecraftServer server = level.getServer();
      ServerPlayer first = server.getPlayerList().getPlayer(chain.player1);
      ServerPlayer second = server.getPlayerList().getPlayer(chain.player2);
      if (first != null && first.getVehicle() == second) {
         first.stopRiding();
      }
      if (second != null && second.getVehicle() == first) {
         second.stopRiding();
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

   public static boolean isUnlinkLocked() {
      return unlinkLocked;
   }

   public static boolean setUnlinkLocked(ServerLevel level, boolean locked) {
      if (unlinkLocked == locked) {
         return false;
      }
      unlinkLocked = locked;
      saveState(level);
      return true;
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
            safeTeleport(player, partner.getX(), partner.getY(), partner.getZ(), player.getYRot(), player.getXRot());
            player.sendSystemMessage(Component.literal("Teleported to your lead partner."));
            partner.sendSystemMessage(Component.literal("Your lead partner logged in and was teleported to you."));
         }
      }
      SharedStatsManager.initializeGroup(server, group);
      awardLinkAchievement(server, group, player.getUUID());
   }

   public static void onDisconnect(UUID playerId) {
      deathHandled.remove(playerId);
      lastPositions.remove(playerId);
      lastDimensions.remove(playerId);
      followCooldowns.remove(playerId);
      dimensionLeaders.remove(playerId);
      dimensionLeaders.values().removeIf(leader -> leader.equals(playerId));
   }

   public static void onDimensionChange(ServerPlayer player, ServerLevel destination) {
      if (dimensionFollowActive) {
         return;
      }
      Set<UUID> group = groupOf(player.getUUID());
      if (group == null || group.size() < 2) {
         return;
      }
      // A piggyback passenger follows the carrier through the transition itself.
      Entity vehicle = player.getVehicle();
      if (vehicle instanceof ServerPlayer carrier
         && carrier.level().dimension().equals(destination.dimension())
         && group.contains(carrier.getUUID())) {
         return;
      }
      for (UUID id : group) {
         dimensionLeaders.put(id, player.getUUID());
      }
      markFollowCooldown(group, 30L);
      followDimensionGroup(destination.getServer(), player, group);
      updateTrackedPosition(player);
   }

   private static void followDimensionGroup(MinecraftServer server, ServerPlayer leader, Set<UUID> group) {
      if (dimensionFollowActive || leader == null || group == null) {
         return;
      }
      dimensionFollowActive = true;
      try {
         ServerLevel destination = leader.level();
         for (UUID id : group) {
            if (id.equals(leader.getUUID())) {
               continue;
            }
            ServerPlayer partner = server.getPlayerList().getPlayer(id);
            if (partner == null || !partner.isAlive() || partner.isSpectator()) {
               continue;
            }
            if (partner.level().dimension().equals(destination.dimension())) {
               continue;
            }
            if (partner.getVehicle() == leader) {
               continue;
            }
            safeTeleport(partner, leader.getX(), leader.getY(), leader.getZ(), partner.getYRot(), partner.getXRot());
            partner.setPortalCooldown();
            updateTrackedPosition(partner);
         }
      } finally {
         dimensionFollowActive = false;
      }
   }

   private static void followDimensionLeaders(MinecraftServer server) {
      if (dimensionLeaders.isEmpty()) {
         return;
      }
      for (UUID leaderId : new ArrayList<>(new HashSet<>(dimensionLeaders.values()))) {
         Set<UUID> group = groupOf(leaderId);
         if (group == null) {
            dimensionLeaders.values().removeIf(leaderId::equals);
            continue;
         }
         ServerPlayer leader = server.getPlayerList().getPlayer(leaderId);
         if (leader == null || !leader.isAlive() || leader.isSpectator()) {
            dimensionLeaders.values().removeIf(leaderId::equals);
            continue;
         }
         boolean allTogether = true;
         for (UUID id : group) {
            ServerPlayer member = server.getPlayerList().getPlayer(id);
            if (member != null && member.level().dimension() != leader.level().dimension()) {
               allTogether = false;
               break;
            }
         }
         if (allTogether) {
            for (UUID id : group) {
               dimensionLeaders.remove(id);
            }
         } else {
            followDimensionGroup(server, leader, group);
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
      lastPositions.remove(id);
      lastDimensions.remove(id);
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
      lastPositions.remove(player.getUUID());
      lastDimensions.remove(player.getUUID());
      followCooldowns.remove(player.getUUID());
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
            safeTeleport(player, partner.getX(), partner.getY(), partner.getZ(), player.getYRot(), player.getXRot());
            player.sendSystemMessage(Component.literal("Respawned with your lead partner."));
            break;
         }
      }
      SharedStatsManager.initializeGroup(server, group);
   }

   public static void tick(MinecraftServer server) {
      tickCounter++;
      elapsedTicks++;
      SharedStatsManager.tick(server, tickCounter);
      SharedInventoryManager.tick(server, tickCounter);
      if (linksByKey.isEmpty()) {
         return;
      }
      if (tickCounter % 5 == 0) {
         followDimensionLeaders(server);
      }
      detectSuddenTeleports(server);
      for (PlayerChain chain : linksByKey.values()) {
         ServerPlayer first = server.getPlayerList().getPlayer(chain.player1);
         ServerPlayer second = server.getPlayerList().getPlayer(chain.player2);
         if (!constrainable(first, second) || !constrainable(second, first) || first.level() != second.level()) {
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
         double excess = dist - chain.length;
         boolean firstGround = first.onGround();
         boolean secondGround = second.onGround();
         applyTetherForce(first, dirX, dirY, dirZ, excess, firstGround, !firstGround && secondGround);
         applyTetherForce(second, -dirX, -dirY, -dirZ, excess, secondGround, !secondGround && firstGround);

         if (dist <= chain.length + 18.0) {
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
      updateTrackedPositions(server);
   }

   private static void teleportToEdge(ServerPlayer mover, double anchorX, double anchorY, double anchorZ, double dirX, double dirY, double dirZ, double length) {
      Vec3 velocity = mover.getDeltaMovement();
      double outward = velocity.x * dirX + velocity.y * dirY + velocity.z * dirZ;
      double keepX = velocity.x;
      double keepY = velocity.y;
      double keepZ = velocity.z;
      if (outward > 0.0) {
         keepX = (velocity.x - dirX * outward) * 0.8;
         keepY = (velocity.y - dirY * outward) * 0.8;
         keepZ = (velocity.z - dirZ * outward) * 0.8;
      }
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
      mover.setDeltaMovement(keepX, keepY, keepZ);
      mover.hurtMarked = true;
      mover.fallDistance = 0.0;
      Set<UUID> group = groupOf(mover.getUUID());
      if (group != null) {
         markFollowCooldown(group, 20L);
      }
      updateTrackedPosition(mover);
   }

   private static boolean constrainable(ServerPlayer player, ServerPlayer partner) {
      if (player == null || !player.isAlive() || player.isCreative() || player.isSpectator()) {
         return false;
      }
      Entity vehicle = player.getVehicle();
      if (vehicle != null) {
         return vehicle == partner;
      }
      Entity passenger = player.getFirstPassenger();
      return passenger == null || passenger == partner;
   }

   private static void applyTetherForce(
      ServerPlayer player,
      double towardX,
      double towardY,
      double towardZ,
      double excess,
      boolean grounded,
      boolean anchoredByPartner
   ) {
      Vec3 velocity = player.getDeltaMovement();
      double vx = velocity.x;
      double vy = velocity.y;
      double vz = velocity.z;
      double radial = vx * towardX + vy * towardY + vz * towardZ;
      boolean changed = false;
      if (radial < 0.0) {
         vx -= towardX * radial;
         vy -= towardY * radial;
         vz -= towardZ * radial;
         changed = true;
      }

      boolean brace = grounded && player.isCrouching();
      double inward = 0.0;
      if (!brace) {
         if (!grounded) {
            inward = Math.min(0.055, 0.018 + excess * 0.004);
         } else if (excess > 2.0) {
            inward = 0.008;
         }
      }
      if (inward > 0.0) {
         vx += towardX * inward;
         vy += towardY * inward;
         vz += towardZ * inward;
         changed = true;
      }

      if (!grounded && !brace) {
         double tangentRadial = vx * towardX + vy * towardY + vz * towardZ;
         double tx = vx - towardX * tangentRadial;
         double ty = vy - towardY * tangentRadial;
         double tz = vz - towardZ * tangentRadial;
         double tangentSpeedSq = tx * tx + ty * ty + tz * tz;
         if (tangentSpeedSq > 0.0016) {
            double tangentSpeed = Math.sqrt(tangentSpeedSq);
            double boost = anchoredByPartner ? 0.014 : 0.008;
            vx += tx / tangentSpeed * boost;
            vy += ty / tangentSpeed * boost;
            vz += tz / tangentSpeed * boost;
            changed = true;
         }
      }

      if (changed) {
         double speedSq = vx * vx + vy * vy + vz * vz;
         if (speedSq > 16.0) {
            double scale = 4.0 / Math.sqrt(speedSq);
            vx *= scale;
            vy *= scale;
            vz *= scale;
         }
         player.setDeltaMovement(vx, vy, vz);
         player.hurtMarked = true;
      }
   }

   private static double waistOffset(Entity entity) {
      return Math.min(0.9, entity.getBbHeight() * 0.5);
   }

   private static void detectSuddenTeleports(MinecraftServer server) {
      for (Set<UUID> group : connectedGroups) {
         ServerPlayer source = null;
         double sourceOldX = 0.0;
         double sourceOldY = 0.0;
         double sourceOldZ = 0.0;
         for (UUID id : group) {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null || !player.isAlive() || player.isCreative() || player.isSpectator()) {
               continue;
            }
            double[] last = lastPositions.get(id);
            ResourceKey<Level> lastDimension = lastDimensions.get(id);
            if (last == null || lastDimension == null || !lastDimension.equals(player.level().dimension())) {
               continue;
            }
            if (player.getVehicle() != null) {
               continue;
            }
            Long cooldown = followCooldowns.get(id);
            if (cooldown != null && cooldown > elapsedTicks) {
               continue;
            }
            double dx = player.getX() - last[0];
            double dy = player.getY() - last[1];
            double dz = player.getZ() - last[2];
            if (dx * dx + dy * dy + dz * dz > 20.0) {
               source = player;
               sourceOldX = last[0];
               sourceOldY = last[1];
               sourceOldZ = last[2];
               break;
            }
         }
         if (source == null) {
            continue;
         }
         double deltaX = source.getX() - sourceOldX;
         double deltaY = source.getY() - sourceOldY;
         double deltaZ = source.getZ() - sourceOldZ;
         for (UUID id : group) {
            if (id.equals(source.getUUID())) {
               continue;
            }
            ServerPlayer partner = server.getPlayerList().getPlayer(id);
            if (partner == null || !partner.isAlive() || partner.isCreative() || partner.isSpectator()) {
               continue;
            }
            if (partner.level() != source.level() || partner.getVehicle() != null) {
               continue;
            }
            double[] partnerLast = lastPositions.get(id);
            double baseX = partnerLast == null ? partner.getX() : partnerLast[0];
            double baseY = partnerLast == null ? partner.getY() : partnerLast[1];
            double baseZ = partnerLast == null ? partner.getZ() : partnerLast[2];
            partner.teleportTo(source.level(), baseX + deltaX, baseY + deltaY, baseZ + deltaZ, Set.of(), partner.getYRot(), partner.getXRot(), true);
            partner.setDeltaMovement(0.0, 0.0, 0.0);
            partner.fallDistance = 0.0;
            updateTrackedPosition(partner);
         }
         updateTrackedPosition(source);
         markFollowCooldown(group, 12L);
      }
   }

   private static void updateTrackedPositions(MinecraftServer server) {
      for (Set<UUID> group : connectedGroups) {
         for (UUID id : group) {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player != null) {
               updateTrackedPosition(player);
            }
         }
      }
   }

   private static void updateTrackedPosition(ServerPlayer player) {
      if (player == null) {
         return;
      }
      double[] stored = lastPositions.get(player.getUUID());
      if (stored == null) {
         stored = new double[3];
         lastPositions.put(player.getUUID(), stored);
      }
      stored[0] = player.getX();
      stored[1] = player.getY();
      stored[2] = player.getZ();
      lastDimensions.put(player.getUUID(), player.level().dimension());
   }

   /**
    * Teleports a player to a partner's position but nudges them sideways and upward so they never
    * spawn inside a block or exactly on top of another player (which causes suffocation).
    */
   private static void safeTeleport(ServerPlayer player, double x, double y, double z, float yRot, float xRot) {
      ServerLevel level = player.level();
      double tx = x;
      double ty = y;
      double tz = z;

      // Raise y until the target block is air (never spawn inside a block).
      int guard = 0;
      while (!isAirBlock(level, tx, ty, tz) && guard++ < 80) {
         ty += 1.0;
      }

      // Nudge sideways in a few small offsets so we don't share the exact block with the partner.
      double[][] offsets = {
         {0.5, 0.0}, {-0.5, 0.0}, {0.0, 0.5}, {0.0, -0.5}, {0.5, 0.5}, {-0.5, -0.5}, {1.0, 0.0}, {-1.0, 0.0}
      };
      boolean placed = false;
      for (double[] off : offsets) {
         double nx = tx + off[0];
         double nz = tz + off[1];
         if (isAirBlock(level, nx, ty, nz)) {
            tx = nx;
            tz = nz;
            placed = true;
            break;
         }
      }
      if (!placed) {
         tx += 0.5;
         tz += 0.5;
      }

      player.teleportTo(level, tx, ty, tz, Set.of(), yRot, xRot, true);
      player.fallDistance = 0.0f;
   }

   private static boolean isAirBlock(ServerLevel level, double x, double y, double z) {
      BlockPos pos = BlockPos.containing(x, y, z);
      BlockState state = level.getBlockState(pos);
      return !state.isSolid() && state.getCollisionShape(level, pos).isEmpty();
   }

   public static void markTeleportFollow(Set<UUID> group) {
      markFollowCooldown(group, 12L);
   }

   private static void markFollowCooldown(Set<UUID> group, long ticks) {
      if (group == null) {
         return;
      }
      long until = elapsedTicks + ticks;
      for (UUID id : group) {
         followCooldowns.put(id, until);
      }
   }

   private static void awardLinkAchievement(MinecraftServer server, Set<UUID> group, UUID onlyPlayer) {
      if (server == null || group == null || group.size() < 2) {
         return;
      }
      String path = group.size() == 2 ? "linked_pair" : group.size() == 3 ? "linked_trio" : "linked_quad";
      AdvancementHolder holder = server.getAdvancements().get(Identifier.fromNamespaceAndPath(TogetherForever.MOD_ID, path));
      if (holder == null) {
         return;
      }
      if (onlyPlayer != null) {
         ServerPlayer player = server.getPlayerList().getPlayer(onlyPlayer);
         if (player != null) {
            player.getAdvancements().award(holder, "link");
         }
         return;
      }
      for (UUID id : group) {
         ServerPlayer player = server.getPlayerList().getPlayer(id);
         if (player != null) {
            player.getAdvancements().award(holder, "link");
         }
      }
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
      state.unlinkLocked = unlinkLocked;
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
