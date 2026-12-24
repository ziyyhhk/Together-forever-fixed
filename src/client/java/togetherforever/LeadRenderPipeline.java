package togetherforever;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

public class LeadRenderPipeline {
   private float[] scratch = new float[6 * 25];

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
      double swayTime = System.currentTimeMillis() * 0.0022;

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
         if (mx * mx + my * my + mz * mz > 16384.0) {
            continue;
         }
         double swayAmp = Math.min(0.4, slack * 0.22);
         if (swayAmp > 0.001) {
            double phase = ((link.player1().hashCode() ^ link.player2().hashCode()) & 255) * 0.37;
            double sway = Math.sin(swayTime + phase) * swayAmp;
            double hl = Math.sqrt(dx * dx + dz * dz);
            if (hl > 1.0E-4) {
               mx += -dz / hl * sway;
               mz += dx / hl * sway;
            }
            my += Math.sin(swayTime * 1.3 + phase * 1.7) * Math.min(0.12, slack * 0.06);
         }

         int steps = Math.max(6, Math.min(24, (int)Math.ceil(dist * 1.5)));
         int points = steps + 1;
         int need = points * 6;
         if (this.scratch.length < need) {
            this.scratch = new float[need];
         }
         float[] p = this.scratch;
         int rightBase = points * 3;

         for (int i = 0; i < points; i++) {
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
               px = 0.05;
               pz = 0.0;
            } else {
               px = -tz / len * 0.05;
               pz = tx / len * 0.05;
            }
            int li = i * 3;
            int ri = rightBase + i * 3;
            p[li] = (float)(cx - px);
            p[li + 1] = (float)(cy + 0.04);
            p[li + 2] = (float)(cz - pz);
            p[ri] = (float)(cx + px);
            p[ri + 1] = (float)(cy - 0.04);
            p[ri + 2] = (float)(cz + pz);
         }

         int light = light(first);
         for (int i = 0; i < points; i++) {
            float shade = i % 2 == 0 ? 1.0F : 0.8F;
            int li = i * 3;
            consumer.addVertex(pose, p[li], p[li + 1], p[li + 2]).setColor(0.62F * shade, 0.5F * shade, 0.34F * shade, 1.0F).setLight(light);
         }
         for (int i = steps; i >= 0; i--) {
            float shade = i % 2 == 1 ? 1.0F : 0.8F;
            int ri = rightBase + i * 3;
            consumer.addVertex(pose, p[ri], p[ri + 1], p[ri + 2]).setColor(0.62F * shade, 0.5F * shade, 0.34F * shade, 1.0F).setLight(light);
         }
         for (int i = steps; i >= 0; i--) {
            float shade = i % 2 == 1 ? 1.0F : 0.8F;
            int li = i * 3;
            consumer.addVertex(pose, p[li], p[li + 1], p[li + 2]).setColor(0.62F * shade, 0.5F * shade, 0.34F * shade, 1.0F).setLight(light);
         }
         for (int i = 0; i < points; i++) {
            float shade = i % 2 == 0 ? 1.0F : 0.8F;
            int ri = rightBase + i * 3;
            consumer.addVertex(pose, p[ri], p[ri + 1], p[ri + 2]).setColor(0.62F * shade, 0.5F * shade, 0.34F * shade, 1.0F).setLight(light);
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
      double forward = 0.0;
      if (pose == Pose.CROUCHING) {
         y = 0.75;
         forward = -0.2;
      } else if (pose == Pose.SWIMMING) {
         y = 0.35;
      } else if (pose == Pose.FALL_FLYING) {
         y = 0.3;
         forward = 0.5;
      } else if (player.isPassenger()) {
         y = 0.8;
      }
      if (forward == 0.0) {
         return pos.add(0.0, y, 0.0);
      }
      float bodyRot = Mth.lerp(partialTick, player.yBodyRotO, player.yBodyRot);
      double rad = Math.toRadians(bodyRot);
      return pos.add(-Math.sin(rad) * forward, y, Math.cos(rad) * forward);
   }
}
