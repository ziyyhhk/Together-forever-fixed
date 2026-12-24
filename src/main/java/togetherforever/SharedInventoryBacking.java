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
   private ItemStack[] sigRefs;
   private int[] sigCounts;
   private int[] sigDamage;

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
      if (this.sigRefs != null) {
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
      }
      this.storeSignature(refs);
      return true;
   }

   private void refreshSignature() {
      this.storeSignature(this.snapshotRefs());
   }

   private void storeSignature(ItemStack[] refs) {
      this.sigRefs = refs;
      this.sigCounts = new int[SIZE];
      this.sigDamage = new int[SIZE];
      for (int i = 0; i < SIZE; i++) {
         this.sigCounts[i] = refs[i].getCount();
         this.sigDamage[i] = refs[i].isEmpty() ? 0 : refs[i].getDamageValue();
      }
   }

   private ItemStack[] snapshotRefs() {
      ItemStack[] refs = new ItemStack[SIZE];
      for (int i = 0; i < 36; i++) {
         refs[i] = this.items.get(i);
      }
      for (int i = 0; i < EQUIPMENT_SLOTS.length; i++) {
         EquipmentSlot slot = Inventory.EQUIPMENT_SLOT_MAPPING.get(EQUIPMENT_SLOTS[i]);
         refs[36 + i] = this.equipment.getOrDefault(slot, ItemStack.EMPTY);
      }
      return refs;
   }
}
