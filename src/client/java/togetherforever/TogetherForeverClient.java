package togetherforever;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.resources.Identifier;

public class TogetherForeverClient implements ClientModInitializer {
   public void onInitializeClient() {
      ClientChainManager.register();
      ClientCursorManager.register();
      new LeadRenderPipeline().register();
      HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("together-forever", "partner_indicator"), new PartnerIndicator());
      ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
         ClientChainManager.links.clear();
         ClientCursorManager.clear();
      });
   }
}
