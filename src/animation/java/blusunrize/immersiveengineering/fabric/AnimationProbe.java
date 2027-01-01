package blusunrize.immersiveengineering.fabric;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.*;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
import static blusunrize.immersiveengineering.fabric.ImmersiveEngineering.*;

/** External test mod. Film the actual renderer, never force a block's running flag. */
public final class AnimationProbe implements FabricClientGameTest {
    // Camera eye and target relative to the bottom corner of the unrotated structure.
    record Shot(String name, double x,double y,double z,double tx,double ty,double tz,int frames) {}
    private static final Shot[] SHOTS={
        new Shot("metal_press",2.2,2,3.3,1.5,1.55,.5,114),
        new Shot("crusher",4.6,5.7,3.4,2.5,2.45,1.5,109),
        new Shot("squeezer",1.65,2.65,5,1,1.65,2,246),
        new Shot("mixer",-.4,4.5,3.5,1,1.65,2,246),
        new Shot("bottling_machine",.15,2.1,3.85,1.5,1.25,1.45,114),
        new Shot("sawmill",3.85,2.6,4,3.35,1.1,1,126),
        new Shot("diesel_generator",1.45,2.1,-2.25,1.5,1.65,.55,105),
        new Shot("auto_workbench",4.15,3.7,4.2,1.6,1.55,1.5,113),
        new Shot("arc_furnace",3.5,5.5,8.4,2.5,2.65,2.5,150),
        new Shot("cloche",1.45,1.85,2.95,.5,1.4,.5,525),
        new Shot("excavator",-6,4.2,4.85,1.5,3.45,5.4,129),
        new Shot("watermill",1.8,1.2,6,.5,.5,.5,125),
        new Shot("windmill",2,1.3,7.8,.5,.5,.5,125)
    };

    private static final Shot[] DETAIL={
        new Shot("mixer",1.5,4.5,1.51,1.5,1.65,1.5,87),
        new Shot("squeezer",1.25,4.6,1.51,1.25,1.65,1.5,87),
        new Shot("diesel_generator",1.5,1.69,.19,1.5,1.69,.57,87),
        new Shot("auto_workbench",2.6,2.78,-.65,1.8,1.55,1.15,87),
        new Shot("excavator",-5.4,3.5,3.5,1.5,3.5,3.5,87),
        new Shot("crusher",2.5,4.5,1.51,2.5,2.45,1.5,87)
    };

    private static BlockPos build(ServerLevel l,BlockPos base,String key,int rotation) {
        var plan=Assembly.BY_NAME.get(key);
        if (plan==null) {
            l.setBlockAndUpdate(base,BLOCKS.get(key).defaultBlockState());
            if (key.equals("watermill")) {
                for (var d: Direction.Plane.HORIZONTAL)
                    l.setBlockAndUpdate(base.below(3).relative(d),Blocks.GLASS.defaultBlockState());
                l.setBlockAndUpdate(base.below(4),Blocks.GLASS.defaultBlockState());
            }
            return base;
        }
        BlockPos trigger=null;
        for (var p:plan.parts()) {
            int x=p.x(), z=p.z();
            // The two 3x3 tanks in the orientation test rotate about their footprint centre.
            for (int r=0;r<rotation;r++) { int old=x; x=2-z; z=old; }
            var pos=base.offset(x,p.y(),z);
            var block=BuiltInRegistries.BLOCK.getOptional(Identifier.parse(p.name())).orElseThrow();
            l.setBlockAndUpdate(pos,block.defaultBlockState());
            if (block==BLOCKS.get(plan.trigger())) trigger=pos;
        }
        if (!Assembly.form(l,trigger,Direction.SOUTH) || !Grid.at(l,trigger).name.equals(key)
                || Grid.at(l,trigger).rotation!=rotation)
            throw new AssertionError("Failed to form "+key);
        return trigger;
    }

    private static ItemStack sample(Processing.Part part) {
        if (!part.id().startsWith("#")) return part.stack(1);
        var tag=TagKey.create(Registries.ITEM,Identifier.parse(part.id().substring(1)));
        return new ItemStack(BuiltInRegistries.ITEM.getTagOrEmpty(tag).iterator().next().value(),part.count());
    }

    private static void load(MachineEntity m) {
        if (m.name.equals("diesel_generator")) {
            m.fill(MODID+":biodiesel",1000);
            return;
        }
        String key=m.name.equals("auto_workbench")?"workbench":m.name;
        var r=Arrays.stream(Processing.RECIPES).filter(p->p.machine().equals(key)).findFirst().orElse(null);
        if (r==null) return;
        int slot=0;
        for (var input:r.inputs()) {
            var stack=sample(input);
            stack.setCount(Math.min(stack.getMaxStackSize(),stack.getCount()*8));
            m.setItem(slot++,stack);
        }
        for (var liquid:r.liquids())
            if (!m.receive(liquid.id(),liquid.count()*8)) throw new AssertionError("fluid "+key);
        if (r.mold()!=null) m.setItem(10,sample(new Processing.Part(r.mold(),1,null)));
        if (r.plant()!=null) m.setItem(0,sample(new Processing.Part(r.plant(),1,null)));
        if (r.blueprint()!=null) {
            m.setItem(10,blueprint(r.blueprint()));
            m.selection=Processing.BLUEPRINTS.get(r.blueprint()).indexOf(r);
        }
    }

    private static void power(MachineEntity m,boolean active) {
        var pos=m.getBlockPos();
        switch (m.name) {
            case "windmill" -> m.getLevel().setBlockAndUpdate(pos.above(8),(active?Blocks.AIR:Blocks.STONE).defaultBlockState());
            case "watermill" -> m.getLevel().setBlockAndUpdate(pos.below(3),(active?Blocks.WATER:Blocks.AIR).defaultBlockState());
            case "diesel_generator" -> m.energy=active?0:MachineEntity.ENERGY_CAPACITY;
            default -> m.energy=active?MachineEntity.ENERGY_CAPACITY:0;
        }
    }

    private record ClientSample(long time,boolean active,long motion,long progress) {}
    private final AtomicInteger written=new AtomicInteger();

    private void capture(Minecraft c,Path file) {
        Screenshot.takeScreenshot(c.gameRenderer.mainRenderTarget(),image -> {
            try (image) {
                image.writeToFile(file);
                written.incrementAndGet();
            } catch (IOException e) { throw new UncheckedIOException(e); }
        });
    }

    private void belts(ClientGameTestContext ctx,TestSingleplayerContext world,BlockPos start) throws IOException {
        var conn=world.getConnection();
        var server=world.getServer();
        var dir=Files.createDirectories(Path.of("belts","conveyor"));
        var p=start.west(3);
        var drop=server.computeOnServer(s->{
            var l=conn.getServerLevel();
            for(int x=-4;x<11;x++) for(int z=-3;z<7;z++)
                l.setBlockAndUpdate(p.offset(x,-1,z),Blocks.SMOOTH_STONE.defaultBlockState());
            for(int x=0;x<6;x++) {
                l.setBlockAndUpdate(p.east(x),BLOCKS.get(x<3?"conveyor_redstone":"conveyor_basic")
                        .defaultBlockState().setValue(HORIZONTAL_FACING,Direction.EAST));
                l.setBlockAndUpdate(p.east(x).below(),Blocks.REDSTONE_BLOCK.defaultBlockState());
            }
            l.setBlockAndUpdate(p.east(6),BLOCKS.get("crate").defaultBlockState());
            var item=new ItemEntity(l,p.getX()+.5,p.getY()+.28,p.getZ()+.5,new ItemStack(Items.DIAMOND,7),0,0,0);
            l.addFreshEntity(item);
            conn.getServerPlayer().teleportTo(l,p.getX()+3.5,p.getY()+1.6,p.getZ()+3.7,Set.of(),180,43,false);
            return item;
        });
        conn.waitForClientboundPackets();
        conn.waitForChunksRender();
        ctx.waitTicks(22);
        try (var out=Files.newBufferedWriter(dir.getParent().resolve("trace.csv"))) {
            out.write("machine,frame,server_tick,signal,offset,delivered,client_tick\n");
            for(int i=0;i<110;i++) {
                int frame=i;
                var row=server.computeOnServer(s->{
                    var l=conn.getServerLevel();
                    boolean signal=l.hasNeighborSignal(p);
                    int delivered=Grid.at(l,p.east(6)).countItem(Items.DIAMOND);
                    if (frame==30 || frame==46 || frame==72)
                        for (int x=0;x<6;x++) l.setBlockAndUpdate(p.east(x).below(),
                                (frame==46?Blocks.REDSTONE_BLOCK:Blocks.SMOOTH_STONE).defaultBlockState());
                    if (frame==109 && (delivered!=7 || !drop.isRemoved())) throw new AssertionError("delivery");
                    return "conveyor,"+frame+","+l.getGameTime()+","+signal+","+(drop.getX()-p.getX())+","+delivered;
                });
                long tick=ctx.computeOnClient(c->{
                    capture(c,dir.resolve("%04d.png".formatted(frame)));
                    return c.level.getGameTime();
                });
                out.write(row+","+tick+"\n");
                ctx.waitTick();
            }
        }
        ctx.waitFor(c->written.get()==110,120);
        System.out.println("IE animation PASS captured=110 delivered=7");
    }

    @Override public void runTest(ClientGameTestContext ctx) {
        try (var world=ctx.worldBuilder().create()) {
            var conn=world.getConnection();
            var server=world.getServer();
            conn.waitForChunksDownload();
            ctx.runOnClient(c -> {
                c.options.gamma().set(1.0);
                if (!c.gui.hud.isHidden()) c.gui.hud.toggle();
            });
            BlockPos start=server.computeOnServer(s -> {
                var player=conn.getServerPlayer();
                var p=player.blockPosition();
                player.setGameMode(GameType.SPECTATOR);
                return new BlockPos(p.getX(),95,p.getZ());
            });
            int total=0;
            String mode=System.getProperty("ie.animation","frames");
            if (mode.equals("belts")) {
                belts(ctx,world,start);
                return;
            }
            boolean detail=mode.equals("detail");
            boolean angles=mode.equals("angles");
            var root=Files.createDirectories(Path.of(mode));
            try (var out=Files.newBufferedWriter(root.resolve("trace.csv"))) {
                out.write("machine,frame,server_tick,lit,progress,cycle,energy,fuel,items,mb,client_tick,running,client_motion,client_progress\n");
                var shots=angles ? new Shot[]{DETAIL[0],DETAIL[1]} : detail?DETAIL:SHOTS;
                for (var shot:shots) for(int r=0;r<(angles?4:1);r++) {
                    int rotation=r;
                    String label=shot.name+(angles?"_"+rotation:"");
                    var dir=root.resolve(label);
                    Files.createDirectories(dir);
                    var base=start;
                    start=start.above(14);
                    var subject=server.computeOnServer(s -> {
                        var level=conn.getServerLevel();
                        var player=conn.getServerPlayer();
                        boolean rotor=shot.name.equals("windmill") || shot.name.equals("watermill");
                        for (int x=-6;x<10;x++) for (int z=-5;z<14;z++)
                            level.setBlockAndUpdate(base.offset(x,rotor?-5:-1,z),Blocks.SMOOTH_STONE.defaultBlockState());
                        var p=build(level,base,shot.name,rotation);
                        var m=Grid.at(level,p);
                        power(m,false);
                        load(m);
                        double dx=shot.tx-shot.x, dz=shot.tz-shot.z;
                        player.teleportTo(level,base.getX()+shot.x,base.getY()+shot.y-player.getEyeHeight(),base.getZ()+shot.z,
                                Set.of(),(float)Math.toDegrees(Math.atan2(-dx,dz)),
                                (float)Math.toDegrees(Math.atan2(shot.y-shot.ty,Math.hypot(dx,dz))),false);
                        return p;
                    });
                    conn.waitForClientboundPackets();
                    conn.waitForChunksRender();
                    ctx.waitFor(c->Grid.at(c.level,subject)!=null,150);
                    ctx.waitTicks(12);
                    boolean rollover=detail && (shot.name.equals("excavator") || shot.name.equals("crusher"));
                    if (rollover) {
                        // Jump only before capture. Both clocks then advance normally through the boundary.
                        long boundary=shot.name.equals("excavator")?24000:48000;
                        server.runOnServer(s->s.getWorldData().overworldData().setGameTime(boundary-99));
                        ctx.runOnClient(c->c.level.setTimeFromServer(boundary-100));
                        ctx.waitFor(c->c.level.getGameTime()==boundary-45,100);
                    } else ctx.waitFor(c->c.level.getGameTime()%60==50,100);
                    int active=0,paused=0;
                    for (int frame=0;frame<shot.frames;frame++) {
                        int i=frame;
                        var file=dir.resolve("%04d.png".formatted(i));
                        String data=server.computeOnServer(s -> {
                            var l=conn.getServerLevel();
                            var m=Grid.at(l,subject);
                            String stat=l.getGameTime()+","+m.getBlockState().getValue(LIT)+","+m.progress+","+m.cycleTicks+
                                    ","+m.energy+","+m.fuel+","+Arrays.stream(m.outputs()).mapToInt(ItemStack::getCount).sum()+","+m.amount;
                            boolean supply=i>10 && (rollover || i<38 || i>54);
                            boolean buffer=shot.name.equals("diesel_generator") || shot.name.equals("excavator");
                            if (i==10 || !rollover && (i==54 || i==38) || i%12==0 && supply && buffer)
                                power(m,rollover || i!=38);
                            return stat;
                        });
                        var state=ctx.computeOnClient(c -> {
                            capture(c,file);
                            long now=c.level.getGameTime();
                            boolean running=c.level.getBlockState(subject).getValue(LIT);
                            var clock=Grid.at(c.level,subject).motion;
                            long elapsed=running?Math.max(0,now-clock.snapshot):0;
                            return new ClientSample(now,running,(clock.ticks+elapsed)%MachineMotion.PERIOD,
                                    Math.min(clock.duration,clock.progress+elapsed));
                        });
                        if (state.active) active++;
                        else if (i>=42 && i<54) paused++;
                        out.write(label+","+i+","+data+","+state.time+","+state.active+","+state.motion+","+state.progress+"\n");
                        ctx.waitTick();
                    }
                    out.flush();
                    total+=shot.frames;
                    int goal=total;
                    ctx.waitFor(c -> written.get()==goal,120);
                    System.out.println("IE animation "+label+" active="+active+" paused="+paused+" frames="+shot.frames);
                    if (active<shot.frames/2 || (rollover?paused!=0:paused<5))
                        throw new AssertionError("Cycle failed: "+shot.name);
                }
            }
            System.out.println("IE animation PASS captured="+total);
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }
}
