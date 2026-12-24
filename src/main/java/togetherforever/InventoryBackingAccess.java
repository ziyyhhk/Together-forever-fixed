package togetherforever;

import net.minecraft.core.NonNullList;
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.item.ItemStack;

public interface InventoryBackingAccess {
   NonNullList<ItemStack> togetherForever$getItems();

   void togetherForever$setItems(NonNullList<ItemStack> items);

   EntityEquipment togetherForever$getEquipment();
}
