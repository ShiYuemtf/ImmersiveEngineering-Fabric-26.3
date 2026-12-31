package blusunrize.immersiveengineering.fabric;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.impl.client.gametest.world.TestWorldSaveImpl;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Block;
import java.nio.file.*;
import java.io.*;
import java.util.*;
import static blusunrize.immersiveengineering.fabric.ImmersiveEngineering.*;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;

/** Test-only integrated world. Never open a path supplied by a player. */
public final class SaveCycles implements FabricClientGameTest {
    private static final String OIL=MODID+":creosote", COIL="wirecoil_copper";
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("IE save: "+what);
    }
    private static MachineEntity put(ServerLevel l, BlockPos p, String name) {
        l.setBlockAndUpdate(p,BLOCKS.get(name).defaultBlockState().setValue(HORIZONTAL_FACING,Direction.EAST));
        return Objects.requireNonNull(Grid.at(l,p),name);
    }
    private static ItemStack named(int count) {
        var s=new ItemStack(Items.IRON_INGOT,count);
        s.set(DataComponents.CUSTOM_NAME, Component.literal("长存测试 · 26.3"));
        return s;
    }
    // A separate 39/40 chunk boundary, well outside player tickets.
    private static final BlockPos REMOTE=new BlockPos(639,140,6);
    private static void remote(ServerLevel l,int round) {
        var p=REMOTE;
        var a=p.west(3); var b=p.east(3);
        var controller=p.above(4);
        if (round==1) {
            l.getChunkAt(a);
            l.getChunkAt(b);
            l.setBlockAndUpdate(p.west(15).above(10),Blocks.STONE.defaultBlockState());
            for (int x=-7;x<=4;x++) for (int z=-5;z<=5;z++)
                l.setBlockAndUpdate(p.offset(x,-1,z),Blocks.STONE.defaultBlockState());
            check(Grid.connect(put(l,a,"connector_lv"),put(l,b,"connector_lv"),COIL),"remote connect");
            for(int x=0;x<3;x++) for(int y=0;y<3;y++) for(int z=0;z<3;z++)
                l.setBlockAndUpdate(controller.offset(x,y,z),BLOCKS.get("cokebrick").defaultBlockState());
            check(Assembly.form(l,controller,Direction.SOUTH),"remote form");
            System.out.println("IE remote: assembled and connected across 39/40");
        } else if (round==2) {
            l.getChunkAt(a);
            check(!l.isLoaded(b),"unexpected ticket on other end");
            var node=Grid.at(l,a);
            check(COIL.equals(node.wires.get(b)),"remote persisted");
            Grid.disconnect(node);
            check(node.wires.isEmpty() && !l.isLoaded(b),"disconnect must not load other end");
            var m=Grid.at(l,controller);
            check(m.plan.check(l,controller,m.anchor,m.rotation,true)==Assembly.Check.UNLOADED,"partial structure pauses");
            // Isolate the mod's dismantling path from vanilla block break notifications.
            l.setBlock(controller,Blocks.AIR.defaultBlockState(),Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            check(!l.isLoaded(b),"dismantle must not load other chunk");
            System.out.println("IE remote: cut and dismantled with chunk 40 unloaded");
            check(!l.isLoaded(p.west(16)),"unexpected ticket on control side");
            l.removeBlock(p.west(15).above(10),false);
            System.out.println("IE remote: vanilla stone break loaded adjacent chunk="+l.isLoaded(p.west(16)));
        } else if (round==3) {
            check(Grid.at(l,a).wires.isEmpty() && Grid.at(l,b).wires.isEmpty(),"stale connection survived");
            check(!l.getDataStorage().computeIfAbsent(Grid.Cuts.TYPE).consume(b,a),"pending cut not reconciled");
            int restored=0;
            for(int x=0;x<3;x++) for(int y=0;y<3;y++) for(int z=0;z<3;z++) {
                var q=controller.offset(x,y,z);
                if (q.equals(controller)) check(l.isEmptyBlock(q),"broken controller restored twice");
                else { check(l.getBlockState(q).is(BLOCKS.get("cokebrick")),"orphan shell "+q); restored++; }
            }
            var coils=l.getEntities(net.minecraft.world.entity.EntityTypes.ITEM,new net.minecraft.world.phys.AABB(p).inflate(8),
                    e->e.getItem().getItem()==item(COIL));
            check(coils.stream().mapToInt(e->e.getItem().getCount()).sum()==1,"refund once: "+coils);
            check(Grid.connect(Grid.at(l,a),Grid.at(l,b),COIL),"reconnect");
            System.out.println("IE remote: restored="+restored+" refund=1 reconnect=OK");
        } else if (round==4) {
            check(COIL.equals(Grid.at(l,a).wires.get(b)) && COIL.equals(Grid.at(l,b).wires.get(a)),"stale cut removed new wire");
            l.setChunkForced(39,0,false);
            System.out.println("IE remote: new link survived restart");
        }
    }
    private static void fixtures(ServerLevel l, BlockPos p, int round) {
        boolean create=round==0;
        int i=0, parts=0;
        for (Assembly plan:Assembly.TEMPLATES) {
            var base=p.offset(-1,10+i++*9,-1);
            BlockPos trigger=null;
            for (var part:plan.parts()) {
                var q=base.offset(part.x(),part.y(),part.z());
                l.getChunkAt(q);
                if (part.name().equals(id(plan.trigger()).toString())) trigger=q;
                if (create) l.setBlockAndUpdate(q,BuiltInRegistries.BLOCK.getOptional(
                        Identifier.parse(part.name())).orElseThrow().defaultBlockState());
            }
            if (create) check(Assembly.form(l,trigger,Direction.SOUTH),"form "+plan.machine());
            var m=Grid.at(l,trigger);
            check(m!=null && m.name.equals(plan.machine()) && m.plan.check(l,trigger,m.anchor,m.rotation,true)
                    == Assembly.Check.READY, "controller "+plan.machine());
            for (var part:plan.parts()) if (!part.name().equals("minecraft:air")) {
                check(Grid.at(l,base.offset(part.x(),part.y(),part.z()))==m, "part "+part);
                parts++;
            }
            switch (plan.machine()) {
                case "coke_oven" -> {
                    if (create) {
                        m.setItem(0,new ItemStack(Items.COAL,7));
                        for (int t=0;t<1729;t++) check(Processing.tick(m),"oven startup");
                        l.setBlockAndUpdate(trigger.east(),Blocks.REDSTONE_BLOCK.defaultBlockState());
                    }
                    check(m.progress==1729 && m.batch==7 && m.getItem(0).getCount()==7 &&
                            m.getItem(18).isEmpty() && m.amount==0,"paused oven "+m.progress);
                }
                case "tank" -> {
                    if (create) check(m.receive(OIL,511999),"tank fill");
                    check(m.fluid.equals(OIL) && m.amount==511999,"tank");
                }
                case "silo" -> {
                    if (create) {
                        for (int j=0;j<648;j++) { m.setItem(0,named(64)); m.storeItems(); }
                    }
                    check(m.storedCount==41408 && ItemStack.matches(m.stored,named(1))
                            && ItemStack.matches(m.getItem(18),named(64)),"silo");
                }
                case "refinery" -> {
                    if (create) {
                        check(m.receive(MODID+":ethanol",11991),"ethanol");
                        check(m.receive(MODID+":plantoil",17),"oil");
                    }
                    check(m.inputs.equals(Map.of(MODID+":ethanol",11991,MODID+":plantoil",17)),"refinery");
                }
                case "excavator" -> {
                    if (create) { m.progress=44; m.pendingOre=named(1); m.setChanged(); }
                    check(m.progress==44 && ItemStack.matches(m.pendingOre,named(1)),"pending ore");
                }
            }
        }
        var a=p.west(3); var b=p.east(3);
        var dep=Minerals.at(l,p);
        var cuts=l.getDataStorage().computeIfAbsent(Grid.Cuts.TYPE);
        if (create) {
            check(Grid.connect(put(l,a,"connector_lv"),put(l,b,"connector_lv"),COIL),"link");
            var cap=put(l,p.north(3),"capacitor_hv"); cap.energy=3999999; cap.setChanged();
            put(l,p.south(3),"reinforced_crate").setItem(26,named(9));
            put(l,p.south(5).west(),"fluid_pipe").fill(OIL,11999);
            put(l,p.south(5),"wooden_barrel");
        } else {
            check(COIL.equals(Grid.at(l,a).wires.get(b)) && COIL.equals(Grid.at(l,b).wires.get(a)),"wire");
            check(Grid.at(l,p.north(3)).energy==3999999,"capacitor");
            check(ItemStack.matches(Grid.at(l,p.south(3)).getItem(26),named(round+8)),"crate");
            check(Grid.at(l,p.south(5)).amount==11999 && Grid.at(l,p.south(5).west()).amount==0,"pipe");
            check(cuts.consume(b.above(),a.above()) && !cuts.consume(b.above(),a.above()),"pending cut");
            Grid.at(l,p.south(3)).setItem(26,named(round+9));
        }
        check(dep.remaining()==38400-round,"depletion "+dep.remaining());
        dep.deplete();
        cuts.mark(a.above(),b.above());
        System.out.println("IE save PASS round="+round+" tick="+l.getGameTime()+" structures="+i+
                " positions="+parts+" silo=41472 tank=511999 remaining="+dep.remaining());
    }
    private static void changedSettings(ServerLevel l,BlockPos p) {
        var cap=Grid.at(l,p.north(3));
        check(Grid.capacity(cap)==300000 && cap.energy==3999999,"lowered HV capacity");
        check(CONFIG.speed==0.25,"changed time multiplier");
        int i=0;
        for (var plan:Assembly.TEMPLATES) {
            var base=p.offset(-1,10+i++*9,-1);
            if (!plan.machine().equals("coke_oven")) continue;
            var m=Grid.at(l,base);
            check(m.progress==1729 && Processing.RECIPES[m.recipe].duration()==1500,"changed duration");
            for (int t=1729;t<6000;t++) {
                check(Processing.tick(m),"resume legacy batch at "+t);
                if (t<5999) check(m.progress==t+1 && m.getItem(18).isEmpty(),"premature completion");
            }
            check(m.getItem(0).isEmpty() && m.countItem(item("coal_coke"))==7 && m.amount==3500,"legacy completion");
            m.setItem(0,new ItemStack(Items.COAL));
            for (int t=0;t<1500;t++) check(Processing.tick(m),"new cycle");
            check(m.countItem(item("coal_coke"))==8 && m.amount==4000,"new duration applies next batch");
            System.out.println("IE config PASS stored=3999999 capacity=300000 oldDuration=6000 newDuration=1500");
            return;
        }
        throw new AssertionError("No oven in fixture");
    }
    @Override public void runTest(ClientGameTestContext context) {
        try { run(context); } catch(IOException e) { throw new UncheckedIOException(e); }
    }
    private void run(ClientGameTestContext context) throws IOException {
        var marker=Path.of("ie-test-world.txt");
        String mode=System.getProperty("ie.soak");
        if ("seed".equals(mode)) {
            try (var world=context.worldBuilder().create()) {
                var conn=world.getConnection();
                conn.waitForChunksDownload();
                var p=world.getServer().computeOnServer(s -> {
                    var here=conn.getServerPlayer().blockPosition();
                    var origin=new BlockPos(here.getX()&~15,105,here.getZ()&~15);
                    fixtures(conn.getServerLevel(),origin,0);
                    return origin;
                });
                context.waitTicks(140);
                world.getServer().runOnServer(s -> check(s.saveEverything(false,true,true),"seed flush"));
                Files.writeString(marker,world.getWorldSave().getSaveDirectory().getFileName()+"\n"+p.asLong()+"\n1\n");
            }
        } else {
            var lines=Files.readAllLines(marker);
            Path dir=context.computeOnClient(c->c.getLevelSource().getBaseDir()).resolve(lines.getFirst());
            var save=new TestWorldSaveImpl(context,dir);
            var p=BlockPos.of(Long.parseLong(lines.get(1)));
            int start=Integer.parseInt(lines.get(2));
            int count=mode.equals("config") ? 1 : Integer.parseInt(mode);
            for (int n=start;n<start+count;n++) {
                int round=n;
                try (var world=save.open()) {
                    world.getConnection().waitForChunksDownload();
                    if (round==3 || round==4) world.getServer().runOnServer(s -> {
                        s.overworld().setChunkForced(39,0,true);
                        s.overworld().getChunkAt(REMOTE);
                        s.overworld().getChunkAt(REMOTE.east());
                    });
                    context.waitTicks(100);
                    world.getServer().runOnServer(s -> {
                        remote(s.overworld(),round);
                        fixtures(s.overworld(),p,round);
                        if (mode.equals("config")) changedSettings(s.overworld(),p);
                        check(s.saveEverything(false,true,true),"flush "+round);
                    });
                }
                Files.writeString(marker,lines.getFirst()+"\n"+p.asLong()+"\n"+(round+1)+"\n");
            }
        }
        System.out.println("IE save CLOSED mode="+mode);
    }
}
