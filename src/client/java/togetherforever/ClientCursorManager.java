package togetherforever;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.item.ItemStack;

public final class ClientCursorManager {
   private static final long SEND_INTERVAL_MS = 16L;
   private static final long REMOTE_TIMEOUT_MS = 3000L;
   private static final int[] COLORS = {
      0xFFFFD27F, 0xFF7FD4FF, 0xFFFF9DE2, 0xFF9DFF8F, 0xFFFFB37F, 0xFFC49DFF, 0xFF8FFFE3, 0xFFFF8F8F
   };

   private static final class RemoteCursor {
      String name = "";
      float x;
      float y;
      float targetX;
      float targetY;
      ItemStack carried = ItemStack.EMPTY;
      long lastMs;
   }

   private static final Map<UUID, RemoteCursor> remoteCursors = new HashMap<>();
   private static long lastSentMs;
   private static int lastSentX = Integer.MIN_VALUE;
   private static int lastSentY = Integer.MIN_VALUE;
   private static ItemStack lastSentCarried = ItemStack.EMPTY;
   private static boolean sentOpen;

   private ClientCursorManager() {
   }

   public static void register() {
      ClientPlayNetworking.registerGlobalReceiver(
         RemoteCursorPayload.TYPE,
         (payload, context) -> context.client().execute(() -> {
            if (!payload.open()) {
               remoteCursors.remove(payload.player());
               return;
            }
            RemoteCursor cursor = remoteCursors.get(payload.player());
            if (cursor == null) {
               cursor = new RemoteCursor();
               remoteCursors.put(payload.player(), cursor);
            }
            cursor.name = payload.name() == null ? "" : payload.name();
            cursor.targetX = payload.x();
            cursor.targetY = payload.y();
            cursor.x = cursor.targetX;
            cursor.y = cursor.targetY;
            cursor.carried = payload.carried() == null ? ItemStack.EMPTY : payload.carried().copy();
            cursor.lastMs = System.currentTimeMillis();
         })
      );

      ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
         if (!(screen instanceof AbstractContainerScreen<?> container)) {
            return;
         }
         ScreenEvents.afterExtract(screen).register((s, graphics, mouseX, mouseY, delta) -> render(container, graphics, mouseX, mouseY));
         ScreenEvents.remove(screen).register(s -> {
            if (s == screen) {
               sendClosed();
            }
         });
      });
   }

   public static void clear() {
      remoteCursors.clear();
      lastSentMs = 0L;
      lastSentX = Integer.MIN_VALUE;
      lastSentY = Integer.MIN_VALUE;
      lastSentCarried = ItemStack.EMPTY;
      sentOpen = false;
   }

   private static void render(AbstractContainerScreen<?> container, GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.player == null || mc.level == null || !hasOwnLink(mc.player.getUUID())) {
         if (sentOpen) {
            sendClosed();
         }
         return;
      }

      long now = System.currentTimeMillis();
      int width = Math.max(1, graphics.guiWidth());
      int height = Math.max(1, graphics.guiHeight());
      ItemStack carried = container.getMenu().getCarried();
      ItemStack carriedCopy = carried == null ? ItemStack.EMPTY : carried.copy();
      boolean carriedChanged = !sameStack(lastSentCarried, carriedCopy);
      boolean moved = Math.abs(mouseX - lastSentX) > 0 || Math.abs(mouseY - lastSentY) > 0;
      if (!sentOpen || carriedChanged || (moved && now - lastSentMs >= SEND_INTERVAL_MS)) {
         sendCursor((float)mouseX / width, (float)mouseY / height, carriedCopy);
         lastSentMs = now;
         lastSentX = mouseX;
         lastSentY = mouseY;
         lastSentCarried = carriedCopy;
         sentOpen = true;
      }

      Iterator<Map.Entry<UUID, RemoteCursor>> it = remoteCursors.entrySet().iterator();
      while (it.hasNext()) {
         Map.Entry<UUID, RemoteCursor> entry = it.next();
         RemoteCursor cursor = entry.getValue();
         if (entry.getKey().equals(mc.player.getUUID()) || now - cursor.lastMs > REMOTE_TIMEOUT_MS) {
            it.remove();
         }
      }
      if (remoteCursors.isEmpty()) {
         return;
      }

      Minecraft client = mc;
      long now = System.currentTimeMillis();
      for (Map.Entry<UUID, RemoteCursor> entry : remoteCursors.entrySet()) {
         RemoteCursor cursor = entry.getValue();
         // Smoothly interpolate toward the latest reported position so remote cursors don't stutter.
         float tx = cursor.targetX;
         float ty = cursor.targetY;
         float dx = tx - cursor.x;
         float dy = ty - cursor.y;
         float dist = (float)Math.sqrt(dx * dx + dy * dy);
         if (dist > 0.001f) {
            float step = 0.35f;
            if (dist < step) {
               step = dist;
            }
            cursor.x += dx / dist * step;
            cursor.y += dy / dist * step;
         }
         int x = Math.round(cursor.x * width);
         int y = Math.round(cursor.y * height);
         int color = COLORS[Math.floorMod(entry.getKey().hashCode(), COLORS.length)];
         drawCursor(graphics, x, y, color);
         String label = cursor.name == null || cursor.name.isEmpty() ? "Player" : cursor.name;
         int labelWidth = client.font.width(label) + 8;
         int labelX = Math.min(x + 9, Math.max(0, width - labelWidth));
         int labelY = Math.min(y + 11, Math.max(0, height - 12));
         graphics.fill(labelX, labelY, labelX + labelWidth, labelY + 11, 0xB314100A);
         graphics.fill(labelX, labelY, labelX + labelWidth, labelY + 1, color);
         graphics.text(client.font, label, labelX + 4, labelY + 2, color, false);
         if (!cursor.carried.isEmpty()) {
            int itemX = Math.min(x + 9, Math.max(0, width - 16));
            int itemY = Math.min(y + 24, Math.max(0, height - 16));
            graphics.item(cursor.carried, itemX, itemY);
         }
      }
   }

   private static void drawCursor(GuiGraphicsExtractor graphics, int x, int y, int color) {
      // Larger, brighter cursor so it's easy to spot over the inventory.
      graphics.fill(x - 2, y - 2, x + 6, y + 16, 0xFF14100A);
      graphics.fill(x + 8, y + 8, x + 14, y + 10, 0xFF14100A);
      graphics.fill(x, y, x + 4, y + 14, color);
      graphics.fill(x + 4, y + 10, x + 10, y + 10, color);
   }

   private static boolean hasOwnLink(UUID playerId) {
      for (ChainPayload link : ClientChainManager.links) {
         if (link.player1().equals(playerId) || link.player2().equals(playerId)) {
            return true;
         }
      }
      return false;
   }

   private static boolean sameStack(ItemStack first, ItemStack second) {
      ItemStack a = first == null ? ItemStack.EMPTY : first;
      ItemStack b = second == null ? ItemStack.EMPTY : second;
      return a.getCount() == b.getCount()
         && a.getDamageValue() == b.getDamageValue()
         && ItemStack.isSameItemSameComponents(a, b);
   }

   private static void sendCursor(float x, float y, ItemStack carried) {
      if (!ClientPlayNetworking.canSend(CursorPayload.TYPE)) {
         return;
      }
      ClientPlayNetworking.send(new CursorPayload(x, y, true, carried == null ? ItemStack.EMPTY : carried.copy()));
   }

   private static void sendClosed() {
      if (!sentOpen) {
         return;
      }
      sentOpen = false;
      lastSentCarried = ItemStack.EMPTY;
      if (!ClientPlayNetworking.canSend(CursorPayload.TYPE)) {
         return;
      }
      float x = lastSentX == Integer.MIN_VALUE ? 0.0F : Math.max(0.0F, lastSentX);
      float y = lastSentY == Integer.MIN_VALUE ? 0.0F : Math.max(0.0F, lastSentY);
      // The server only needs the closed flag; coordinates are ignored for closed cursors.
      ClientPlayNetworking.send(new CursorPayload(0.0F, 0.0F, false, ItemStack.EMPTY));
   }
}
