package togetherforever;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import net.minecraft.core.NonNullList;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

final class SharedInventoryBacking {
   private static final int[] EQUIPMENT_SLOTS = sortedEquipmentSlots();
   static final int SIZE = 36 + EQUIPMENT_SLOTS.length;

   private final NonNullList<ItemStack> items;
   private final EnumMap<EquipmentSlot, ItemStack> equipment;
   private final ItemStack[] refs = new ItemStack[SIZE];
   private final ItemStack[] sigRefs = new ItemStack[SIZE];
   private final int[] sigCounts = new int[SIZE];
   private final int[] sigDamage = new int[SIZE];

   private SharedInventoryBacking(NonNullList<ItemStack> items, EnumMap<EquipmentSlot, ItemStack> equipment) {
      this.items = items;
      this.equipment = equipment;
      this.refreshSignature();
   }

   private static int[] sortedEquipmentSlots() {
      int[] slots = Inventory.EQUIPMENT_SLOT_MAPPING.keySet().toIntArray();
      Arrays.sort(slots);
      return slots;
   }

   static SharedInventoryBacking fromSnapshot(List<ItemStack> source) {
      List<ItemStack> snapshot = normalizeSnapshot(source);
      NonNullList<ItemStack> items = NonNullList.withSize(36, ItemStack.EMPTY);
      EnumMap<EquipmentSlot, ItemStack> equipment = new EnumMap<>(EquipmentSlot.class);

      for (int slot = 0; slot < 36; slot++) {
         items.set(slot, snapshot.get(slot).copy());
      }

      for (int i = 0; i < EQUIPMENT_SLOTS.length; i++) {
         EquipmentSlot equipmentSlot = Inventory.EQUIPMENT_SLOT_MAPPING.get(EQUIPMENT_SLOTS[i]);
         ItemStack stack = snapshot.get(36 + i);
         if (!stack.isEmpty()) {
            equipment.put(equipmentSlot, stack.copy());
         }
      }

      return new SharedInventoryBacking(items, equipment);
   }

   static List<ItemStack> normalizeSnapshot(List<ItemStack> source) {
      List<ItemStack> result = new ArrayList<>(SIZE);
      for (int slot = 0; slot < SIZE; slot++) {
         result.add(slot < source.size() ? source.get(slot).copy() : ItemStack.EMPTY);
      }
      return result;
   }

   NonNullList<ItemStack> items() {
      return this.items;
   }

   EnumMap<EquipmentSlot, ItemStack> equipment() {
      return this.equipment;
   }

   List<ItemStack> snapshot() {
      ItemStack[] refs = this.snapshotRefs();
      List<ItemStack> result = new ArrayList<>(SIZE);
      for (ItemStack ref : refs) {
         result.add(ref.copy());
      }
      return result;
   }

   boolean observeChanges() {
      ItemStack[] refs = this.snapshotRefs();
      boolean same = true;
      for (int i = 0; i < SIZE; i++) {
         ItemStack stack = refs[i];
         if (stack != this.sigRefs[i]
            || stack.getCount() != this.sigCounts[i]
            || (stack.isEmpty() ? 0 : stack.getDamageValue()) != this.sigDamage[i]) {
            same = false;
            break;
         }
      }
      if (same) {
         return false;
      }
      this.storeSignature();
      return true;
   }

   private void refreshSignature() {
      this.snapshotRefs();
      this.storeSignature();
   }

   private void storeSignature() {
      System.arraycopy(this.refs, 0, this.sigRefs, 0, SIZE);
      for (int i = 0; i < SIZE; i++) {
         ItemStack stack = this.refs[i];
         this.sigCounts[i] = stack.getCount();
         this.sigDamage[i] = stack.isEmpty() ? 0 : stack.getDamageValue();
      }
   }

   private ItemStack[] snapshotRefs() {
      for (int i = 0; i < 36; i++) {
         this.refs[i] = this.items.get(i);
      }
      for (int i = 0; i < EQUIPMENT_SLOTS.length; i++) {
         EquipmentSlot slot = Inventory.EQUIPMENT_SLOT_MAPPING.get(EQUIPMENT_SLOTS[i]);
         this.refs[36 + i] = this.equipment.getOrDefault(slot, ItemStack.EMPTY);
      }
      return this.refs;
   }
}
