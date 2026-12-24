package togetherforever;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

public class LeadRenderPipeline {
   public void register() {
      LevelRenderEvents.AFTER_SOLID_FEATURES.register(context -> this.render(context));
   }

   private void render(LevelRenderContext context) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.level == null || mc.player == null || ClientChainManager.links.isEmpty()) {
         return;
      }
      float partialTick = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
      Vec3 cameraPos = mc.gameRenderer.getMainCamera().position();
      MultiBufferSource bufferSource = context.bufferSource();
      VertexConsumer consumer = bufferSource.getBuffer(RenderTypes.leash());
      Matrix4f pose = context.poseStack().last().pose();

      for (ChainPayload link : ClientChainManager.links) {
         Player first = mc.level.getPlayerByUUID(link.player1());
         Player second = mc.level.getPlayerByUUID(link.player2());
         if (first == null || second == null) {
            continue;
         }
         Vec3 start = waist(first, partialTick);
         Vec3 end = waist(second, partialTick);
         double sx = start.x - cameraPos.x;
         double sy = start.y - cameraPos.y;
         double sz = start.z - cameraPos.z;
         double ex = end.x - cameraPos.x;
         double ey = end.y - cameraPos.y;
         double ez = end.z - cameraPos.z;
         double dx = ex - sx;
         double dy = ey - sy;
         double dz = ez - sz;
         double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
         if (dist < 0.1) {
            continue;
         }
         double slack = Math.max(0.0, link.length() - dist);
         double sag = Math.min(1.1, slack * 0.32);
         double mx = (sx + ex) * 0.5;
         double my = (sy + ey) * 0.5 - sag;
         double mz = (sz + ez) * 0.5;
         int steps = Math.max(6, Math.min(24, (int)Math.ceil(dist * 1.5)));
         float[] lx = new float[steps + 1];
         float[] ly = new float[steps + 1];
         float[] lz = new float[steps + 1];
         float[] rx = new float[steps + 1];
         float[] ry = new float[steps + 1];
         float[] rz = new float[steps + 1];

         for (int i = 0; i <= steps; i++) {
            double t = (double)i / steps;
            double u = 1.0 - t;
            double cx = u * u * sx + 2.0 * u * t * mx + t * t * ex;
            double cy = u * u * sy + 2.0 * u * t * my + t * t * ey;
            double cz = u * u * sz + 2.0 * u * t * mz + t * t * ez;
            double tx = 2.0 * u * (mx - sx) + 2.0 * t * (ex - mx);
            double tz = 2.0 * u * (mz - sz) + 2.0 * t * (ez - mz);
            double len = Math.sqrt(tx * tx + tz * tz);
            double px;
            double pz;
            if (len < 1.0E-4) {
               px = 0.025;
               pz = 0.0;
            } else {
               px = -tz / len * 0.025;
               pz = tx / len * 0.025;
            }
            lx[i] = (float)(cx - px);
            ly[i] = (float)(cy + 0.02);
            lz[i] = (float)(cz - pz);
            rx[i] = (float)(cx + px);
            ry[i] = (float)(cy - 0.02);
            rz[i] = (float)(cz + pz);
         }

         int light = light(first);
         for (int i = 0; i <= steps; i++) {
            float shade = i % 2 == 0 ? 1.0F : 0.7F;
            consumer.addVertex(pose, lx[i], ly[i], lz[i]).setColor(0.5F * shade, 0.4F * shade, 0.3F * shade, 1.0F).setLight(light);
         }
         for (int i = steps; i >= 0; i--) {
            float shade = i % 2 == 1 ? 1.0F : 0.7F;
            consumer.addVertex(pose, rx[i], ry[i], rz[i]).setColor(0.5F * shade, 0.4F * shade, 0.3F * shade, 1.0F).setLight(light);
         }
      }
   }

   private int light(Player player) {
      int blockLight = player.level().getBrightness(LightLayer.BLOCK, player.blockPosition());
      int skyLight = player.level().getBrightness(LightLayer.SKY, player.blockPosition());
      return skyLight << 20 | blockLight << 4;
   }

   private Vec3 waist(Player player, float partialTick) {
      Vec3 pos = player.getPosition(partialTick);
      Pose pose = player.getPose();
      double y = 0.9;
      if (pose == Pose.CROUCHING) {
         y = 0.75;
      } else if (pose == Pose.SWIMMING) {
         y = 0.35;
      } else if (pose == Pose.FALL_FLYING) {
         y = 0.3;
      } else if (player.isPassenger()) {
         y = 0.8;
      }
      return pos.add(0.0, y, 0.0);
   }
}
