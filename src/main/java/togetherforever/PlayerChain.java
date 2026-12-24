package togetherforever;

import java.util.UUID;

public class PlayerChain {
   public static final double LINK_LENGTH = 7.0;
   public static final double MIN_LENGTH = 1.0;
   public static final double MAX_LENGTH = 64.0;
   public final UUID player1;
   public final UUID player2;
   public double length;

   public PlayerChain(UUID p1, UUID p2, double length) {
      this.player1 = p1;
      this.player2 = p2;
      this.length = clampLength(length);
   }

   public PlayerChain(UUID p1, UUID p2) {
      this(p1, p2, LINK_LENGTH);
   }

   public static double clampLength(double value) {
      if (!Double.isFinite(value)) {
         return LINK_LENGTH;
      }
      return Math.max(MIN_LENGTH, Math.min(MAX_LENGTH, value));
   }

   public boolean involves(UUID id) {
      return this.player1.equals(id) || this.player2.equals(id);
   }

   public UUID other(UUID id) {
      return this.player1.equals(id) ? this.player2 : this.player1;
   }
}
