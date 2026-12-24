package togetherforever;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.network.protocol.game.ClientboundHurtAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

public final class SharedStatsManager {
   private static final Map<UUID, SharedStatsManager.PlayerState> lastStates = new HashMap<>();

   private SharedStatsManager() {
   }

   private record PlayerState(float health, int foodLevel, float saturation) {
   }

   public static boolean eligible(ServerPlayer player) {
      return player != null && player.isAlive() && !player.isCreative() && !player.isSpectator();
   }

   public static void tick(MinecraftServer server, int tickCounter) {
      if (tickCounter % 2 != 0) {
         return;
      }
      if (ChainManager.groups().isEmpty()) {
         lastStates.clear();
         return;
      }
      for (Set<UUID> group : ChainManager.groups()) {
         processGroup(server, group);
      }
   }

   public static void initializeGroup(MinecraftServer server, Set<UUID> group) {
      if (group == null) {
         return;
      }
      List<ServerPlayer> players = onlineMembers(server, group);
      if (players.isEmpty()) {
         return;
      }
      if (players.size() == 1) {
         ServerPlayer only = players.get(0);
         lastStates.put(only.getUUID(), current(only));
         return;
      }
      float minHealth = Float.MAX_VALUE;
      int minFood = 20;
      float minSaturation = 20.0F;
      for (ServerPlayer player : players) {
         minHealth = Math.min(minHealth, player.getHealth());
         minFood = Math.min(minFood, player.getFoodData().getFoodLevel());
         minSaturation = Math.min(minSaturation, player.getFoodData().getSaturationLevel());
      }
      for (ServerPlayer player : players) {
         applyState(player, minHealth, minFood, minSaturation, false);
         lastStates.put(player.getUUID(), new PlayerState(player.getHealth(), player.getFoodData().getFoodLevel(), player.getFoodData().getSaturationLevel()));
      }
   }

   public static void remove(UUID playerId) {
      lastStates.remove(playerId);
   }

   public static void clear() {
      lastStates.clear();
   }

   private static void processGroup(MinecraftServer server, Set<UUID> group) {
      List<ServerPlayer> players = onlineMembers(server, group);
      if (players.isEmpty()) {
         return;
      }
      if (players.size() == 1) {
         ServerPlayer only = players.get(0);
         lastStates.put(only.getUUID(), current(only));
         return;
      }
      for (ServerPlayer player : players) {
         if (!lastStates.containsKey(player.getUUID())) {
            initializeGroup(server, group);
            return;
         }
      }

      float healthDelta = 0.0F;
      int foodDelta = 0;
      float saturationDelta = 0.0F;
      boolean dirty = false;
      for (ServerPlayer player : players) {
         PlayerState prev = lastStates.get(player.getUUID());
         float hDelta = player.getHealth() - prev.health;
         int fDelta = player.getFoodData().getFoodLevel() - prev.foodLevel;
         float sDelta = player.getFoodData().getSaturationLevel() - prev.saturation;
         if (Math.abs(hDelta) > 0.001F || fDelta != 0 || Math.abs(sDelta) > 0.001F) {
            healthDelta += hDelta;
            foodDelta += fDelta;
            saturationDelta += sDelta;
            dirty = true;
         }
      }
      if (!dirty) {
         return;
      }

      boolean hurt = healthDelta < -0.1F;
      ServerPlayer deadPlayer = null;
      for (ServerPlayer player : players) {
         PlayerState prev = lastStates.get(player.getUUID());
         float newHealth = clamp(prev.health + healthDelta, 0.0F, player.getMaxHealth());
         int newFood = Math.max(0, Math.min(20, prev.foodLevel + foodDelta));
         float newSaturation = clamp(prev.saturation + saturationDelta, 0.0F, (float)newFood);
         boolean healthChanged = Math.abs(player.getHealth() - newHealth) > 0.01F;
         boolean foodChanged = player.getFoodData().getFoodLevel() != newFood;
         if (healthChanged) {
            player.setHealth(newHealth);
         }
         player.getFoodData().setFoodLevel(newFood);
         player.getFoodData().setSaturation(newSaturation);
         if (hurt && healthChanged) {
            player.hurtMarked = true;
            player.hurtTime = 10;
            player.hurtDuration = 10;
         }
         if (healthChanged || foodChanged) {
            player.connection.send(new ClientboundSetHealthPacket(player.getHealth(), newFood, newSaturation));
         }
         if (hurt && healthChanged) {
            player.connection.send(new ClientboundHurtAnimationPacket(player));
            player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.PLAYER_HURT, SoundSource.PLAYERS, 0.7F, 1.0F);
         }
         lastStates.put(player.getUUID(), new PlayerState(newHealth, newFood, newSaturation));
         if (newHealth <= 0.0F && deadPlayer == null) {
            deadPlayer = player;
         }
      }
      if (deadPlayer != null && deadPlayer.isAlive()) {
         deadPlayer.kill(deadPlayer.level());
      }
   }

   private static void applyState(ServerPlayer player, float health, int food, float saturation, boolean hurtFeedback) {
      float newHealth = clamp(health, 0.0F, player.getMaxHealth());
      int newFood = Math.max(0, Math.min(20, food));
      float newSaturation = clamp(saturation, 0.0F, (float)newFood);
      boolean healthChanged = Math.abs(player.getHealth() - newHealth) > 0.01F;
      boolean foodChanged = player.getFoodData().getFoodLevel() != newFood;
      if (healthChanged) {
         player.setHealth(newHealth);
      }
      player.getFoodData().setFoodLevel(newFood);
      player.getFoodData().setSaturation(newSaturation);
      if (healthChanged || foodChanged) {
         player.connection.send(new ClientboundSetHealthPacket(player.getHealth(), newFood, newSaturation));
      }
   }

   private static List<ServerPlayer> onlineMembers(MinecraftServer server, Set<UUID> group) {
      List<ServerPlayer> players = new ArrayList<>();
      for (UUID id : group) {
         ServerPlayer player = server.getPlayerList().getPlayer(id);
         if (eligible(player)) {
            players.add(player);
         }
      }
      return players;
   }

   private static SharedStatsManager.PlayerState current(ServerPlayer player) {
      return new PlayerState(player.getHealth(), player.getFoodData().getFoodLevel(), player.getFoodData().getSaturationLevel());
   }

   private static float clamp(float value, float min, float max) {
      return Math.max(min, Math.min(max, value));
   }
}
