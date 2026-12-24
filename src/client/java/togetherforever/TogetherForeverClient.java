package togetherforever;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;

public class TogetherForeverClient implements ClientModInitializer {
   public void onInitializeClient() {
      ClientChainManager.register();
      new LeadRenderPipeline().register();
      ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ClientChainManager.links.clear());
   }
}
