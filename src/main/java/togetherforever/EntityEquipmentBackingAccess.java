package togetherforever;

import java.util.EnumMap;
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

public interface EntityEquipmentBackingAccess {
   EnumMap<EquipmentSlot, ItemStack> togetherForever$getItems();

   void togetherForever$setItems(EnumMap<EquipmentSlot, ItemStack> items);
}
