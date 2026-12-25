package togetherforever;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

public final class SharedInventoryManager {
   private static final Map<UUID, SharedInventoryBacking> activeBackings = new HashMap<>();
   private static final Map<UUID, UUID> playerToGroup = new HashMap<>();

   private SharedInventoryManager() {
   }

   public static boolean eligible(ServerPlayer player) {
      return player != null && !player.isCreative() && !player.isSpectator();
   }

   public static void onServerStarted(ServerLevel level) {
      activeBackings.clear();
      playerToGroup.clear();
   }

   public static void onServerStopping(ServerLevel level) {
      SharedInventoryState state = SharedInventoryState.getServerState(level);
      activeBackings.forEach((groupId, backing) -> state.putGroupInventory(groupId, backing.snapshot()));
      activeBackings.clear();
      playerToGroup.clear();
   }

   public static void onJoin(ServerPlayer player) {
      if (player == null) {
         return;
      }
      ServerLevel level = player.level();
      SharedInventoryState state = SharedInventoryState.getServerState(level);
      if (!eligible(player)) {
         playerToGroup.remove(player.getUUID());
         List<ItemStack> pending = state.takePendingInventory(player.getUUID());
         if (pending != null) {
            applyPrivate(player, pending);
         }
         return;
      }

      Set<UUID> group = ChainManager.groupOf(player.getUUID());
      if (group == null || group.size() < 2) {
         List<ItemStack> pending = state.takePendingInventory(player.getUUID());
         if (pending != null) {
            applyPrivate(player, pending);
         } else {
            playerToGroup.remove(player.getUUID());
         }
         return;
      }

      UUID gid = groupId(group);
      SharedInventoryBacking backing = getBacking(level, gid);
      List<ItemStack> pending = state.takePendingInventory(player.getUUID());
      if (backing == null) {
         List<ItemStack> seed = pending;
         if (seed == null) {
            ServerPlayer seedPlayer = firstOnlineEligible(level, group);
            if (seedPlayer == null) {
               seedPlayer = player;
            }
            seed = snapshot(seedPlayer.getInventory());
         }
         createBacking(level, group, seed, Set.of());
      } else if (pending != null) {
         createBacking(level, group, mergeSnapshots(List.of(backing.snapshot(), pending), player), Set.of());
      } else {
         attach(player, gid, backing);
      }
   }

   public static void onRespawn(ServerPlayer player) {
      onJoin(player);
   }

   public static void onDisconnect(ServerPlayer player) {
      if (player == null) {
         return;
      }
      UUID gid = playerToGroup.remove(player.getUUID());
      if (gid != null) {
         SharedInventoryBacking backing = activeBackings.get(gid);
         if (backing != null) {
            SharedInventoryState.getServerState(player.level()).putGroupInventory(gid, backing.snapshot());
         }
      }
   }

   public static void beforePlayerDeath(ServerPlayer player) {
      if (!eligible(player)) {
         return;
      }
      UUID gid = playerToGroup.get(player.getUUID());
      if (gid == null) {
         return;
      }
      Set<UUID> group = ChainManager.groupOf(player.getUUID());
      if (group == null || group.size() < 2) {
         return;
      }
      ServerLevel level = player.level();
      boolean allOnlineEligible = true;
      for (UUID id : group) {
         ServerPlayer member = level.getServer().getPlayerList().getPlayer(id);
         if (!eligible(member)) {
            allOnlineEligible = false;
            break;
         }
      }
      if (!allOnlineEligible) {
         applyPrivate(player, emptySnapshot());
      }
   }

   public static void onChainAdded(ServerLevel level, List<Set<UUID>> before, List<Set<UUID>> after, PlayerChain chain) {
      Set<UUID> merged = findGroupIn(after, chain.player1);
      if (merged == null || merged.size() < 2) {
         return;
      }
      Set<UUID> group1 = findGroupIn(before, chain.player1);
      Set<UUID> group2 = findGroupIn(before, chain.player2);
      if (group1 != null && group1.equals(group2)) {
         ensureGroupBacking(level, merged);
         return;
      }

      List<Set<UUID>> sourceGroups = new ArrayList<>();
      Set<UUID> covered = new HashSet<>();
      for (Set<UUID> group : before) {
         if (!disjoint(group, merged)) {
            sourceGroups.add(group);
            covered.addAll(group);
         }
      }
      for (UUID member : merged) {
         if (!covered.contains(member)) {
            sourceGroups.add(Set.of(member));
         }
      }
      sourceGroups.sort(Comparator.comparing(SharedInventoryManager::groupId));

      List<List<ItemStack>> sources = new ArrayList<>();
      SharedInventoryState state = SharedInventoryState.getServerState(level);
      for (Set<UUID> sourceGroup : sourceGroups) {
         List<ItemStack> source = null;
         if (sourceGroup.size() > 1) {
            source = snapshotForGroup(level, sourceGroup);
            if (source != null) {
               removeGroup(level, groupId(sourceGroup));
            }
         } else {
            UUID playerId = sourceGroup.iterator().next();
            source = state.takePendingInventory(playerId);
            if (source == null) {
               ServerPlayer member = level.getServer().getPlayerList().getPlayer(playerId);
               if (eligible(member)) {
                  source = snapshot(member.getInventory());
               }
            }
         }
         if (source != null) {
            sources.add(source);
         }
      }

      ServerPlayer overflowTarget = level.getServer().getPlayerList().getPlayer(chain.player1);
      if (!eligible(overflowTarget)) {
         overflowTarget = firstOnlineEligible(level, merged);
      }
      createBacking(level, merged, mergeSnapshots(sources, overflowTarget), Set.of());
   }

   public static void onChainRemoved(ServerLevel level, List<Set<UUID>> before, List<Set<UUID>> after, PlayerChain chain, ServerPlayer excludedPlayer) {
      Set<UUID> oldGroup = findGroupIn(before, chain.player1);
      if (oldGroup == null || !oldGroup.contains(chain.player2)) {
         return;
      }
      List<Set<UUID>> components = componentsForMembers(after, oldGroup);
      if (components.size() == 1 && components.get(0).equals(oldGroup)) {
         return;
      }

      List<ItemStack> shared = snapshotForGroup(level, oldGroup);
      if (shared == null) {
         shared = emptySnapshot();
      }
      removeGroup(level, groupId(oldGroup));
      Set<UUID> excluded = excludedPlayer == null ? Set.of() : Set.of(excludedPlayer.getUUID());
      List<List<ItemStack>> partitions = partition(shared, components, excluded);
      SharedInventoryState state = SharedInventoryState.getServerState(level);

      for (int i = 0; i < components.size(); i++) {
         Set<UUID> component = components.get(i);
         List<ItemStack> inventory = partitions.get(i);
         for (UUID member : component) {
            state.removePendingInventory(member);
         }
         if (component.size() > 1) {
            // Everyone still linked in this component shares the new backing,
            // including the player who cut one link but remains linked to others.
            // Leaving that player on the removed group's old lists duplicated items.
            createBacking(level, component, inventory, Set.of());
         } else {
            UUID playerId = component.iterator().next();
            ServerPlayer member = level.getServer().getPlayerList().getPlayer(playerId);
            if (eligible(member)) {
               // Detach singleton components from the removed shared lists too.
               // The cutter keeps only the tool handled by the interaction code
               // plus any returned lead, instead of a second copy of everything.
               applyPrivate(member, inventory);
            } else {
               state.putPendingInventory(playerId, inventory);
            }
         }
      }
   }

   public static void tick(MinecraftServer server, int tickCounter) {
      if (tickCounter % 10 != 0 || activeBackings.isEmpty()) {
         return;
      }
      ServerLevel level = server.overworld();
      SharedInventoryState state = SharedInventoryState.getServerState(level);
      for (Map.Entry<UUID, SharedInventoryBacking> entry : activeBackings.entrySet()) {
         if (entry.getValue().observeChanges()) {
            state.putGroupInventory(entry.getKey(), entry.getValue().snapshot());
         }
      }
   }

   private static void ensureGroupBacking(ServerLevel level, Set<UUID> group) {
      UUID gid = groupId(group);
      SharedInventoryBacking backing = getBacking(level, gid);
      if (backing == null) {
         ServerPlayer seedPlayer = firstOnlineEligible(level, group);
         List<ItemStack> seed = seedPlayer == null ? emptySnapshot() : snapshot(seedPlayer.getInventory());
         createBacking(level, group, seed, Set.of());
      } else {
         bindOnlineMembers(level, group, gid, backing, Set.of());
      }
   }

   private static SharedInventoryBacking createBacking(ServerLevel level, Set<UUID> group, List<ItemStack> snapshot, Set<UUID> excluded) {
      UUID gid = groupId(group);
      SharedInventoryBacking backing = SharedInventoryBacking.fromSnapshot(snapshot);
      activeBackings.put(gid, backing);
      SharedInventoryState state = SharedInventoryState.getServerState(level);
      state.putGroupInventory(gid, backing.snapshot());
      for (UUID member : group) {
         if (!excluded.contains(member)) {
            state.removePendingInventory(member);
         }
      }
      bindOnlineMembers(level, group, gid, backing, excluded);
      return backing;
   }

   private static void bindOnlineMembers(ServerLevel level, Set<UUID> group, UUID gid, SharedInventoryBacking backing, Set<UUID> excluded) {
      for (UUID playerId : group) {
         if (!excluded.contains(playerId)) {
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(playerId);
            if (eligible(player)) {
               attach(player, gid, backing);
            }
         }
      }
   }

   private static void attach(ServerPlayer player, UUID gid, SharedInventoryBacking backing) {
      InventoryBackingAccess inventory = (InventoryBackingAccess)player.getInventory();
      EntityEquipmentBackingAccess equipment = (EntityEquipmentBackingAccess)inventory.togetherForever$getEquipment();
      inventory.togetherForever$setItems(backing.items());
      equipment.togetherForever$setItems(backing.equipment());
      playerToGroup.put(player.getUUID(), gid);
      broadcastInventory(player);
   }

   private static void applyPrivate(ServerPlayer player, List<ItemStack> snapshot) {
      SharedInventoryBacking privateBacking = SharedInventoryBacking.fromSnapshot(snapshot);
      InventoryBackingAccess inventory = (InventoryBackingAccess)player.getInventory();
      EntityEquipmentBackingAccess equipment = (EntityEquipmentBackingAccess)inventory.togetherForever$getEquipment();
      inventory.togetherForever$setItems(privateBacking.items());
      equipment.togetherForever$setItems(privateBacking.equipment());
      playerToGroup.remove(player.getUUID());
      broadcastInventory(player);
   }

   private static SharedInventoryBacking getBacking(ServerLevel level, UUID gid) {
      SharedInventoryBacking backing = activeBackings.get(gid);
      if (backing != null) {
         return backing;
      }
      List<ItemStack> stored = SharedInventoryState.getServerState(level).getGroupInventory(gid);
      if (stored == null) {
         return null;
      }
      backing = SharedInventoryBacking.fromSnapshot(stored);
      activeBackings.put(gid, backing);
      return backing;
   }

   private static List<ItemStack> snapshotForGroup(ServerLevel level, Set<UUID> group) {
      UUID gid = groupId(group);
      SharedInventoryBacking backing = getBacking(level, gid);
      if (backing != null) {
         return backing.snapshot();
      }
      ServerPlayer seed = firstOnlineEligible(level, group);
      if (seed == null) {
         return null;
      }
      List<ItemStack> snapshot = snapshot(seed.getInventory());
      SharedInventoryState.getServerState(level).putGroupInventory(gid, snapshot);
      return snapshot;
   }

   private static void removeGroup(ServerLevel level, UUID gid) {
      activeBackings.remove(gid);
      SharedInventoryState.getServerState(level).removeGroupInventory(gid);
      playerToGroup.entrySet().removeIf(entry -> entry.getValue().equals(gid));
   }

   private static List<ItemStack> mergeSnapshots(List<List<ItemStack>> sources, ServerPlayer overflowTarget) {
      if (sources.isEmpty()) {
         return emptySnapshot();
      }
      List<ItemStack> merged = SharedInventoryBacking.normalizeSnapshot(sources.get(0));
      for (int i = 1; i < sources.size(); i++) {
         List<ItemStack> normalized = SharedInventoryBacking.normalizeSnapshot(sources.get(i));
         for (int slot = 0; slot < normalized.size(); slot++) {
            ItemStack stack = normalized.get(slot);
            if (stack.isEmpty()) {
               continue;
            }
            ItemStack remainder;
            if (slot >= 36 && merged.get(slot).isEmpty()) {
               merged.set(slot, stack.copy());
               continue;
            }
            remainder = addToNormalInventory(merged, stack);
            if (!remainder.isEmpty()) {
               dropOverflow(overflowTarget, remainder);
            }
         }
      }
      return merged;
   }

   private static ItemStack addToNormalInventory(List<ItemStack> inventory, ItemStack source) {
      ItemStack remainder = source.copy();
      for (int slot = 0; slot < 36; slot++) {
         ItemStack existing = inventory.get(slot);
         if (ItemStack.isSameItemSameComponents(existing, remainder)) {
            int transfer = Math.min(existing.getMaxStackSize() - existing.getCount(), remainder.getCount());
            if (transfer > 0) {
               existing.grow(transfer);
               remainder.shrink(transfer);
               if (remainder.isEmpty()) {
                  return ItemStack.EMPTY;
               }
            }
         }
      }
      for (int slot = 0; slot < 36; slot++) {
         if (inventory.get(slot).isEmpty()) {
            inventory.set(slot, remainder.copy());
            return ItemStack.EMPTY;
         }
      }
      return remainder;
   }

   private static void dropOverflow(ServerPlayer player, ItemStack stack) {
      if (player == null || stack.isEmpty()) {
         return;
      }
      ItemEntity itemEntity = player.drop(stack.copy(), false);
      if (itemEntity != null) {
         itemEntity.setNoPickUpDelay();
         itemEntity.setThrower(player);
      }
   }

   private static List<ItemStack> snapshot(Inventory inventory) {
      List<ItemStack> snapshot = new ArrayList<>(inventory.getContainerSize());
      for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
         snapshot.add(inventory.getItem(slot).copy());
      }
      return SharedInventoryBacking.normalizeSnapshot(snapshot);
   }

   private static List<ItemStack> emptySnapshot() {
      return SharedInventoryBacking.normalizeSnapshot(List.of());
   }

   private static List<List<ItemStack>> partition(List<ItemStack> shared, List<Set<UUID>> components, Set<UUID> excluded) {
      List<List<ItemStack>> results = new ArrayList<>();
      List<Integer> recipients = new ArrayList<>();
      for (int i = 0; i < components.size(); i++) {
         results.add(emptySnapshot());
         if (!excluded.containsAll(components.get(i))) {
            recipients.add(i);
         }
      }
      if (recipients.isEmpty()) {
         return results;
      }
      List<ItemStack> normalized = SharedInventoryBacking.normalizeSnapshot(shared);
      int recipientIndex = 0;
      for (int slot = 0; slot < normalized.size(); slot++) {
         ItemStack stack = normalized.get(slot);
         if (!stack.isEmpty()) {
            int target = recipients.get(recipientIndex);
            results.get(target).set(slot, stack.copy());
            recipientIndex = (recipientIndex + 1) % recipients.size();
         }
      }
      return results;
   }

   private static List<Set<UUID>> componentsForMembers(List<Set<UUID>> groups, Set<UUID> members) {
      List<Set<UUID>> result = new ArrayList<>();
      Set<UUID> covered = new HashSet<>();
      for (Set<UUID> group : groups) {
         if (!disjoint(group, members)) {
            Set<UUID> component = new HashSet<>(group);
            component.retainAll(members);
            result.add(Set.copyOf(component));
            covered.addAll(component);
         }
      }
      for (UUID member : members) {
         if (!covered.contains(member)) {
            result.add(Set.of(member));
         }
      }
      result.sort(Comparator.comparing(SharedInventoryManager::groupId));
      return result;
   }

   private static void broadcastInventory(ServerPlayer player) {
      player.inventoryMenu.broadcastFullState();
      if (player.containerMenu != player.inventoryMenu) {
         player.containerMenu.broadcastFullState();
      }
   }

   private static ServerPlayer firstOnlineEligible(ServerLevel level, Set<UUID> group) {
      List<UUID> sorted = new ArrayList<>(group);
      sorted.sort(Comparator.naturalOrder());
      for (UUID id : sorted) {
         ServerPlayer player = level.getServer().getPlayerList().getPlayer(id);
         if (eligible(player)) {
            return player;
         }
      }
      return null;
   }

   private static Set<UUID> findGroupIn(List<Set<UUID>> groups, UUID playerId) {
      for (Set<UUID> group : groups) {
         if (group.contains(playerId)) {
            return group;
         }
      }
      return null;
   }

   private static UUID groupId(Set<UUID> group) {
      return group.stream().min(UUID::compareTo).orElseThrow();
   }

   private static boolean disjoint(Set<UUID> first, Set<UUID> second) {
      for (UUID value : first) {
         if (second.contains(value)) {
            return false;
         }
      }
      return true;
   }
}
