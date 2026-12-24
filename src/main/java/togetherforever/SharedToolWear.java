package togetherforever;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;

public final class SharedToolWear {
   private SharedToolWear() {
   }

   public static boolean isSameToolWithNewWear(ItemStack current, ItemStack previous) {
      return !current.isEmpty() && !previous.isEmpty() && current.isDamageableItem() && ItemStack.isSameItem(current, previous)
         ? ItemStack.isSameItemSameComponents(withoutWear(current), withoutWear(previous))
         : false;
   }

   private static ItemStack withoutWear(ItemStack stack) {
      ItemStack unworn = stack.copy();
      unworn.remove(DataComponents.DAMAGE);
      return unworn;
   }
}
