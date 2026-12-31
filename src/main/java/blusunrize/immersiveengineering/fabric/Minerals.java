package blusunrize.immersiveengineering.fabric;

import com.mojang.serialization.Codec;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.saveddata.*;
import java.util.*;
import static blusunrize.immersiveengineering.fabric.ImmersiveEngineering.*;

/** Fixed, seed-dependent deposits; depletion belongs to the world, not the machine. */
final class Minerals extends SavedData {
    record Mix(String name,int weight,float fail_chance, String[][] biome_predicates,
               Processing.Part[] ores, Processing.Part[] spoils) {
        boolean accepts(Holder<Biome> biome) {
            for (String[] group : biome_predicates) {
                boolean match=false;
                for (String id : group) if (biome.is(TagKey.create(Registries.BIOME,Identifier.parse(id)))) {
                    match=true;
                    break;
                }
                if (!match) return false;
            }
            return true;
        }
        Processing.Part roll(RandomSource random) {
            var list = random.nextFloat()<fail_chance ? spoils : ores;
            float total = 0;
            for (var part : list) total+=part.chance();
            float roll = random.nextFloat()*total;
            for (var part : list) if ((roll-=part.chance())<=0) return part;
            return list[list.length-1];
        }
    }
    static final Mix[] MIXES=data("minerals",Mix[].class);
    private final Map<String,Integer> used;
    private Minerals(Map<String,Integer> counts) { used=new HashMap<>(counts); }
    static final SavedDataType<Minerals> TYPE = new SavedDataType<>(id("deposits"),
            () -> new Minerals(Map.of()),Codec.unboundedMap(Codec.STRING,Codec.INT).xmap(Minerals::new,m->m.used),null);
    record Deposit(Minerals world, String key, Mix mix) {
        int remaining() {
            int limit=CONFIG.excavatorYield;
            return limit<0 ? -1 : Math.max(0,limit-world.used.getOrDefault(key,0));
        }
        void deplete() {
            if (remaining()>0) {
                world.used.merge(key,1,Integer::sum);
                world.setDirty();
            }
        }
        Component info() {
            if (mix==null) return Component.literal("此区块未发现矿脉");
            return Component.translatable("desc.immersiveengineering.info.mineral."+mix.name)
                    .append(" | 余量 "+(remaining()<0 ? "∞" : remaining()));
        }
    }
    static Deposit at(ServerLevel l, BlockPos pos) {
        int x=pos.getX()>>4, z=pos.getZ()>>4;
        var biome=l.getBiome(new BlockPos(x*16+8,64,z*16+8));
        var random=RandomSource.create(l.getSeed() ^ (x*341873128712L+z*132897987541L));
        int total=0;
        Mix choice=null;
        for (var mix : MIXES) if (mix.accepts(biome)) {
            total+=mix.weight;
            if (random.nextInt(total)<mix.weight) choice=mix;
        }
        return new Deposit(l.getDataStorage().computeIfAbsent(TYPE),x+","+z,choice);
    }
    static boolean mine(MachineEntity m) {
        int cost=CONFIG.excavatorCost;
        if (m.energy<cost) return false;
        if (m.deposit==null) m.deposit=at((ServerLevel)m.getLevel(),m.getBlockPos());
        var deposit=m.deposit;
        if (deposit.mix==null || deposit.remaining()==0) return false;
        if (m.progress>=44) {
            var out=m.outputs();
            if (m.pendingOre==null) {
                m.pendingOre=deposit.mix.roll(m.getLevel().getRandom()).stack(1);
                m.setChanged();
            }
            if (!Processing.insert(out,m.pendingOre.copy())) return false;
            m.commit(out);
            m.pendingOre=null;
            deposit.deplete();
            m.progress=0;
        } else m.progress++;
        m.energy-=cost;
        m.setChanged();
        return true;
    }
}
