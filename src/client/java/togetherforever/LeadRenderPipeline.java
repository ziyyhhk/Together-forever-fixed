package togetherforever;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4f;

public class LeadRenderPipeline {
   private static final int ROUTE_REFRESH_FRAMES = 4;
   private static final double ROUTE_MOVE_EPS_SQ = 0.04;

   private static final class RouteCache {
      UUID first;
      UUID second;
      double sx;
      double sy;
      double sz;
      double ex;
      double ey;
      double ez;
      int corners;
      final double[] x = new double[2];
      final double[] y = new double[2];
      final double[] z = new double[2];
      int age = Integer.MAX_VALUE;
   }

   private float[] scratch = new float[6 * 25];
   private final double[] routeX = new double[4];
   private final double[] routeY = new double[4];
   private final double[] routeZ = new double[4];
   private final double[] routeFrac = new double[4];
   private final double[] boxX = new double[8];
   private final double[] boxY = new double[8];
   private final double[] boxZ = new double[8];
   private final List<RouteCache> routeCaches = new ArrayList<>();
   private long frameCounter;

   public void register() {
      LevelRenderEvents.AFTER_SOLID_FEATURES.register(context -> this.render(context));
   }

   private void render(LevelRenderContext context) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.level == null || mc.player == null || ClientChainManager.links.isEmpty()) {
         return;
      }
      this.frameCounter++;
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
         double startX = start.x - cameraPos.x;
         double startY = start.y - cameraPos.y;
         double startZ = start.z - cameraPos.z;
         double endX = end.x - cameraPos.x;
         double endY = end.y - cameraPos.y;
         double endZ = end.z - cameraPos.z;
         double dx = endX - startX;
         double dy = endY - startY;
         double dz = endZ - startZ;
         double directDist = Math.sqrt(dx * dx + dy * dy + dz * dz);
         if (directDist < 0.1) {
            continue;
         }

         RouteCache cache = this.cacheFor(link);
         cache.age++;
         double m1x = start.x - cache.sx;
         double m1y = start.y - cache.sy;
         double m1z = start.z - cache.sz;
         double m2x = end.x - cache.ex;
         double m2y = end.y - cache.ey;
         double m2z = end.z - cache.ez;
         boolean moved = m1x * m1x + m1y * m1y + m1z * m1z > ROUTE_MOVE_EPS_SQ
            || m2x * m2x + m2y * m2y + m2z * m2z > ROUTE_MOVE_EPS_SQ;
         if (moved || cache.age >= ROUTE_REFRESH_FRAMES) {
            cache.corners = this.routeCorners(mc, start, end, cache);
            cache.sx = start.x;
            cache.sy = start.y;
            cache.sz = start.z;
            cache.ex = end.x;
            cache.ey = end.y;
            cache.ez = end.z;
            cache.age = 0;
         }

         int corners = cache.corners;
         boolean routed = corners > 0;
         double dist = directDist;
         if (routed) {
            this.routeX[0] = startX;
            this.routeY[0] = startY;
            this.routeZ[0] = startZ;
            for (int k = 0; k < corners; k++) {
               this.routeX[k + 1] = cache.x[k] - cameraPos.x;
               this.routeY[k + 1] = cache.y[k] - cameraPos.y;
               this.routeZ[k + 1] = cache.z[k] - cameraPos.z;
            }
            this.routeX[corners + 1] = endX;
            this.routeY[corners + 1] = endY;
            this.routeZ[corners + 1] = endZ;
            int segments = corners + 1;
            double total = 0.0;
            this.routeFrac[0] = 0.0;
            for (int k = 0; k < segments; k++) {
               double lx = this.routeX[k + 1] - this.routeX[k];
               double ly = this.routeY[k + 1] - this.routeY[k];
               double lz = this.routeZ[k + 1] - this.routeZ[k];
               if (lx * lx + ly * ly + lz * lz < 1.0E-6) {
                  routed = false;
                  break;
               }
               total += Math.sqrt(lx * lx + ly * ly + lz * lz);
               this.routeFrac[k + 1] = total;
            }
            if (!routed) {
               corners = 0;
            } else {
               dist = total;
               for (int k = 1; k <= segments; k++) {
                  this.routeFrac[k] /= total;
               }
               this.routeFrac[segments] = 1.0;
            }
         }

         double slack = Math.max(0.0, link.length() - dist);
         double sag = routed ? 0.0 : Math.min(1.1, slack * 0.32);
         double midX = (startX + endX) * 0.5;
         double midY = (startY + endY) * 0.5 - sag;
         double midZ = (startZ + endZ) * 0.5;
         if (!routed && midX * midX + midY * midY + midZ * midZ > 16384.0) {
            continue;
         }
         double swayAmp = routed ? 0.0 : Math.min(0.4, slack * 0.22);
         if (swayAmp > 0.001) {
            double phase = ((link.player1().hashCode() ^ link.player2().hashCode()) & 255) * 0.37;
            double sway = Math.sin(swayTime + phase) * swayAmp;
            double horizontal = Math.sqrt(dx * dx + dz * dz);
            if (horizontal > 1.0E-4) {
               midX += -dz / horizontal * sway;
               midZ += dx / horizontal * sway;
            }
            midY += Math.sin(swayTime * 1.3 + phase * 1.7) * Math.min(0.12, slack * 0.06);
         }

         int steps = Math.max(6, Math.min(24, (int)Math.ceil(dist * 1.5)));
         int points = steps + 1;
         int need = points * 6;
         if (this.scratch.length < need) {
            this.scratch = new float[need];
         }
         float[] p = this.scratch;
         int rightBase = points * 3;
         int segments = corners + 1;

         for (int i = 0; i < points; i++) {
            double t = (double)i / steps;
            double cx;
            double cy;
            double cz;
            double tx;
            double tz;
            if (routed) {
               int segment = 0;
               while (segment < segments - 1 && t > this.routeFrac[segment + 1]) {
                  segment++;
               }
               double from = this.routeFrac[segment];
               double span = this.routeFrac[segment + 1] - from;
               double u = span > 1.0E-9 ? (t - from) / span : 0.0;
               if (u < 0.0) {
                  u = 0.0;
               } else if (u > 1.0) {
                  u = 1.0;
               }
               cx = this.routeX[segment] + (this.routeX[segment + 1] - this.routeX[segment]) * u;
               cy = this.routeY[segment] + (this.routeY[segment + 1] - this.routeY[segment]) * u;
               cz = this.routeZ[segment] + (this.routeZ[segment + 1] - this.routeZ[segment]) * u;
               tx = this.routeX[segment + 1] - this.routeX[segment];
               tz = this.routeZ[segment + 1] - this.routeZ[segment];
            } else {
               double u = 1.0 - t;
               cx = u * u * startX + 2.0 * u * t * midX + t * t * endX;
               cy = u * u * startY + 2.0 * u * t * midY + t * t * endY;
               cz = u * u * startZ + 2.0 * u * t * midZ + t * t * endZ;
               tx = 2.0 * u * (midX - startX) + 2.0 * t * (endX - midX);
               tz = 2.0 * u * (midZ - startZ) + 2.0 * t * (endZ - midZ);
            }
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

      if (this.routeCaches.size() > ClientChainManager.links.size()) {
         this.routeCaches.removeIf(cache -> !hasLink(cache.first, cache.second));
      }
   }

   private RouteCache cacheFor(ChainPayload link) {
      for (int i = 0; i < this.routeCaches.size(); i++) {
         RouteCache cache = this.routeCaches.get(i);
         if (samePair(cache, link)) {
            return cache;
         }
      }
      RouteCache created = new RouteCache();
      created.first = link.player1();
      created.second = link.player2();
      this.routeCaches.add(created);
      return created;
   }

   private static boolean samePair(RouteCache cache, ChainPayload link) {
      return cache.first.equals(link.player1()) && cache.second.equals(link.player2())
         || cache.first.equals(link.player2()) && cache.second.equals(link.player1());
   }

   private static boolean hasLink(UUID first, UUID second) {
      for (ChainPayload link : ClientChainManager.links) {
         if (first.equals(link.player1()) && second.equals(link.player2())
            || first.equals(link.player2()) && second.equals(link.player1())) {
            return true;
         }
      }
      return false;
   }

   private int routeCorners(Minecraft mc, Vec3 start, Vec3 end, RouteCache cache) {
      BlockHitResult hit = mc.level.clip(new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
      if (hit.getType() != HitResult.Type.BLOCK) {
         return 0;
      }
      BlockPos blockPos = hit.getBlockPos();
      BlockState state = mc.level.getBlockState(blockPos);
      VoxelShape shape = state.getCollisionShape(mc.level, blockPos);
      if (shape.isEmpty()) {
         return 0;
      }
      AABB box = shape.bounds().move(blockPos).inflate(0.08);
      for (int c = 0; c < 8; c++) {
         this.boxX[c] = (c & 1) == 0 ? box.minX : box.maxX;
         this.boxY[c] = (c & 2) == 0 ? box.minY : box.maxY;
         this.boxZ[c] = (c & 4) == 0 ? box.minZ : box.maxZ;
      }
      int visibleFromStart = 0;
      int visibleFromEnd = 0;
      for (int c = 0; c < 8; c++) {
         if (this.cornerVisible(start, box, c)) {
            visibleFromStart |= 1 << c;
         }
         if (this.cornerVisible(end, box, c)) {
            visibleFromEnd |= 1 << c;
         }
      }
      int bestFirst = -1;
      int bestSecond = -1;
      double bestScore = Double.MAX_VALUE;
      int both = visibleFromStart & visibleFromEnd;
      for (int c = 0; c < 8; c++) {
         if ((both & 1 << c) == 0) {
            continue;
         }
         double score = distance(start, this.boxX[c], this.boxY[c], this.boxZ[c]) + distance(end, this.boxX[c], this.boxY[c], this.boxZ[c]);
         if (score < bestScore) {
            bestScore = score;
            bestFirst = c;
            bestSecond = c;
         }
      }
      for (int c1 = 0; c1 < 8; c1++) {
         if ((visibleFromStart & 1 << c1) == 0) {
            continue;
         }
         for (int axis = 0; axis < 3; axis++) {
            int c2 = c1 ^ 1 << axis;
            if ((visibleFromEnd & 1 << c2) == 0) {
               continue;
            }
            double score = distance(start, this.boxX[c1], this.boxY[c1], this.boxZ[c1])
               + distance(this.boxX[c1], this.boxY[c1], this.boxZ[c1], this.boxX[c2], this.boxY[c2], this.boxZ[c2])
               + distance(end, this.boxX[c2], this.boxY[c2], this.boxZ[c2]);
            if (score < bestScore) {
               bestScore = score;
               bestFirst = c1;
               bestSecond = c2;
            }
         }
      }
      if (bestFirst < 0) {
         return 0;
      }
      cache.x[0] = this.boxX[bestFirst];
      cache.y[0] = this.boxY[bestFirst];
      cache.z[0] = this.boxZ[bestFirst];
      if (bestSecond != bestFirst) {
         cache.x[1] = this.boxX[bestSecond];
         cache.y[1] = this.boxY[bestSecond];
         cache.z[1] = this.boxZ[bestSecond];
         return 2;
      }
      return 1;
   }

   private boolean cornerVisible(Vec3 point, AABB box, int corner) {
      return this.axisVisible(point.x, box.minX, box.maxX, (corner & 1) != 0)
         && this.axisVisible(point.y, box.minY, box.maxY, (corner & 2) != 0)
         && this.axisVisible(point.z, box.minZ, box.maxZ, (corner & 4) != 0);
   }

   private boolean axisVisible(double point, double min, double max, boolean high) {
      if (point >= min && point <= max) {
         return true;
      }
      return high ? point >= max : point <= min;
   }

   private static double distance(Vec3 point, double x, double y, double z) {
      double dx = point.x - x;
      double dy = point.y - y;
      double dz = point.z - z;
      return Math.sqrt(dx * dx + dy * dy + dz * dz);
   }

   private static double distance(double x1, double y1, double z1, double x2, double y2, double z2) {
      double dx = x1 - x2;
      double dy = y1 - y2;
      double dz = z1 - z2;
      return Math.sqrt(dx * dx + dy * dy + dz * dz);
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
