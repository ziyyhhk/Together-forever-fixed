package togetherforever;

import java.util.UUID;

public class PlayerChain {
   public static final double LINK_LENGTH = 7.0;
   public final UUID player1;
   public final UUID player2;
   public double length;

   public PlayerChain(UUID p1, UUID p2, double length) {
      this.player1 = p1;
      this.player2 = p2;
      this.length = length;
   }

   public PlayerChain(UUID p1, UUID p2) {
      this(p1, p2, LINK_LENGTH);
   }

   public boolean involves(UUID id) {
      return this.player1.equals(id) || this.player2.equals(id);
   }

   public UUID other(UUID id) {
      return this.player1.equals(id) ? this.player2 : this.player1;
   }
}
