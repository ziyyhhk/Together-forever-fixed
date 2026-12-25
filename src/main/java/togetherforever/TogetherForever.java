package togetherforever;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

public class TogetherForever implements ModInitializer {
   public static final String MOD_ID = "together-forever";

   public void onInitialize() {
      PayloadTypeRegistry.clientboundPlay().register(ChainPayload.TYPE, ChainPayload.CODEC);
      PayloadTypeRegistry.clientboundPlay().register(ChainBreakPayload.TYPE, ChainBreakPayload.CODEC);
      PayloadTypeRegistry.clientboundPlay().register(ChainResetPayload.TYPE, ChainResetPayload.CODEC);
      PayloadTypeRegistry.clientboundPlay().register(RemoteCursorPayload.TYPE, RemoteCursorPayload.CODEC);
      PayloadTypeRegistry.serverboundPlay().register(CursorPayload.TYPE, CursorPayload.CODEC);
      ChainManager.register();
      CursorSync.register();
      AdminCommands.register();

      ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
         SharedInventoryManager.onJoin(handler.player);
         server.execute(() -> ChainManager.onPlayerJoin(handler.player));
      });
      ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
         SharedInventoryManager.onDisconnect(handler.player);
         SharedStatsManager.remove(handler.player.getUUID());
         CursorSync.onDisconnect(handler.player.getUUID());
         ChainManager.onDisconnect(handler.player.getUUID());
      });
      UseItemCallback.EVENT.register((player, world, hand) -> {
         if (!world.isClientSide() && player instanceof ServerPlayer actor) {
            boostGroupFromRocket(actor, hand);
         }
         return InteractionResult.PASS;
      });
      ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, origin, destination) -> ChainManager.onDimensionChange(player, destination));
      ServerLivingEntityEvents.AFTER_DEATH.register((entity, damageSource) -> {
         if (entity instanceof ServerPlayer player) {
            ChainManager.onPlayerDeath(player);
         }
      });
      ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> ChainManager.onPlayerRespawn(newPlayer));

      UseEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
         if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
         }
         ItemStack stack = player.getItemInHand(hand);
         boolean isLead = stack.is(Items.LEAD);
         boolean isShears = stack.is(Items.SHEARS);
         boolean isLavaBucket = stack.is(Items.LAVA_BUCKET);
         boolean isEmptyHand = stack.isEmpty();
         if (!isLead && !isShears && !isLavaBucket && !isEmptyHand) {
            return InteractionResult.PASS;
         }
         if (world.isClientSide()) {
            return !isEmptyHand && entity instanceof Player ? InteractionResult.SUCCESS : InteractionResult.PASS;
         }
         if (!(player instanceof ServerPlayer actor) || !(entity instanceof ServerPlayer target)) {
            return InteractionResult.PASS;
         }
         if (actor.getUUID().equals(target.getUUID())) {
            actor.sendSystemMessage(Component.literal("You can't lead yourself."));
            return InteractionResult.FAIL;
         }
         if (actor.isSpectator() || target.isSpectator()) {
            actor.sendSystemMessage(Component.literal("Spectators can't be led."));
            return InteractionResult.FAIL;
         }

         if (isEmptyHand) {
            PlayerChain piggyChain = ChainManager.findChain(actor.getUUID(), target.getUUID());
            if (piggyChain == null) {
               return InteractionResult.PASS;
            }
            if (actor.getVehicle() == target) {
               actor.stopRiding();
               actor.sendSystemMessage(Component.literal("You hopped off " + target.getName().getString() + "."));
               actor.swing(hand);
               return InteractionResult.SUCCESS;
            }
            if (!target.isCrouching()) {
               return InteractionResult.PASS;
            }
            if (actor.getVehicle() != null || target.isVehicle() || !target.getPassengers().isEmpty()) {
               actor.sendSystemMessage(Component.literal("That piggyback spot is taken."));
               return InteractionResult.FAIL;
            }
            if (actor.startRiding(target, true, true)) {
               target.sendSystemMessage(Component.literal(actor.getName().getString() + " climbed on your back. They hop off with Shift or Jump."));
               actor.sendSystemMessage(Component.literal("Piggyback! Shift or Jump hops off."));
               actor.swing(hand);
               return InteractionResult.SUCCESS;
            }
            return InteractionResult.FAIL;
         }

         if (isLead) {
            if (actor.level() != target.level()) {
               actor.sendSystemMessage(Component.literal("You must be in the same dimension to link with a lead."));
               return InteractionResult.FAIL;
            }
            if (ChainManager.findChain(actor.getUUID(), target.getUUID()) != null) {
               actor.sendSystemMessage(Component.literal("You are already linked to " + target.getName().getString() + "."));
               return InteractionResult.FAIL;
            }
            PlayerChain chain = new PlayerChain(actor.getUUID(), target.getUUID());
            boolean consumedLead = false;
            if (!actor.isCreative()) {
               // Spend the lead before addChain merges inventories. Shrinking
               // after the merge hit the old stack object and left a copy behind.
               stack.shrink(1);
               consumedLead = true;
               if (stack.isEmpty()) {
                  actor.setItemInHand(hand, ItemStack.EMPTY);
               }
            }
            if (!ChainManager.addChain(actor.level(), chain)) {
               if (consumedLead) {
                  ItemStack replacement = new ItemStack(Items.LEAD);
                  if (!actor.getInventory().add(replacement)) {
                     actor.drop(replacement, false);
                  }
               }
               actor.sendSystemMessage(Component.literal("Could not create that lead link."));
               return InteractionResult.FAIL;
            }
            world.playSound(null, actor.getX(), actor.getY(), actor.getZ(), SoundEvents.LEAD_TIED, SoundSource.PLAYERS, 1.0F, 1.0F);
            actor.sendSystemMessage(Component.literal("Linked to " + target.getName().getString() + " with a lead. Stay within " + (int)PlayerChain.LINK_LENGTH + " blocks!"));
            target.sendSystemMessage(Component.literal("Linked to " + actor.getName().getString() + " with a lead. Stay within " + (int)PlayerChain.LINK_LENGTH + " blocks!"));
            actor.swing(hand);
            return InteractionResult.SUCCESS;
         }

         PlayerChain existing = ChainManager.findChain(actor.getUUID(), target.getUUID());
         if (existing == null) {
            return InteractionResult.PASS;
         }
         if (ChainManager.isUnlinkLocked() && !Commands.LEVEL_GAMEMASTERS.check(actor.permissions())) {
            actor.sendSystemMessage(Component.literal("Leads are locked by an admin. Only admins can unlink right now."));
            return InteractionResult.FAIL;
         }
         ItemStack tool = stack.copy();
         if (!actor.isCreative()) {
            // Take the tool out of the shared snapshot before the split. Leaving
            // it in copied it to the other side while the cutter kept the old list.
            actor.setItemInHand(hand, ItemStack.EMPTY);
         }
         boolean removed = ChainManager.removeChain(actor.level(), existing, actor);
         if (!removed) {
            if (!actor.isCreative()) {
               actor.setItemInHand(hand, tool);
            }
            return InteractionResult.FAIL;
         }
         if (!actor.isCreative()) {
            if (isShears) {
               actor.setItemInHand(hand, tool);
               tool.hurtAndBreak(1, actor, hand);
               ItemStack lead = new ItemStack(Items.LEAD);
               if (!actor.getInventory().add(lead)) {
                  actor.drop(lead, false);
               }
            } else {
               actor.setItemInHand(hand, new ItemStack(Items.BUCKET));
            }
         }
         world.playSound(null, actor.getX(), actor.getY(), actor.getZ(), isShears ? SoundEvents.SHEARS_SNIP : SoundEvents.LAVA_EXTINGUISH, SoundSource.PLAYERS, 1.0F, 1.0F);
         world.playSound(null, actor.getX(), actor.getY(), actor.getZ(), SoundEvents.LEAD_UNTIED, SoundSource.PLAYERS, 1.0F, 1.0F);
         actor.sendSystemMessage(Component.literal("Lead cut. You are no longer chained to " + target.getName().getString() + "."));
         target.sendSystemMessage(Component.literal("Lead cut. You are no longer chained to " + actor.getName().getString() + "."));
         actor.swing(hand);
         return InteractionResult.SUCCESS;
      });
   }

   private static void boostGroupFromRocket(ServerPlayer actor, InteractionHand hand) {
      if (!actor.isFallFlying() || !actor.getItemInHand(hand).is(Items.FIREWORK_ROCKET)) {
         return;
      }
      java.util.Set<java.util.UUID> group = ChainManager.groupOf(actor.getUUID());
      if (group == null || group.size() < 2) {
         return;
      }
      Vec3 look = actor.getLookAngle();
      if (look.lengthSqr() < 1.0E-6) {
         return;
      }
      look = look.normalize();
      for (java.util.UUID id : group) {
         if (id.equals(actor.getUUID())) {
            continue;
         }
         ServerPlayer partner = actor.level().getServer().getPlayerList().getPlayer(id);
         if (partner == null || !partner.isAlive() || partner.isSpectator() || partner.getVehicle() != null) {
            continue;
         }
         if (!partner.isFallFlying()) {
            partner.tryToStartFallFlying();
         }
         Vec3 boosted = partner.getDeltaMovement().add(look.scale(1.05));
         double speedSq = boosted.lengthSqr();
         if (speedSq > 12.25) {
            boosted = boosted.scale(3.5 / Math.sqrt(speedSq));
         }
         partner.setDeltaMovement(boosted);
         partner.hurtMarked = true;
         partner.level().playSound(null, partner.getX(), partner.getY(), partner.getZ(), SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.PLAYERS, 0.7F, 1.0F);
      }
   }
}
