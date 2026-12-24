package togetherforever;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

public class ChainState extends SavedData {
   public List<PlayerChain> chains = new ArrayList<>();
   public static final Codec<PlayerChain> CHAIN_CODEC = RecordCodecBuilder.create(
      instance -> instance.group(
            UUIDUtil.CODEC.fieldOf("p1").forGetter(c -> c.player1),
            UUIDUtil.CODEC.fieldOf("p2").forGetter(c -> c.player2),
            Codec.DOUBLE.optionalFieldOf("length", PlayerChain.LINK_LENGTH).forGetter(c -> c.length)
         )
         .apply(instance, PlayerChain::new)
   );
   public static final Codec<ChainState> CODEC = RecordCodecBuilder.create(
      instance -> instance.group(CHAIN_CODEC.listOf().fieldOf("chains").forGetter(state -> state.chains)).apply(instance, ChainState::new)
   );
   public static final SavedDataType<ChainState> TYPE = new SavedDataType(
      Identifier.fromNamespaceAndPath("togetherforever", "togetherforever_chains"), ChainState::new, CODEC, null
   );

   public ChainState() {
   }

   public ChainState(List<PlayerChain> chains) {
      this.chains = new ArrayList<>(chains);
   }

   public static ChainState getServerState(ServerLevel level) {
      return (ChainState)level.getServer().overworld().getDataStorage().computeIfAbsent(TYPE);
   }
}
