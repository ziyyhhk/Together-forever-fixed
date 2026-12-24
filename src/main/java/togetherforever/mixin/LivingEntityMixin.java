package togetherforever.mixin;

import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import togetherforever.ChainManager;

@Mixin({LivingEntity.class})
public abstract class LivingEntityMixin {
   @Inject(method = {"decreaseAirSupply"}, at = {@At("HEAD")}, cancellable = true)
   private void togetherForever$onDecreaseAirSupply(int air, CallbackInfoReturnable<Integer> cir) {
      Entity entity = (Entity)(Object)this;
      if (!(entity instanceof ServerPlayer player)) {
         return;
      }
      Set<UUID> group = ChainManager.groupOf(player.getUUID());
      if (group == null) {
         return;
      }
      for (UUID id : group) {
         if (id.equals(player.getUUID())) {
            continue;
         }
         ServerPlayer partner = player.level().getServer().getPlayerList().getPlayer(id);
         if (partner != null && (!partner.isUnderWater() || partner.hasEffect(MobEffects.WATER_BREATHING))) {
            cir.setReturnValue(Math.min(300, air + 4));
            return;
         }
      }
   }
}
