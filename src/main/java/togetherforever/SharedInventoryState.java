package togetherforever;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Map.Entry;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

public class SharedInventoryState extends SavedData {
   private final Map<UUID, List<ItemStack>> groupInventories = new HashMap<>();
   private final Map<UUID, List<ItemStack>> pendingInventories = new HashMap<>();
   public static final Codec<SharedInventoryState> CODEC = RecordCodecBuilder.create(
      instance -> instance.group(
            SharedInventoryState.InventoryEntry.CODEC.listOf().optionalFieldOf("groups", List.of()).forGetter(state -> entries(state.groupInventories)),
            SharedInventoryState.InventoryEntry.CODEC.listOf().optionalFieldOf("pending", List.of()).forGetter(state -> entries(state.pendingInventories))
         )
         .apply(instance, SharedInventoryState::new)
   );
   public static final SavedDataType<SharedInventoryState> TYPE = new SavedDataType(
      Identifier.fromNamespaceAndPath("togetherforever", "togetherforever_shared_inventories"), SharedInventoryState::new, CODEC, null
   );

   public SharedInventoryState() {
   }

   private SharedInventoryState(List<SharedInventoryState.InventoryEntry> groups, List<SharedInventoryState.InventoryEntry> pending) {
      groups.forEach(entry -> this.groupInventories.put(entry.id(), copy(entry.slots())));
      pending.forEach(entry -> this.pendingInventories.put(entry.id(), copy(entry.slots())));
   }

   public static SharedInventoryState getServerState(ServerLevel level) {
      return (SharedInventoryState)level.getServer().overworld().getDataStorage().computeIfAbsent(TYPE);
   }

   public List<ItemStack> getGroupInventory(UUID groupId) {
      List<ItemStack> snapshot = this.groupInventories.get(groupId);
      return snapshot == null ? null : copy(snapshot);
   }

   public void putGroupInventory(UUID groupId, List<ItemStack> snapshot) {
      this.groupInventories.put(groupId, copy(snapshot));
      this.setDirty();
   }

   public void removeGroupInventory(UUID groupId) {
      if (this.groupInventories.remove(groupId) != null) {
         this.setDirty();
      }
   }

   public List<ItemStack> takePendingInventory(UUID playerId) {
      List<ItemStack> snapshot = this.pendingInventories.remove(playerId);
      if (snapshot == null) {
         return null;
      }
      this.setDirty();
      return copy(snapshot);
   }

   public void putPendingInventory(UUID playerId, List<ItemStack> snapshot) {
      this.pendingInventories.put(playerId, copy(snapshot));
      this.setDirty();
   }

   public void removePendingInventory(UUID playerId) {
      if (this.pendingInventories.remove(playerId) != null) {
         this.setDirty();
      }
   }

   private static List<SharedInventoryState.InventoryEntry> entries(Map<UUID, List<ItemStack>> inventories) {
      List<SharedInventoryState.InventoryEntry> entries = new ArrayList<>();
      inventories.entrySet()
         .stream()
         .sorted(Entry.comparingByKey())
         .forEach(entry -> entries.add(new SharedInventoryState.InventoryEntry(entry.getKey(), copy(entry.getValue()))));
      return entries;
   }

   private static List<ItemStack> copy(List<ItemStack> source) {
      List<ItemStack> result = new ArrayList<>(source.size());
      for (ItemStack stack : source) {
         result.add(stack.copy());
      }
      return result;
   }

   private record InventoryEntry(UUID id, List<ItemStack> slots) {
      private static final Codec<SharedInventoryState.InventoryEntry> CODEC = RecordCodecBuilder.create(
         instance -> instance.group(
               UUIDUtil.CODEC.fieldOf("id").forGetter(SharedInventoryState.InventoryEntry::id),
               ItemStack.OPTIONAL_CODEC.listOf().fieldOf("slots").forGetter(SharedInventoryState.InventoryEntry::slots)
            )
            .apply(instance, SharedInventoryState.InventoryEntry::new)
      );
   }
}
