package togetherforever.mixin;

import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import togetherforever.ChainManager;

@Mixin({ThrownEnderpearl.class})
public abstract class ThrownEnderpearlMixin {
   @Inject(at = {@At("TAIL")}, method = {"onHit"})
   private void togetherForever$onPearlTeleport(HitResult result, CallbackInfo ci) {
      ThrownEnderpearl pearl = (ThrownEnderpearl)(Object)this;
      if (!(pearl.getOwner() instanceof ServerPlayer player)) {
         return;
      }
      Set<UUID> group = ChainManager.groupOf(player.getUUID());
      if (group == null) {
         return;
      }
      ChainManager.markTeleportFollow(group);
      for (UUID id : group) {
         if (id.equals(player.getUUID())) {
            continue;
         }
         ServerPlayer partner = player.level().getServer().getPlayerList().getPlayer(id);
         if (partner != null && partner.isAlive() && partner.level() == player.level()) {
            partner.teleportTo(player.getX(), player.getY(), player.getZ());
            partner.setDeltaMovement(0.0, 0.0, 0.0);
            partner.fallDistance = 0.0;
         }
      }
   }
}
