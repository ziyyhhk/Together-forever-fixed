package togetherforever;

import java.util.UUID;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

public final class PartnerIndicator implements HudElement {
   private static final String[] ARROWS = {"\u2191", "\u2197", "\u2192", "\u2198", "\u2193", "\u2199", "\u2190", "\u2196"};
   private static final int GOLD = 0xFFE0B04A;
   private static final int GOLD_TEXT = 0xFFFFD27F;
   private static final int SHADOW = 0xAA14100A;
   private Matrix4f projection = new Matrix4f();
   private Matrix4f viewRotation = new Matrix4f();
   private final Vector3f view = new Vector3f();
   private final Vector4f clip = new Vector4f();

   public void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
      try {
         this.render(graphics);
      } catch (Throwable ignored) {
      }
   }

   private void render(GuiGraphicsExtractor graphics) {
      Minecraft mc = Minecraft.getInstance();
      LocalPlayer me = mc.player;
      if (mc.level == null || me == null || mc.options.hideGui || ClientChainManager.links.isEmpty()) {
         return;
      }
      Camera camera = mc.gameRenderer.getMainCamera();
      Vec3 cameraPos = camera.position();
      float partialTick = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
      int width = graphics.guiWidth();
      int height = graphics.guiHeight();
      float centerX = width * 0.5F;
      float centerY = height * 0.5F;
      float radiusX = Math.max(60.0F, width * 0.36F);
      float radiusY = Math.max(50.0F, height * 0.34F);
      this.viewRotation = camera.getViewRotationMatrix(this.viewRotation);
      this.projection = camera.getViewRotationProjectionMatrix(this.projection);

      for (ChainPayload link : ClientChainManager.links) {
         UUID partnerId;
         if (link.player1().equals(me.getUUID())) {
            partnerId = link.player2();
         } else if (link.player2().equals(me.getUUID())) {
            partnerId = link.player1();
         } else {
            continue;
         }
         Player partner = mc.level.getPlayerByUUID(partnerId);
         if (partner == null) {
            continue;
         }
         Vec3 target = partner.getPosition(partialTick).add(0.0, partner.getBbHeight() + 0.35, 0.0);
         double dx = target.x - cameraPos.x;
         double dy = target.y - cameraPos.y;
         double dz = target.z - cameraPos.z;
         double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);

         this.view.set((float)dx, (float)dy, (float)dz);
         this.viewRotation.transformPosition(this.view);
         float depth = -this.view.z;

         boolean onScreen = false;
         float screenX = 0.0F;
         float screenY = 0.0F;
         if (depth > 0.05F) {
            this.clip.set((float)dx, (float)dy, (float)dz, 1.0F);
            this.projection.transform(this.clip);
            if (this.clip.w > 0.001F) {
               float ndcX = this.clip.x / this.clip.w;
               float ndcY = this.clip.y / this.clip.w;
               screenX = (ndcX * 0.5F + 0.5F) * width;
               screenY = (1.0F - (ndcY * 0.5F + 0.5F)) * height;
               onScreen = ndcX > -0.97F && ndcX < 0.97F && ndcY > -0.97F && ndcY < 0.97F;
            }
         }

         if (onScreen) {
            drawOverheadMark(graphics, (int)screenX, (int)screenY - 10);
            continue;
         }
         float dirX = this.view.x;
         float dirY = -this.view.y;
         float length = (float)Math.sqrt(dirX * dirX + dirY * dirY);
         if (length < 1.0E-4F) {
            dirX = 0.0F;
            dirY = 1.0F;
         } else {
            dirX /= length;
            dirY /= length;
         }
         int x = Math.round(centerX + dirX * radiusX);
         int y = Math.round(centerY + dirY * radiusY);
         int angle = (int)Math.toDegrees(Math.atan2(dirX, -dirY));
         int arrowIndex = Math.floorMod(Math.round(angle / 45.0F), 8);
         String label = ARROWS[arrowIndex] + " " + partner.getName().getString() + " " + (int)Math.round(distance) + "m";
         Font font = mc.font;
         int halfWidth = font.width(label) / 2;
         int left = Math.max(2, Math.min(width - halfWidth * 2 - 4, x - halfWidth - 4));
         int top = Math.max(2, Math.min(height - 14, y - 6));
         graphics.fill(left, top, left + halfWidth * 2 + 8, top + 12, SHADOW);
         graphics.fill(left, top, left + halfWidth * 2 + 8, top + 1, GOLD);
         graphics.text(font, label, left + 4, top + 2, GOLD_TEXT, false);
      }
   }

   private static void drawOverheadMark(GuiGraphicsExtractor graphics, int x, int y) {
      graphics.fill(x - 4, y - 4, x + 4, y + 4, SHADOW);
      graphics.fill(x - 3, y - 3, x + 3, y - 2, GOLD);
      graphics.fill(x - 3, y + 2, x + 3, y + 3, GOLD);
      graphics.fill(x - 3, y - 2, x - 2, y + 2, GOLD);
      graphics.fill(x + 2, y - 2, x + 3, y + 2, GOLD);
   }
}
