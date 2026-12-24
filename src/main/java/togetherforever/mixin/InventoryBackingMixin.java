package togetherforever.mixin;

import net.minecraft.core.NonNullList;
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import togetherforever.InventoryBackingAccess;

@Mixin({Inventory.class})
public class InventoryBackingMixin implements InventoryBackingAccess {
   @Shadow
   @Final
   @Mutable
   private NonNullList<ItemStack> items;
   @Shadow
   @Final
   private EntityEquipment equipment;

   @Override
   public NonNullList<ItemStack> togetherForever$getItems() {
      return this.items;
   }

   @Override
   public void togetherForever$setItems(NonNullList<ItemStack> items) {
      this.items = items;
   }

   @Override
   public EntityEquipment togetherForever$getEquipment() {
      return this.equipment;
   }
}
