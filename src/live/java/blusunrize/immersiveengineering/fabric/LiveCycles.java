package blusunrize.immersiveengineering.fabric;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.impl.client.gametest.world.TestWorldSaveImpl;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static blusunrize.immersiveengineering.fabric.ImmersiveEngineering.*;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;

/** Test-only Beta writer and current reader. Every observation resolves the BEs again. */
public final class LiveCycles implements FabricClientGameTest {
    private static final BlockPos PRESS=new BlockPos(0,105,4), GARDEN=PRESS.south(4),
            FURNACE=PRESS.above(6), CRATE=PRESS.south(7);
    private static final String WATER="minecraft:water";
    private static final Path MARKER=Path.of("ie-live.txt");
    private static void check(boolean ok,String what) {
        if (!ok) throw new AssertionError("IE live: "+what);
    }
    private static MachineEntity device(ServerLevel l,BlockPos p,String name) {
        l.setBlockAndUpdate(p,BLOCKS.get(name).defaultBlockState().setValue(HORIZONTAL_FACING,Direction.EAST));
        return Objects.requireNonNull(Grid.at(l,p),name);
    }
    private static MachineEntity form(ServerLevel l,BlockPos p,String name) {
        var plan=Arrays.stream(Assembly.TEMPLATES).filter(a->a.machine().equals(name)).findFirst().orElseThrow();
        int anchor=0;
        while (!plan.parts()[anchor].name().equals(id(plan.trigger()).toString())) anchor++;
        for (var part:plan.parts()) {
            var q=plan.position(p,anchor,0,part);
            l.getChunkAt(q);
            l.setBlockAndUpdate(q,BuiltInRegistries.BLOCK.getOptional(Identifier.parse(part.name())).orElseThrow().defaultBlockState());
        }
        check(Assembly.form(l,p,Direction.SOUTH),"form "+name);
        return Grid.at(l,p);
    }
    private static void seed(ServerLevel l) {
        var press=form(l,PRESS,"metal_press");
        for (int i=0;i<9;i++) press.setItem(i,new ItemStack(Items.IRON_INGOT,64));
        press.setItem(10,new ItemStack(item("mold_plate")));
        var cap=device(l,PRESS.above(3),"capacitor_hv");
        cap.energy=3999999;
        cap.setChanged();
        var oven=form(l,FURNACE,"blast_furnace");
        oven.setItem(0,new ItemStack(Items.IRON_INGOT,64));
        oven.setItem(9,new ItemStack(item("coal_coke"),64));
        var garden=device(l,GARDEN,"cloche");
        garden.setItem(0,new ItemStack(Items.WHEAT_SEEDS));
        garden.setItem(10,new ItemStack(Items.DIRT));
        garden.energy=96000;
        check(device(l,GARDEN.west(),"fluid_pipe").receive(WATER,11997),"prime");
        device(l,CRATE,"reinforced_crate").setItem(0,new ItemStack(Items.EMERALD,1));
    }
    private static int observe(ServerLevel l,int round,int token) {
        var press=Grid.at(l,PRESS);
        var cap=Grid.at(l,PRESS.above(3));
        int plates=press.countItem(item("plate_iron"));
        int work=plates*60+press.progress;
        check(work>0 && press.countItem(Items.IRON_INGOT)+plates==576 &&
                press.countItem(item("mold_plate"))==1,"press input");
        check(cap.energy+press.energy+work*40==3999999,"IF "+work+" "+cap.energy+" "+press.energy);
        var garden=Grid.at(l,GARDEN);
        int wheat=garden.countItem(Items.WHEAT);
        check(wheat%2==0 && garden.energy+(wheat/2*640+garden.progress)*8==96000,"cloche energy");
        check(garden.inputs.getOrDefault(WATER,0)+Grid.at(l,GARDEN.west()).amount+wheat/2*250==11997,"water");
        var oven=Grid.at(l,FURNACE);
        int steel=oven.countItem(item("ingot_steel"));
        check(steel==oven.countItem(item("slag")) && steel+oven.countItem(Items.IRON_INGOT)==64,"steel");
        check((64-oven.countItem(item("coal_coke")))*1200==steel*1200+oven.progress+oven.fuel,"fuel");
        check(Grid.at(l,CRATE).countItem(Items.EMERALD)==token,"commit token "+token);
        System.out.println("IE live PASS round="+round+" token="+token+" work="+work+" plates="+plates+
                " press="+press.progress+" wheat="+wheat+" garden="+garden.progress+" steel="+steel+
                " furnace="+oven.progress+" IF="+(cap.energy+press.energy));
        return work;
    }
    @Override public void runTest(ClientGameTestContext context) {
        try {
            String mode=System.getProperty("ie.live");
            if ("writer".equals(mode)) {
                try (var world=context.worldBuilder().create()) {
                    world.getConnection().waitForChunksDownload();
                    world.getServer().runOnServer(s->seed(s.overworld()));
                    context.waitTicks(137);
                    int work=world.getServer().computeOnServer(s-> {
                        int t=observe(s.overworld(),0,1);
                        check(s.saveEverything(false,true,true),"writer flush");
                        return t;
                    });
                    Files.writeString(MARKER,world.getWorldSave().getSaveDirectory().getFileName()+"\n"+work+"\n");
                }
            } else read(context,mode);
            System.out.println("IE live CLOSED mode="+mode);
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }
    private static final List<BlockPos> OUTPOSTS=List.of(new BlockPos(639,140,6),new BlockPos(-641,140,6),
            new BlockPos(639,140,646),new BlockPos(-641,140,-634));
    private static void reload(net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext server) {
        for (int step=0;step<=8;step++) {
            int n=step;
            server.runOnServer(s-> {
                var l=s.overworld();
                for (var p:OUTPOSTS) {
                    l.setChunkForced(p.getX()>>4,p.getZ()>>4,true);
                    l.getChunkAt(p);
                    l.getChunkAt(p.east());
                    if (n==0) {
                        form(l,p,"metal_press");
                        device(l,p.above(5),"fluid_pipe").receive(WATER,11999);
                        device(l,p.above(5).east(),"wooden_barrel");
                        check(Grid.connect(device(l,p.above(8),"connector_lv"),
                                device(l,p.above(8).east(),"connector_lv"),"wirecoil_copper"),"wire");
                    }
                    var m=Grid.at(l,p);
                    check(m!=null && Grid.at(l,p.east())==m && m.countItem(Items.IRON_INGOT)==n,"remote press "+p);
                    check(Grid.at(l,p.above(5)).amount+Grid.at(l,p.above(5).east()).amount==11999,"pipe "+p);
                    check(Grid.at(l,p.above(8)).wires.size()==1 && Grid.at(l,p.above(8).east()).wires.size()==1,"wire "+p);
                    m.setItem(0,new ItemStack(Items.IRON_INGOT,n+1));
                }
            });
            server.waitFor(s->OUTPOSTS.stream().allMatch(p->Grid.at(s.overworld(),p.above(5).east()).amount>=Math.min(11999,(n+1)*1500)),500);
            server.runOnServer(s->OUTPOSTS.forEach(p->s.overworld().setChunkForced(p.getX()>>4,p.getZ()>>4,false)));
            int waited=server.waitFor(s->OUTPOSTS.stream().allMatch(p->!s.overworld().isLoaded(p) &&
                    !s.overworld().isLoaded(p.east())),800);
            System.out.println("IE reload PASS cycle="+n+" unloaded=8 waited="+waited);
        }
    }
    private static void copy(Path src,Path dest) throws IOException {
        check(src.getParent().equals(dest.getParent()) && Files.isRegularFile(src.resolve("level.dat")),"source");
        try (var files=Files.walk(src)) {
            for (var file:files.toList()) {
                if (file.getFileName().toString().equals("session.lock")) continue;
                check(!Files.isSymbolicLink(file),"link");
                Files.copy(file,dest.resolve(src.relativize(file)));
            }
        }
    }
    private void read(ClientGameTestContext context,String mode) throws IOException {
        var saves=context.computeOnClient(c->c.getLevelSource().getBaseDir()).toAbsolutePath().normalize();
        check(saves.equals(Path.of("saves").toAbsolutePath().normalize()) && saves.startsWith("E:\\"),"test directory");
        boolean restore="restore".equals(mode);
        var marker=Files.readAllLines(restore ? Path.of("ie-flush.txt") : MARKER);
        var src=saves.resolve(marker.getFirst()).normalize();
        var dir=saves.resolve("IE-"+mode+"-"+System.currentTimeMillis());
        copy(src,dir);
        int work=Integer.parseInt(marker.get(1));
        for (int n=1;n<=(restore?1:6);n++) {
            int round=n;
            var save=new TestWorldSaveImpl(context,dir);
            try (var world=save.open()) {
                world.getConnection().waitForChunksDownload();
                var server=world.getServer();
                if (round==2) reload(server);
                context.waitTicks(restore?80:215);
                int previous=work;
                work=server.computeOnServer(s->{
                    var l=s.overworld();
                    int t=observe(l,round,restore ? 7 : round);
                    check(t>previous,"no progress since save");
                    if (!restore && round==6) {
                        check(Grid.at(l,FURNACE).countItem(item("ingot_steel"))>0 && Grid.at(l,GARDEN).countItem(Items.WHEAT)>=4,
                                "no harvest/steel");
                    }
                    Grid.at(l,CRATE).setItem(0,new ItemStack(Items.EMERALD,round+1));
                    check(s.saveEverything(false,true,true),"flush "+round);
                    if (!restore && round==6) {
                        // Copy flushed regions on the server thread, before the normal shutdown save.
                        var snapshot=saves.resolve("IE-flush-"+System.currentTimeMillis());
                        copy(dir,snapshot);
                        Files.writeString(Path.of("ie-flush.txt"),snapshot.getFileName()+"\n"+t+"\n");
                        Grid.at(l,CRATE).setItem(0,new ItemStack(Items.EMERALD,35));
                        System.out.println("IE live FLUSH token=7 later=35 work="+t);
                    }
                    return t;
                });
            }
        }
    }
}
