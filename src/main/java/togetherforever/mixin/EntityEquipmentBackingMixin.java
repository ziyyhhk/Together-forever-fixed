package togetherforever.mixin;

import java.util.EnumMap;
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import togetherforever.EntityEquipmentBackingAccess;

@Mixin({EntityEquipment.class})
public class EntityEquipmentBackingMixin implements EntityEquipmentBackingAccess {
   @Shadow
   @Final
   @Mutable
   private EnumMap<EquipmentSlot, ItemStack> items;

   @Override
   public EnumMap<EquipmentSlot, ItemStack> togetherForever$getItems() {
      return this.items;
   }

   @Override
   public void togetherForever$setItems(EnumMap<EquipmentSlot, ItemStack> items) {
      this.items = items;
   }
}
