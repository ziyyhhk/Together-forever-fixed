package togetherforever;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public class TogetherForever implements ModInitializer {
   public static final String MOD_ID = "together-forever";

   public void onInitialize() {
      PayloadTypeRegistry.clientboundPlay().register(ChainPayload.TYPE, ChainPayload.CODEC);
      PayloadTypeRegistry.clientboundPlay().register(ChainBreakPayload.TYPE, ChainBreakPayload.CODEC);
      PayloadTypeRegistry.clientboundPlay().register(ChainResetPayload.TYPE, ChainResetPayload.CODEC);
      ChainManager.register();
      AdminCommands.register();

      ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
         SharedInventoryManager.onJoin(handler.player);
         server.execute(() -> ChainManager.onPlayerJoin(handler.player));
      });
      ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
         SharedInventoryManager.onDisconnect(handler.player);
         SharedStatsManager.remove(handler.player.getUUID());
         ChainManager.onDisconnect(handler.player.getUUID());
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
         if (!isLead && !isShears && !isLavaBucket) {
            return InteractionResult.PASS;
         }
         if (world.isClientSide()) {
            return entity instanceof Player ? InteractionResult.SUCCESS : InteractionResult.PASS;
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
            if (!ChainManager.addChain(actor.level(), chain)) {
               actor.sendSystemMessage(Component.literal("Could not create that lead link."));
               return InteractionResult.FAIL;
            }
            if (!actor.isCreative()) {
               stack.shrink(1);
               if (stack.isEmpty()) {
                  actor.setItemInHand(hand, ItemStack.EMPTY);
               }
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
         ChainManager.removeChain(actor.level(), existing, null);
         if (!actor.isCreative()) {
            if (isShears) {
               stack.hurtAndBreak(1, actor, hand);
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
}
