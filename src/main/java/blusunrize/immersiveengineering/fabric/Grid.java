package blusunrize.immersiveengineering.fabric;

import net.minecraft.core.*;
import com.mojang.serialization.Codec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.*;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import java.util.*;
import static blusunrize.immersiveengineering.fabric.ImmersiveEngineering.*;

final class Grid {
    static boolean validLink(MachineEntity node, BlockPos end, String coil) {
        return coil.startsWith("wirecoil_") && ITEMS.containsKey(coil) &&
                node.name.startsWith("connector_"+tier(coil)) && !end.equals(node.getBlockPos()) &&
                node.getBlockPos().distSqr(end)<=128*128;
    }
    static String tier(String coil) {
        return coil.contains("copper") ? "lv" : coil.contains("electrum") ? "mv" : "hv";
    }
    static MachineEntity at(Level level, BlockPos p) {
        if (!level.isLoaded(p)) return null;
        var entity = level.getBlockEntity(p);
        if (entity instanceof Shell.Entity part) return part.machine();
        return entity instanceof MachineEntity m ? m : null;
    }
    static boolean connect(MachineEntity a, MachineEntity b, String coil) {
        if (a == null || b == null || a == b || a.getLevel() != b.getLevel()) return false;
        if (!validLink(a,b.getBlockPos(),coil) || !validLink(b,a.getBlockPos(),coil)) return false;
        for (var m : List.of(a,b)) {
            prune(m);
            if (m.wires.size() >= (m.name.endsWith("relay") ? 8 : 1)) return false;
        }
        int length = CONFIG.wires.get(tier(coil)).length();
        if (a.wires.containsKey(b.getBlockPos()) || a.getBlockPos().distSqr(b.getBlockPos()) > length*length) return false;
        // A replaced, empty endpoint cannot prune an old pending cut by itself.
        // Both endpoints are loaded now, so retire any tombstone before reconnecting.
        Cuts.get(a).consume(a.getBlockPos(),b.getBlockPos());
        Cuts.get(b).consume(b.getBlockPos(),a.getBlockPos());
        a.wires.put(b.getBlockPos(), coil);
        b.wires.put(a.getBlockPos(), coil);
        a.sync();
        b.sync();
        return true;
    }
    // A cut made with the other endpoint unloaded must survive a restart. Only the first end refunds the coil.
    static final class Cuts extends SavedData {
        static final SavedDataType<Cuts> TYPE = new SavedDataType<>(id("wire_cuts"), ()->new Cuts(List.of()),
                Codec.STRING.listOf().xmap(Cuts::new,c->List.copyOf(c.pending)),null);
        final Set<String> pending;
        Cuts(List<String> cuts) { pending=new HashSet<>(cuts); }
        static Cuts get(MachineEntity node) {
            return ((ServerLevel)node.getLevel()).getDataStorage().computeIfAbsent(TYPE);
        }
        void mark(BlockPos from, BlockPos to) {
            if (pending.add(to.asLong()+":"+from.asLong())) setDirty();
        }
        boolean consume(BlockPos from, BlockPos to) {
            if (!pending.remove(from.asLong()+":"+to.asLong())) return false;
            setDirty();
            return true;
        }
    }
    private static void prune(MachineEntity node) {
        if (node.wires.isEmpty()) return;
        if (node.wires.entrySet().removeIf(edge -> {
            BlockPos from=node.getBlockPos(), to=edge.getKey();
            if (Cuts.get(node).consume(from,to)) return true;
            if (!node.getLevel().isLoaded(to)) return false;
            var other=at(node.getLevel(),to);
            return other==null || !edge.getValue().equals(other.wires.get(from));
        })) node.sync();
    }
    static void disconnect(MachineEntity a) {
        if (a.wires.isEmpty()) return;
        for (var edge : a.wires.entrySet()) {
            BlockPos from=a.getBlockPos(),to=edge.getKey();
            if (!validLink(a,to,edge.getValue()) || Cuts.get(a).consume(from,to)) continue;
            if (a.getLevel().isLoaded(to)) {
                MachineEntity b = at(a.getLevel(), to);
                // A stale endpoint may now be a pipe or machine without a mutable wire table.
                if (b==null || !edge.getValue().equals(b.wires.get(from))) continue;
                b.wires.remove(from);
                b.sync();
            } else Cuts.get(a).mark(from,to);
            Block.popResource(a.getLevel(), a.getBlockPos(), new ItemStack(item(edge.getValue())));
        }
        a.wires.clear();
        a.sync();
    }
    static final class Throughput {
        private long tick=Long.MIN_VALUE;
        int sent, received;
        final Map<BlockPos,Integer> wires=new HashMap<>();
        Throughput at(long time) {
            if (tick!=time) {
                tick=time;
                sent=received=0;
                wires.clear();
            }
            return this;
        }
    }
    // Each edge has one budget for both directions, even if multiple sources traverse it.
    record Path(MachineEntity node, double efficiency, Path parent, int rate) {
        private Map<BlockPos,Integer> ledger(long time) {
            return (node.getBlockPos().compareTo(parent.node.getBlockPos())<0 ? node : parent.node)
                    .throughput(time).wires;
        }
        private BlockPos key() {
            return node.getBlockPos().compareTo(parent.node.getBlockPos())<0 ? parent.node.getBlockPos() : node.getBlockPos();
        }
        int available(int limit, long time) {
            for (Path p=this; p.parent!=null; p=p.parent)
                limit=Math.min(limit,p.rate-p.ledger(time).getOrDefault(p.key(),0));
            return limit;
        }
        void charge(int spent, long time) {
            for (Path p=this; p.parent!=null; p=p.parent) p.ledger(time).merge(p.key(),spent,Integer::sum);
        }
    }
    static int capacity(MachineEntity m) {
        var cfg = CONFIG.wires.get(m.name.replace("capacitor_", ""));
        return cfg == null ? MachineEntity.ENERGY_CAPACITY : cfg.capacity();
    }
    static int rate(MachineEntity m) {
        var cfg = CONFIG.wires.get(m.name.replace("capacitor_", ""));
        return cfg == null ? 32768 : cfg.io();
    }
    static boolean receiver(MachineEntity m) {
        return m.name.equals("electric_lantern") || m.name.equals("fluid_pump") || m.name.equals("cloche") ||
            m.name.startsWith("capacitor_") && !m.name.endsWith("creative")
            || m.plan != null && !Set.of("coke_oven", "alloy_smelter", "blast_furnace", "advanced_blast_furnace",
                "tank", "silo", "diesel_generator").contains(m.name);
    }
    static void distribute(MachineEntity source) {
        Level level = source.getLevel();
        long now=level.getGameTime();
        var output=source.throughput(now);
        int remaining = Math.min(source.energy, rate(source)-output.sent);
        if (remaining<=0) return;
        Set<BlockPos> visited = new HashSet<>();
        Queue<Path> search = new ArrayDeque<>();
        search.add(new Path(source, 1, null, 0));
        visited.add(source.getBlockPos());
        while (!search.isEmpty() && remaining>0 && visited.size()<512) {
            Path path = search.remove();
            MachineEntity node = path.node;
            if (!node.name.endsWith("relay")) for (Direction dir : Direction.values()) {
                if (node == source && source.name.startsWith("capacitor_") && !source.name.endsWith("creative") && dir != Direction.DOWN) continue;
                BlockPos pos = node.getBlockPos().relative(dir);
                MachineEntity next = at(level, pos);
                if (next == null || visited.contains(next.getBlockPos())) continue;
                if (node == source && next.name.startsWith("connector_") && !next.name.endsWith("relay")) {
                    visited.add(next.getBlockPos());
                    search.add(new Path(next, 1, null, 0));
                } else if ((node==source || path.parent!=null) && receiver(next)) {
                    if (next.name.startsWith("capacitor_") && dir == Direction.UP) continue;
                    var input=next.throughput(now);
                    int limit = Math.min(rate(next)-input.received, capacity(next)-next.energy);
                    int available=path.available(remaining,now);
                    int moved = Math.min(limit, (int)(available*path.efficiency));
                    if (moved<=0) continue;
                    int spent = Math.min(available, (int)Math.ceil(moved/path.efficiency));
                    path.charge(spent,now);
                    output.sent+=spent;
                    input.received+=moved;
                    source.energy -= spent;
                    remaining -= spent;
                    next.energy += moved;
                    next.setChanged();
                    source.setChanged();
                }
            }
            for (var link : node.wires.entrySet()) {
                if (visited.contains(link.getKey())) continue;
                MachineEntity next = at(level, link.getKey());
                if (next == null || !link.getValue().equals(next.wires.get(node.getBlockPos()))) continue;
                var settings = CONFIG.wires.get(tier(link.getValue()));
                double length = Math.sqrt(node.getBlockPos().distSqr(link.getKey()));
                double loss = settings.loss()*length/Math.max(1, settings.length());
                if (loss>=1 || length>settings.length()) continue;
                var extended=new Path(next,path.efficiency*(1-loss),path,settings.rate());
                if (extended.available(remaining,now)>0) {
                    visited.add(link.getKey());
                    search.add(extended);
                }
            }
        }
    }
    static int temperature(Block b) {
        if (b==Blocks.LAVA) return 1300;
        if (b==Blocks.MAGMA_BLOCK) return 1000;
        if (b==Blocks.WATER) return 300;
        if (b==Blocks.ICE || b==Blocks.PACKED_ICE) return 260;
        if (b==Blocks.BLUE_ICE) return 200;
        return 0;
    }
    static void tick(MachineEntity m) {
        Level l = m.getLevel();
        BlockPos p = m.getBlockPos();
        int produced = 0;
        switch (m.name) {
            case "capacitor_creative" -> produced = capacity(m);
            case "dynamo" -> {
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    BlockPos rotor = p.relative(d);
                    if (!l.isLoaded(rotor)) continue;
                    Block block = l.getBlockState(rotor).getBlock();
                    if (block==BLOCKS.get("windmill") && l.canSeeSky(rotor.above()))
                        produced += (int)(CONFIG.dynamo*(l.isRaining()?8:4));
                    if (block==BLOCKS.get("watermill") && waterAtWheel(l,rotor))
                        produced += (int)(CONFIG.dynamo*6);
                }
            }
            case "thermoelectric_generator" -> {
                for (Direction d : List.of(Direction.UP, Direction.NORTH, Direction.EAST)) {
                    if (!l.isLoaded(p.relative(d)) || !l.isLoaded(p.relative(d.getOpposite()))) continue;
                    int a=temperature(l.getBlockState(p.relative(d)).getBlock());
                    int b=temperature(l.getBlockState(p.relative(d.getOpposite())).getBlock());
                    if (a*b>0) produced += (int)(CONFIG.thermo*Math.sqrt(Math.abs(a-b))/2);
                }
            }
            case "fluid_pipe" -> { pushFluid(m); return; }
            case "capacitor_lv", "capacitor_mv", "capacitor_hv", "diesel_generator" -> {}
            default -> {
                if (m.amount>0) pushFluid(m);
                if (m.name.startsWith("connector_") && l.getGameTime()%40==0) prune(m);
                return;
            }
        }
        if (produced>0 && m.energy<capacity(m)) {
            m.energy=Math.min(m.energy+produced, capacity(m));
            m.setChanged();
        }
        distribute(m);
    }
    static boolean waterAtWheel(Level level, BlockPos pos) {
        for (int i=1;i<=3;i++) if (level.getFluidState(pos.below(i)).is(FluidTags.WATER)) return true;
        return false;
    }
    static void pushFluid(MachineEntity m) {
        var dir = m.getBlockState().getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING);
        if (m.amount<=0) return;
        var pos=m.getBlockPos().relative(dir);
        var target = at(m.getLevel(), pos);
        while (target==m && m.plan!=null) {
            pos=pos.relative(dir);
            target=at(m.getLevel(),pos);
        }
        if (target == null || target==m || (!m.name.equals("fluid_pipe") && !target.name.equals("fluid_pipe"))) return;
        if (target.name.equals("fluid_pipe") && target.getBlockState().getValue(
                net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING)==dir.getOpposite()) return;
        int count = Math.min(Math.min(m.amount,125), target.spaceFor(m.fluid));
        if (target.receive(m.fluid,count)) m.fill(m.fluid,-count);
    }
}
