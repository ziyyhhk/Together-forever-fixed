package togetherforever;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.context.CommandContext;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

public final class AdminCommands {
   private AdminCommands() {
   }

   public static void register() {
      CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> dispatcher.register(
         Commands.literal("together")
            .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
            .then(Commands.literal("list").executes(AdminCommands::list))
            .then(
               Commands.literal("link")
                  .then(
                     Commands.argument("first", EntityArgument.player())
                        .then(
                           Commands.argument("second", EntityArgument.player())
                              .executes(context -> link(context, PlayerChain.LINK_LENGTH))
                              .then(
                                 Commands.argument("length", DoubleArgumentType.doubleArg(PlayerChain.MIN_LENGTH, PlayerChain.MAX_LENGTH))
                                    .executes(context -> link(context, DoubleArgumentType.getDouble(context, "length")))
                              )
                        )
                  )
            )
            .then(
               Commands.literal("unlink")
                  .then(
                     Commands.argument("player", EntityArgument.player())
                        .then(Commands.argument("other", EntityArgument.player()).executes(AdminCommands::unlinkPair))
                        .then(Commands.literal("all").executes(AdminCommands::unlinkAll))
                  )
            )
            .then(
               Commands.literal("length")
                  .then(
                     Commands.argument("first", EntityArgument.player())
                        .then(
                           Commands.argument("second", EntityArgument.player())
                              .then(
                                 Commands.argument("length", DoubleArgumentType.doubleArg(PlayerChain.MIN_LENGTH, PlayerChain.MAX_LENGTH))
                                    .executes(AdminCommands::setLength)
                              )
                        )
                  )
            )
            .then(
               Commands.literal("unlinklock")
                  .executes(context -> setUnlinkLocked(context, !ChainManager.isUnlinkLocked()))
                  .then(Commands.literal("on").executes(context -> setUnlinkLocked(context, true)))
                  .then(Commands.literal("off").executes(context -> setUnlinkLocked(context, false)))
                  .then(Commands.literal("status").executes(AdminCommands::unlinkLockStatus))
            )
      ));
   }

   private static int list(CommandContext<CommandSourceStack> context) {
      CommandSourceStack source = context.getSource();
      List<PlayerChain> chains = ChainManager.allChains();
      if (chains.isEmpty()) {
         source.sendSuccess(() -> Component.literal("No chains are active."), false);
         return 0;
      }
      MinecraftServer server = source.getServer();
      StringBuilder out = new StringBuilder();
      for (PlayerChain chain : chains) {
         if (!out.isEmpty()) {
            out.append('\n');
         }
         out.append(displayName(server, chain.player1))
            .append(" <-> ")
            .append(displayName(server, chain.player2))
            .append(String.format(" (%.1f blocks)", chain.length));
      }
      String message = out.toString();
      source.sendSuccess(() -> Component.literal(message), false);
      return chains.size();
   }

   private static int link(CommandContext<CommandSourceStack> context, double length) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
      CommandSourceStack source = context.getSource();
      ServerPlayer first = EntityArgument.getPlayer(context, "first");
      ServerPlayer second = EntityArgument.getPlayer(context, "second");
      if (first.getUUID().equals(second.getUUID())) {
         source.sendFailure(Component.literal("A player cannot be chained to themselves."));
         return 0;
      }
      ServerLevel level = source.getLevel();
      PlayerChain existing = ChainManager.findChain(first.getUUID(), second.getUUID());
      if (existing != null) {
         ChainManager.setChainLength(level, existing, length);
         String msg = "Chain between " + first.getScoreboardName() + " and " + second.getScoreboardName()
            + " is already set; length is now " + formatLength(existing.length) + " blocks.";
         source.sendSuccess(() -> Component.literal(msg), true);
         notify(first, second, "Admin set your chain length to " + formatLength(existing.length) + " blocks.");
         return 1;
      }
      PlayerChain chain = new PlayerChain(first.getUUID(), second.getUUID(), length);
      if (!ChainManager.addChain(level, chain)) {
         source.sendFailure(Component.literal("Could not link those players."));
         return 0;
      }
      String msg = "Linked " + first.getScoreboardName() + " and " + second.getScoreboardName()
         + " at " + formatLength(chain.length) + " blocks.";
      source.sendSuccess(() -> Component.literal(msg), true);
      notify(first, second, "An admin chained you together (" + formatLength(chain.length) + " blocks).");
      return 1;
   }

   private static int unlinkPair(CommandContext<CommandSourceStack> context) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
      CommandSourceStack source = context.getSource();
      ServerPlayer first = EntityArgument.getPlayer(context, "player");
      ServerPlayer second = EntityArgument.getPlayer(context, "other");
      PlayerChain chain = ChainManager.findChain(first.getUUID(), second.getUUID());
      if (chain == null) {
         source.sendFailure(Component.literal("Those players are not chained."));
         return 0;
      }
      ChainManager.removeChain(source.getLevel(), chain, null);
      String msg = "Unlinked " + first.getScoreboardName() + " and " + second.getScoreboardName() + ".";
      source.sendSuccess(() -> Component.literal(msg), true);
      notify(first, second, "An admin cut your lead.");
      return 1;
   }

   private static int unlinkAll(CommandContext<CommandSourceStack> context) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
      CommandSourceStack source = context.getSource();
      ServerPlayer player = EntityArgument.getPlayer(context, "player");
      List<PlayerChain> chains = new ArrayList<>(ChainManager.chainsOf(player.getUUID()));
      if (chains.isEmpty()) {
         source.sendFailure(Component.literal(player.getScoreboardName() + " is not chained to anyone."));
         return 0;
      }
      MinecraftServer server = source.getServer();
      ServerLevel level = source.getLevel();
      for (PlayerChain chain : chains) {
         ServerPlayer partner = server.getPlayerList().getPlayer(chain.other(player.getUUID()));
         ChainManager.removeChain(level, chain, null);
         if (partner != null) {
            partner.sendSystemMessage(Component.literal("An admin cut your lead to " + player.getScoreboardName() + "."));
         }
      }
      player.sendSystemMessage(Component.literal("An admin cut all of your leads."));
      String msg = "Unlinked " + player.getScoreboardName() + " from " + chains.size() + " chain(s).";
      source.sendSuccess(() -> Component.literal(msg), true);
      return chains.size();
   }

   private static int setLength(CommandContext<CommandSourceStack> context) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
      CommandSourceStack source = context.getSource();
      ServerPlayer first = EntityArgument.getPlayer(context, "first");
      ServerPlayer second = EntityArgument.getPlayer(context, "second");
      double length = DoubleArgumentType.getDouble(context, "length");
      PlayerChain chain = ChainManager.findChain(first.getUUID(), second.getUUID());
      if (chain == null) {
         source.sendFailure(Component.literal("Those players are not chained. Use /together link first."));
         return 0;
      }
      if (!ChainManager.setChainLength(source.getLevel(), chain, length)) {
         source.sendSuccess(() -> Component.literal("Chain length is already " + formatLength(chain.length) + " blocks."), false);
         return 0;
      }
      String msg = "Set chain length between " + first.getScoreboardName() + " and " + second.getScoreboardName()
         + " to " + formatLength(chain.length) + " blocks.";
      source.sendSuccess(() -> Component.literal(msg), true);
      notify(first, second, "An admin set your chain length to " + formatLength(chain.length) + " blocks.");
      return 1;
   }

   private static int setUnlinkLocked(CommandContext<CommandSourceStack> context, boolean locked) {
      CommandSourceStack source = context.getSource();
      if (!ChainManager.setUnlinkLocked(source.getLevel(), locked)) {
         String message = locked
            ? "Player unlinking is already locked. Only admins can unlink."
            : "Player unlinking is already unlocked. Players can cut leads with shears or a lava bucket.";
         source.sendFailure(Component.literal(message));
         return 0;
      }
      String message = locked
         ? "Player unlinking locked. Only admins can unlink leads now."
         : "Player unlinking unlocked. Players can cut leads again.";
      source.sendSuccess(() -> Component.literal(message), true);
      notifyLinkedPlayers(source.getServer(), message);
      return 1;
   }

   private static int unlinkLockStatus(CommandContext<CommandSourceStack> context) {
      CommandSourceStack source = context.getSource();
      String message = ChainManager.isUnlinkLocked()
         ? "Player unlinking is LOCKED. Only admins can unlink."
         : "Player unlinking is unlocked. Players can cut leads with shears or a lava bucket.";
      source.sendSuccess(() -> Component.literal(message), false);
      return ChainManager.isUnlinkLocked() ? 1 : 0;
   }

   private static void notifyLinkedPlayers(MinecraftServer server, String message) {
      java.util.Set<UUID> notified = new java.util.HashSet<>();
      Component component = Component.literal(message);
      for (PlayerChain chain : ChainManager.allChains()) {
         for (UUID id : new UUID[]{chain.player1, chain.player2}) {
            if (!notified.add(id)) {
               continue;
            }
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player != null) {
               player.sendSystemMessage(component);
            }
         }
      }
   }

   private static void notify(ServerPlayer first, ServerPlayer second, String message) {
      Component component = Component.literal(message);
      if (!first.getUUID().equals(second.getUUID())) {
         first.sendSystemMessage(component);
         second.sendSystemMessage(component);
      } else {
         first.sendSystemMessage(component);
      }
   }

   private static String displayName(MinecraftServer server, UUID playerId) {
      ServerPlayer online = server.getPlayerList().getPlayer(playerId);
      return online != null ? online.getScoreboardName() : playerId.toString().substring(0, 8);
   }

   private static String formatLength(double length) {
      return String.format("%.1f", length);
   }
}
