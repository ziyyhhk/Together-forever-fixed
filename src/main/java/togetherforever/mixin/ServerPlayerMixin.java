package togetherforever.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import togetherforever.SharedInventoryManager;

@Mixin({ServerPlayer.class})
public class ServerPlayerMixin {
   @Inject(method = {"die"}, at = {@At("HEAD")})
   private void togetherForever$onDie(DamageSource damageSource, CallbackInfo ci) {
      SharedInventoryManager.beforePlayerDeath((ServerPlayer)(Object)this);
   }
}
