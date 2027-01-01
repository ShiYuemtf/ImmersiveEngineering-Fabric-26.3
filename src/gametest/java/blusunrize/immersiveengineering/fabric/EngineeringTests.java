package blusunrize.immersiveengineering.fabric;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Block;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.GameType;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.storage.SavedDataStorage;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import static blusunrize.immersiveengineering.fabric.ImmersiveEngineering.*;

public class EngineeringTests {
    @GameTest
    public void commonConfig(GameTestHelper h) {
        try {
            var dir = Files.createTempDirectory(Path.of("."), "ie-config-");
            var file = dir.resolve("immersiveengineering-common.toml");
            try {
                var defaults = IEConfig.load(file);
                var generated = Files.readString(file);
                h.assertTrue(defaults.ores && defaults.wires.equals(IEConfig.load(file).wires)
                        && generated.lines().filter(line -> !line.startsWith("#") && line.contains("=")).count()==23,
                        "default TOML round trip");
                var custom = "\ufeff[ores]\r\n enabled = false # only new chunks\r\n"
                        + "\t[wires.hv]\r\n\tlossRatio = 2.5E-4\r\n capacitorStorage = 300_000\r\n"
                        + "maxLength = 129\r\ntransferRate = 99999999999\r\n"
                        + "[machines]\r\nexcavator_yield = -1\r\ndynamo_output = NaN\r\n"
                        + "thermoelectric_output = 1e999\r\ntime_multiplier = 0.25 # quick\r\n"
                        + "[tools]\r\nhammer_durability = 65535\r\ncutter_durability = 0\r\n";
                Files.writeString(file, custom);
                var cfg = IEConfig.load(file);
                var hv = cfg.wires.get("hv");
                h.assertTrue(!cfg.ores && cfg.excavatorYield==-1 && cfg.speed==.25 && cfg.hammer==65535
                        && hv.capacity()==300000 && hv.loss()==.00025, "read non-default legacy settings");
                h.assertTrue(hv.length()==32 && hv.rate()==32768 && cfg.dynamo==3 && cfg.thermo==1
                        && cfg.cutter==250 && cfg.excavatorCost==4096 && cfg.wires.get("lv").capacity()==100000,
                        "invalid and missing values fall back independently");
                h.assertTrue(Files.readString(file).equals(custom), "leave existing file intact");
            } finally {
                Files.deleteIfExists(file);
                Files.delete(dir);
            }
            System.out.println("IE common config PASS settings=23 legacy=true fallback=true unchanged=true");
            h.succeed();
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    @GameTest
    public void sharedOutput(GameTestHelper h) {
        var p=h.absolutePos(new BlockPos(1,2,1));
        var m=place(h,p,"metal_press");
        var a=h.makeMockPlayer(GameType.SURVIVAL);
        var b=h.makeMockPlayer(GameType.SURVIVAL);
        var first=new MachineMenu(1,a.getInventory(),m);
        var second=new MachineMenu(2,b.getInventory(),m);
        var batch=new ItemStack(item("plate_iron"),64);
        batch.set(DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.literal("共用成品"));
        m.setItem(18,batch.copy());
        for (int i=0;i<36;i++) a.getInventory().setItem(i,new ItemStack(Items.STONE,64));
        a.getInventory().setItem(2,new ItemStack(item("plate_iron"),1));
        a.getInventory().setItem(6,batch.copyWithCount(61));
        first.quickMoveStack(a,12);
        h.assertTrue(ItemStack.matches(a.getInventory().getItem(6),batch) && a.getInventory().getItem(2).getCount()==1 &&
                ItemStack.matches(m.getItem(18),batch.copyWithCount(61)),"only 3 named plates fit");
        h.assertTrue(first.quickMoveStack(a,12).isEmpty(),"no space");
        var hopper=new net.minecraft.world.SimpleContainer(1);
        var held=m.removeItem(18,1);
        h.assertTrue(HopperBlockEntity.addItem(m,hopper,held,Direction.UP).isEmpty(),"concurrent automation");
        second.quickMoveStack(b,12);
        h.assertTrue(m.isEmpty() && b.getInventory().countItem(item("plate_iron"))==60 &&
                ItemStack.matches(hopper.getItem(0),batch.copyWithCount(1)) && first.quickMoveStack(a,12).isEmpty(),
                "stale menu must not take output twice");
        System.out.println("IE shared PASS output=64 first=3 hopper=1 second=60");
        h.succeed();
    }
    @GameTest
    public void relayLoop(GameTestHelper h) {
        var l=h.getLevel();
        var base=h.absolutePos(new BlockPos(1,15,1));
        int tested=0;
        for (var wire:List.of("wirecoil_copper","wirecoil_copper_ins","wirecoil_electrum","wirecoil_electrum_ins","wirecoil_steel")) {
            var p=base.above(3*tested++);
            var source=place(h,p,"capacitor_creative");
            String plug="connector_"+Grid.tier(wire);
            var start=place(h,p.east(),plug);
            var left=place(h,p.east(2),plug+"_relay");
            var right=place(h,p.east(3),plug+"_relay");
            var other=place(h,p.east(2).south(2),plug+"_relay");
            var end=place(h,p.east(3).south(),plug);
            var sink=place(h,p.east(3).south(2),"cloche");
            h.assertTrue(Grid.connect(start,left,wire) && Grid.connect(left,other,wire) && Grid.connect(other,right,wire) &&
                    Grid.connect(right,left,wire) && Grid.connect(right,end,wire),"cycle "+wire);
            h.assertTrue(!Grid.connect(start,end,wire) && !Grid.connect(left,right,wire),"duplicate "+wire);
            source.energy=100000;
            Grid.distribute(source);
            int received=sink.energy;
            var cfg=CONFIG.wires.get(Grid.tier(wire));
            int expected=(int)(cfg.rate()*Math.pow(1-cfg.loss()/cfg.length(),3));
            h.assertTrue(received==expected && source.energy+received<100000 && source.energy>=100000-cfg.rate(),
                    "loss and path "+wire+" expected "+expected+" got "+received);
            Grid.distribute(source);
            h.assertTrue(sink.energy==received,"one shared rate per tick "+wire);
            Grid.disconnect(right);
            h.assertTrue(end.wires.isEmpty() && left.wires.size()==2 && other.wires.size()==1,"cut loop");
        }
        System.out.println("IE loops PASS wires="+tested+" voltageTiers=3");
        h.succeed();
    }
    @GameTest
    public void blockedSecondary(GameTestHelper h) {
        var m=place(h,h.absolutePos(new BlockPos(1,2,1)),"cloche");
        m.energy=5120;
        m.receive("minecraft:water",250);
        m.setItem(0,new ItemStack(Items.WHEAT_SEEDS));
        m.setItem(10,new ItemStack(Items.DIRT));
        for (int t=0;t<639;t++) h.assertTrue(Processing.tick(m),"grow");
        for (int i=19;i<27;i++) m.setItem(i,new ItemStack(Items.STONE,64));
        m.setItem(18,new ItemStack(Items.WHEAT,62));
        for (int t=0;t<500;t++) h.assertTrue(!Processing.tick(m),"preserve space for seeds");
        h.assertTrue(m.energy==8 && m.progress==639 && m.inputs.get("minecraft:water")==250 && m.countItem(Items.WHEAT)==62,
                "no charge or harvest when a possible byproduct is blocked");
        m.setItem(26,ItemStack.EMPTY);
        h.assertTrue(Processing.tick(m) && m.energy==0 && m.inputs.isEmpty() && m.progress==0 &&
                m.countItem(Items.WHEAT)==64 && m.getItem(0).getCount()==1 && m.getItem(26).getCount()<=1,"one resumed harvest");
        h.succeed();
    }
    @GameTest
    public void replacedEndpoint(GameTestHelper h) {
        var pos=h.absolutePos(new BlockPos(1,2,1));
        var a=place(h,pos,"connector_lv");
        var b=place(h,pos.east(2),"connector_lv");
        var cuts=Grid.Cuts.get(a);
        cuts.mark(pos,pos.east(2));
        h.assertTrue(Grid.connect(a,b,"wirecoil_copper"),"replace");
        h.assertTrue(!cuts.consume(pos.east(2),pos),"pending cut must not delete a new wire");
        Grid.disconnect(b);
        h.assertTrue(a.wires.isEmpty() && b.wires.isEmpty(),"clear both");
        h.assertItemEntityCountIs(item("wirecoil_copper"),new BlockPos(3,2,1),2,1);
        h.succeed();
    }
    @GameTest
    public void brokenShellStopsBatch(GameTestHelper h) {
        var l=h.getLevel();
        var p=h.absolutePos(new BlockPos(1,2,1));
        for (int x=0;x<3;x++) for (int y=0;y<3;y++) for (int z=0;z<3;z++)
            l.setBlockAndUpdate(p.offset(x,y,z),BLOCKS.get("cokebrick").defaultBlockState());
        h.assertTrue(Assembly.form(l,p,Direction.SOUTH),"oven");
        var m=Grid.at(l,p);
        m.setItem(0,new ItemStack(Items.COAL,9));
        m.tick();
        m.progress=m.cycleTicks-1;
        h.assertTrue(m.progress==5999 && m.batch==9,"active batch");
        l.removeBlock(p.east(2).above(2).south(2),false);
        m.tick();
        h.assertTrue(l.getBlockState(p).is(BLOCKS.get("cokebrick")) && m.progress==5999,
                "broken structure completed another batch");
        h.assertItemEntityCountIs(Items.COAL,new BlockPos(3,4,3),1,9);
        h.assertItemEntityCountIs(item("coal_coke"),new BlockPos(3,4,3),2,0);
        h.succeed();
    }
    @GameTest
    public void harvestMatrix(GameTestHelper h) {
        var p=h.absolutePos(new BlockPos(1,2,1));
        var l=h.getLevel();
        int slabs=0, doors=0, ores=0, checked=0;
        var pick=new ItemStack(Items.DIAMOND_PICKAXE);
        for (var e:BLOCKS.entrySet()) {
            var name=e.getKey();
            var state=e.getValue().defaultBlockState();
            if (name.equals("hemp")) {
                var mature=state.setValue(BlockStateProperties.AGE_7,7);
                h.assertTrue(Block.getDrops(mature,l,p,null).stream().anyMatch(it->it.getItem()==item("hemp_fiber")),"fiber");
                name="seed";
            }
            if (structures.contains(name)) {
                for (var plan:Assembly.TEMPLATES) if (plan.machine().equals(name)) { name=plan.trigger(); break; }
            } else if (name.startsWith("ore_") || name.startsWith("deepslate_ore_")) {
                name="raw_"+name.substring(name.indexOf("ore_")+4);
                ores++;
            }
            var expected=item(name);
            var drops=Block.getDrops(state,l,p,null,null,pick);
            h.assertTrue(drops.size()==1 && drops.getFirst().getItem()==expected && drops.getFirst().getCount()==1,
                    "loot "+state+" expected "+name+" got "+drops);
            if (state.hasProperty(BlockStateProperties.SLAB_TYPE)) {
                var two=state.setValue(BlockStateProperties.SLAB_TYPE,net.minecraft.world.level.block.state.properties.SlabType.DOUBLE);
                var stacks=Block.getDrops(two,l,p,null);
                h.assertTrue(stacks.stream().allMatch(it->it.getItem()==expected) &&
                        stacks.stream().mapToInt(ItemStack::getCount).sum()==2,"double "+name);
                slabs++;
            }
            if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
                var top=state.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF,net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER);
                h.assertTrue(Block.getDrops(top,l,p,null).isEmpty(),"duplicate upper door "+name);
                doors++;
            }
            checked++;
        }
        System.out.println("IE drops PASS blocks="+checked+" ores="+ores+" double="+slabs+" doors="+doors);
        h.succeed();
    }
    private static net.minecraft.world.entity.item.ItemEntity beltDrop(GameTestHelper h,BlockPos p,String name,ItemStack stack) {
        var l=h.getLevel();
        l.setBlockAndUpdate(p,BLOCKS.get(name).defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.EAST));
        var drop=new net.minecraft.world.entity.item.ItemEntity(l,p.getX()+.5,p.getY()+.28,p.getZ()+.5,stack,0,0,0);
        l.addFreshEntity(drop);
        return drop;
    }
    @GameTest(maxTicks=13000)
    public void jammedBelts(GameTestHelper h) {
        var l=h.getLevel();
        var p=h.absolutePos(new BlockPos(1,2,1));
        var q=p.south(2);
        var crate=place(h,p.below(),"crate");
        var end=place(h,q.east(),"reinforced_crate");
        for (var m:List.of(crate,end)) for (int i=0;i<27;i++) m.setItem(i,new ItemStack(Items.STONE,64));
        var named=new ItemStack(Items.GOLD_INGOT,9);
        named.set(DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.literal("专用批次"));
        crate.setItem(0,named.copyWithCount(61));
        crate.setItem(1,new ItemStack(Items.GOLD_INGOT,1));
        var down=beltDrop(h,p,"conveyor_dropper",named.copy());
        var side=beltDrop(h,q,"conveyor_basic",new ItemStack(Items.IRON_INGOT,20));
        int delay=Boolean.getBoolean("ie.endurance") ? 12100 : 45;
        h.runAfterDelay(delay,()->{
            h.assertTrue(!down.isRemoved() && down.blockPosition().equals(p) && ItemStack.matches(down.getItem(),named.copyWithCount(6)),
                    "partially inserted drop escaped: "+down.position()+" at "+p);
            h.assertTrue(crate.getItem(0).getCount()==64 && crate.getItem(1).getCount()==1,"component match");
            h.assertTrue(!side.isRemoved() && side.blockPosition().equals(q) && side.getItem().getCount()==20,"jammed belt lost load");
            end.setItem(26,ItemStack.EMPTY);
            crate.setItem(26,ItemStack.EMPTY);
        });
        h.runAfterDelay(delay+12,()->{
            h.assertTrue(down.isRemoved() && side.isRemoved() && ItemStack.matches(crate.getItem(26),named.copyWithCount(6))
                    && end.countItem(Items.IRON_INGOT)==20,"resume delivery once");
            System.out.println("IE jam PASS ticks="+delay+" partial=3 held=6 horizontal=20");
            h.succeed();
        });
    }
    @GameTest(maxTicks=90)
    public void risingAndStoppedBelts(GameTestHelper h) {
        var l=h.getLevel();
        var p=h.absolutePos(new BlockPos(1,2,1));
        var q=p.south(2);
        var high=place(h,p.east().above(),"crate");
        var end=place(h,q.east(),"crate");
        l.setBlockAndUpdate(q.below(),Blocks.REDSTONE_BLOCK.defaultBlockState());
        var up=beltDrop(h,p,"conveyor_vertical",new ItemStack(Items.DIAMOND,17));
        var stop=beltDrop(h,q,"conveyor_redstone",new ItemStack(Items.EMERALD,7));
        h.assertTrue(l.getBlockState(q).getValue(BlockStateProperties.POWERED),"initially locked belt texture");
        h.runAfterDelay(30,()->{
            h.assertTrue(!stop.isRemoved() && stop.blockPosition().equals(q) && end.isEmpty(),"redstone hold");
            l.removeBlock(q.below(),false);
            h.assertTrue(!l.getBlockState(q).getValue(BlockStateProperties.POWERED),"belt texture did not restart");
        });
        h.runAfterDelay(60,()->{
            h.assertTrue(up.isRemoved() && high.countItem(Items.DIAMOND)==17,"lift missed upper crate "+up.position());
            h.assertTrue(stop.isRemoved() && end.countItem(Items.EMERALD)==7,"redstone restart");
            h.succeed();
        });
    }
    @GameTest
    public void animationSaveAndResume(GameTestHelper h) {
        var p=h.absolutePos(new BlockPos(2,2,2));
        var l=h.getLevel();
        var m=place(h,p,"cloche");
        m.energy=5120;
        m.setItem(0,new ItemStack(Items.WHEAT_SEEDS));
        m.setItem(10,new ItemStack(Items.DIRT));
        m.receive("minecraft:water",250);
        for(int i=0;i<37;i++) m.tick();
        m.energy=0;
        m.tick();
        int frozen=m.motion.ticks;
        for(int i=0;i<15;i++) m.tick();
        h.assertTrue(frozen==37 && m.motion.ticks==frozen && m.progress==37,"unpowered machine advanced");
        var packet=m.getUpdateTag(l.registryAccess());
        h.assertTrue(!packet.contains("Items") && !packet.contains("energy") &&
                packet.getIntOr("motionProgress",-1)==37 && packet.getStringOr("motionCrop","").equals("minecraft:wheat"),
                "client must receive crop progress without the inventory");
        var saved=m.saveWithFullMetadata(l.registryAccess());
        for (boolean legacy:new boolean[]{false,true}) {
            if (legacy) {
                saved.remove("motionTicks");
                saved.remove("motionCrop");
            }
            var restored=(MachineEntity)BlockEntity.loadStatic(p,m.getBlockState(),saved,l.registryAccess());
            restored.setLevel(l);
            h.assertTrue(restored.progress==37 && restored.motion.ticks==37,"lost paused clock, legacy="+legacy);
            restored.energy=5000;
            restored.tick();
            h.assertTrue(restored.progress==38 && restored.motion.ticks==38 && restored.motion.crop.equals("minecraft:wheat")
                    && restored.getItem(0).is(Items.WHEAT_SEEDS),"lost resumed crop, legacy="+legacy);
        }
        h.succeed();
    }
    @GameTest
    public void stableSettings(GameTestHelper h) {
        var p=h.absolutePos(new BlockPos(1,2,2));
        var l=h.getLevel();
        var cap=place(h,p,"capacitor_lv");
        var data=cap.saveWithFullMetadata(l.registryAccess());
        data.putInt("energy",220000);
        var excess=(MachineEntity)BlockEntity.loadStatic(p,cap.getBlockState(),data,l.registryAccess());
        h.assertTrue(excess.energy==220000 && Grid.capacity(excess)==100000,"retain excess after lowering capacity");
        var garden=place(h,p,"cloche");
        garden.energy=5120;
        garden.setItem(0,new ItemStack(Items.WHEAT_SEEDS));
        garden.setItem(10,new ItemStack(Items.DIRT));
        garden.receive("minecraft:water",250);
        h.assertTrue(Processing.tick(garden),"first growing tick");
        data=garden.saveWithFullMetadata(l.registryAccess());
        data.putInt("cycleTicks",1280);
        data.putInt("progress",640);
        data.putInt("energy",2560);
        var resume=(MachineEntity)BlockEntity.loadStatic(p,garden.getBlockState(),data,l.registryAccess());
        resume.setLevel(l);
        for(int i=0;i<640;i++) h.assertTrue(Processing.tick(resume),"duration change "+i);
        h.assertTrue(resume.energy==0 && resume.countItem(Items.WHEAT)==2 && resume.inputs.isEmpty(),"finish at old cost");
        var bench=place(h,p,"workbench");
        bench.setItem(10,blueprint("molds")); bench.selection=1;
        var expected=bench.selectedPlan();
        data=bench.saveWithFullMetadata(l.registryAccess());
        data.putInt("selection",0);
        var restored=(MachineEntity)BlockEntity.loadStatic(p,bench.getBlockState(),data,l.registryAccess());
        h.assertTrue(restored.selectedPlan()==expected && restored.selection==1,"blueprint follows key not position");
        h.succeed();
    }
    @GameTest(maxTicks=1740000)
    public void miningCycle(GameTestHelper h) {
        var l=h.getLevel();
        var base=h.absolutePos(new BlockPos(1,38,0));
        var plan=java.util.Arrays.stream(Assembly.TEMPLATES).filter(a->a.machine().equals("excavator")).findFirst().orElseThrow();
        for (var part:plan.parts()) {
            var p=base.offset(part.x(),part.y(),part.z());
            l.getChunkAt(p);
            l.setBlockAndUpdate(p,BuiltInRegistries.BLOCK.getOptional(net.minecraft.resources.Identifier.parse(part.name()))
                    .orElseThrow().defaultBlockState());
        }
        var trigger=base.offset(0,3,7);
        h.assertTrue(Assembly.form(l,trigger,Direction.SOUTH),"assemble mining rig");
        var m=Grid.at(l,trigger);
        // GameTest reuses its world between JVMs. Do not share a vein with a previous test run.
        var deposit=new Minerals.Deposit(l.getDataStorage().computeIfAbsent(Minerals.TYPE),
                "test:exhaustion:"+trigger.asLong()+":"+l.getGameTime(),Minerals.MIXES[0]);
        h.assertTrue(deposit.remaining()==38400,"fresh test vein");
        m.deposit=deposit;
        place(h,trigger.south(),"capacitor_creative");
        for (int i=18;i<27;i++) m.setItem(i,new ItemStack(Items.STONE,64));
        h.runAfterDelay(100,()->{
            h.assertTrue(m.pendingOre!=null && m.progress==44 && deposit.remaining()==38400,
                    "blocked: progress="+m.progress+" remaining="+deposit.remaining()+" energy="+m.energy);
            m.clearContent();
        });
        int cycles=Boolean.getBoolean("ie.endurance") ? 384 : 2;
        for (int n=1;n<=cycles;n++) {
            int cycle=n;
            h.runAfterDelay(100+4500L*n,()->{
                int count=java.util.Arrays.stream(m.outputs()).mapToInt(ItemStack::getCount).sum();
                h.assertTrue(count==100 && deposit.remaining()==38400-100*cycle,"mining batch "+cycle+" count="+count);
                m.clearContent();
            });
        }
        h.runAfterDelay(100+4500L*cycles+200,()->{
            if (cycles==384) h.assertTrue(m.isEmpty() && m.progress==0 && deposit.remaining()==0,"exhaustion stops extraction");
            System.out.println("IE mining PASS checked="+(cycles*100)+" depleted="+(deposit.remaining()==0));
            l.removeBlock(trigger.south(),false);
            l.removeBlock(trigger,false);
            h.succeed();
        });
    }
    @GameTest
    public void structureMatrix(GameTestHelper h) {
        var level=h.getLevel();
        var origin=h.absolutePos(new BlockPos(2,20,2));
        int total=0, restored=0;
        for (var plan:Assembly.TEMPLATES) for (int rot=0;rot<4;rot++) {
            var positions=new java.util.LinkedHashMap<BlockPos,net.minecraft.world.level.block.state.BlockState>();
            BlockPos trigger=null;
            for (var part:plan.parts()) {
                int x=part.x(),z=part.z();
                for (int r=0;r<rot;r++) { int prev=x; x=-z; z=prev; }
                var p=origin.offset(x,part.y(),z);
                level.getChunkAt(p);
                var state=BuiltInRegistries.BLOCK.getOptional(net.minecraft.resources.Identifier.parse(part.name())).orElseThrow().defaultBlockState();
                if (state.isAir()) continue;
                if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING))
                    state=state.setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.EAST);
                if (state.is(Blocks.HOPPER)) state=state.setValue(BlockStateProperties.FACING_HOPPER,Direction.WEST);
                if (state.hasProperty(BlockStateProperties.SLAB_TYPE)) state=state.setValue(BlockStateProperties.SLAB_TYPE,
                        net.minecraft.world.level.block.state.properties.SlabType.DOUBLE);
                level.setBlockAndUpdate(p,state);
                if (state.is(BLOCKS.get(plan.trigger()))) trigger=p;
                positions.put(p,state);
            }
            positions.replaceAll((p,old)->level.getBlockState(p));
            var label=plan.machine()+" rot="+rot;
            h.assertTrue(Assembly.form(level,trigger,Direction.from2DDataValue(rot)),label+" form");
            var controller=Grid.at(level,trigger);
            h.assertTrue(controller.plan==plan && controller.assemblyId!=0,label+" controller");
            var tag=controller.saveWithFullMetadata(level.registryAccess());
            tag.putInt("anchor",Integer.MAX_VALUE);
            var copy=(MachineEntity)BlockEntity.loadStatic(trigger,controller.getBlockState(),tag,level.registryAccess());
            h.assertTrue(copy.anchor==controller.anchor && copy.assemblyId==controller.assemblyId,label+" stable anchor");
            for (var pos:positions.keySet()) {
                h.assertTrue(Grid.at(level,pos)==controller,label+" disconnected "+pos);
                if (pos.equals(trigger)) continue;
                var shell=(Shell.Entity)level.getBlockEntity(pos);
                shell.assemblyId++;
                h.assertTrue(shell.machine()==null,label+" stale part");
                shell.assemblyId--;
                if (shell.original.hasProperty(BlockStateProperties.SLAB_TYPE)) {
                    var drops=Block.getDrops(level.getBlockState(pos),level,pos,shell);
                    h.assertTrue(drops.stream().mapToInt(ItemStack::getCount).sum()==2,label+" double slab loot");
                }
                restored++;
            }
            level.removeBlock(trigger,false);
            for (var pos:positions.keySet()) if (!pos.equals(trigger)) {
                var old=positions.get(pos);
                var now=level.getBlockState(pos);
                h.assertTrue(now.is(old.getBlock()) && (!old.hasBlockEntity() || level.getBlockEntity(pos)!=null),
                        label+" missing "+old+" at "+pos);
                if (old.is(Blocks.HOPPER) || old.hasProperty(BlockStateProperties.HORIZONTAL_FACING) ||
                        old.hasProperty(BlockStateProperties.SLAB_TYPE)) h.assertTrue(now==old,label+" state "+old+" -> "+now);
            }
            positions.keySet().forEach(q->level.removeBlock(q,false));
            total++;
        }
        System.out.println("IE structure matrix PASS layouts="+total+" restored="+restored);
        h.succeed();
    }
    @GameTest
    public void packedSilo(GameTestHelper h) {
        var relative=new BlockPos(2,2,2);
        var p=h.absolutePos(relative);
        var l=h.getLevel();
        var m=place(h,p,"silo");
        var tool=new ItemStack(Items.DIAMOND_PICKAXE);
        tool.setDamageValue(103);
        tool.set(DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.literal("采矿 1"));
        m.stored=tool.copy(); m.storedCount=41471;
        m.setItem(18,tool.copy());
        l.removeBlock(p,false);
        h.assertItemEntityCountIs(item("silo_stock"),relative,2,1);
        h.assertItemEntityCountIs(Items.DIAMOND_PICKAXE,relative,2,1);
        var crate=place(h,p,"crate");
        for (var drop:h.getEntities(net.minecraft.world.entity.EntityTypes.ITEM,relative,2))
            if (drop.getItem().getItem()==item("silo_stock")) { crate.setItem(0,drop.getItem().copy()); drop.discard(); }
        var clone=(MachineEntity)BlockEntity.loadStatic(p,crate.getBlockState(),crate.saveWithFullMetadata(l.registryAccess()),l.registryAccess());
        var player=h.makeMockPlayer(GameType.SURVIVAL);
        var hand=InteractionHand.MAIN_HAND;
        var pack=clone.getItem(0);
        crate.clearContent();
        for (int i=0;i<36;i++) player.getInventory().setItem(i,new ItemStack(Items.STONE,64));
        player.setItemInHand(hand,pack.copy());
        pack.getItem().use(l,player,hand);
        h.assertTrue(ItemStack.matches(pack,player.getItemInHand(hand)),"full inventory preserves package");
        player.getInventory().setItem(20,ItemStack.EMPTY);
        pack.getItem().use(l,player,hand);
        h.assertTrue(ItemStack.matches(player.getInventory().getItem(20),tool),"unpack exact named tool");
        m=place(h,p,"silo");
        h.assertTrue(!m.canPlaceItem(0,pack),"cannot nest recovered stock");
        m.stored=tool.copy(); m.storedCount=41467;
        h.assertTrue(m.transferBucket(player,hand) && m.storedCount==41472 && !m.transferBucket(player,hand),"only five fit");
        var next=place(h,p.east(),"silo");
        next.setItem(0,new ItemStack(Items.DIAMOND_PICKAXE));
        h.assertTrue(!next.transferBucket(player,hand),"no mixing components");
        next.clearContent();
        h.assertTrue(next.transferBucket(player,hand) && next.storedCount==41465 && ItemStack.matches(tool,next.stored)
                && player.getItemInHand(hand).isEmpty(),"exact remaining stock");
        h.succeed();
    }
    @GameTest(maxTicks=1800000)
    public void continuousFactory(GameTestHelper h) {
        var l=h.getLevel();
        var p=h.absolutePos(new BlockPos(2,3,1));
        for (int x=-1;x<=1;x++) for (int y=-1;y<=1;y++) for (int z=0;z<3;z++)
            l.setBlockAndUpdate(p.offset(x,y,z),BLOCKS.get("cokebrick").defaultBlockState());
        h.assertTrue(Assembly.form(l,p,Direction.SOUTH),"factory oven");
        var oven=Grid.at(l,p);
        oven.setItem(0,new ItemStack(Items.COAL,64));
        l.setBlockAndUpdate(p.below(2),Blocks.HOPPER.defaultBlockState());
        var hopper=(HopperBlockEntity)l.getBlockEntity(p.below(2));
        for (int i=3;i<=5;i++) l.setBlockAndUpdate(p.south(i),BLOCKS.get(i==5?"wooden_barrel":"fluid_pipe")
                .defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.SOUTH));
        var garden=place(h,p.above(3),"cloche");
        garden.setItem(0,new ItemStack(Items.WHEAT_SEEDS));
        garden.setItem(10,new ItemStack(Items.DIRT));
        garden.receive("minecraft:water",12000);
        place(h,p.above(4),"capacitor_creative");
        long start=l.getGameTime();
        h.runAfterDelay(4000,()->l.setBlockAndUpdate(p.north(),Blocks.REDSTONE_BLOCK.defaultBlockState()));
        h.runAfterDelay(4100,()->{
            int progress=oven.progress;
            h.runAfterDelay(500,()->{
                h.assertTrue(oven.progress==progress && progress>3900,"pause in service");
                l.removeBlock(p.north(),false);
            });
        });
        int cycles=Boolean.getBoolean("ie.endurance") ? 57 : 1;
        for (int n=1;n<=cycles;n++) {
            int cycle=n;
            h.runAfterDelay(31200L*cycle,()->{
            h.assertTrue(l.getGameTime()-start>=31200L*cycle && !oven.isRemoved(),"factory loaded continuously");
            h.assertTrue(oven.isEmpty() && hopper.countItem(item("coal_coke"))==64,"four batches into hopper");
            int oil=oven.amount;
            for (int i=3;i<=5;i++) {
                var tank=Grid.at(l,p.south(i));
                h.assertTrue(tank.fluid.equals(MODID+":creosote"),"pipe contents");
                oil+=tank.amount;
            }
            h.assertTrue(oil==32000 && oven.amount==0,"fluid balance "+oil);
            h.assertTrue(garden.countItem(Items.WHEAT)==96 && garden.inputs.isEmpty(),"48 harvests");
            System.out.println("IE factory PASS ticks="+(l.getGameTime()-start)+" cycle="+cycle+" coke=64 oil="+oil+" wheat=96");
            if (cycle==cycles) { h.succeed(); return; }
            for (int i=3;i<=5;i++) {
                var tank=Grid.at(l,p.south(i));
                tank.fill(tank.fluid,-tank.amount);
            }
            hopper.clearContent();
            oven.setItem(0,new ItemStack(Items.COAL,64));
            for (int i=18;i<27;i++) garden.setItem(i,ItemStack.EMPTY);
            h.assertTrue(garden.receive("minecraft:water",12000),"refill garden");
            });
        }
    }
    private static MachineEntity place(GameTestHelper h,BlockPos p,String name) {
        var level=h.getLevel();
        level.setBlockAndUpdate(p,BLOCKS.get(name).defaultBlockState());
        return Grid.at(level,p);
    }
    private static ItemStack sample(Processing.Part part) {
        if (!part.id().startsWith("#")) return part.stack(1);
        var tag=net.minecraft.tags.TagKey.create(Registries.ITEM,net.minecraft.resources.Identifier.parse(part.id().substring(1)));
        var items=BuiltInRegistries.ITEM.getTagOrEmpty(tag).iterator();
        if (!items.hasNext()) throw new IllegalStateException("Empty recipe ingredient "+part.id());
        return new ItemStack(items.next().value(),part.count());
    }
    private static ItemStack sample(Ingredient part) {
        return new ItemStack(part.items().findFirst().orElseThrow().value());
    }
    @GameTest
    public void recipeBook(GameTestHelper h) {
        var level=h.getLevel();
        var manager=level.recipeAccess();
        int tested=0;
        var conflicts=new java.util.ArrayList<String>();
        for (var holder:manager.getRecipes()) {
            if (!holder.id().identifier().getNamespace().equals(MODID)) continue;
            var name=holder.id().identifier().toString();
            if (holder.value() instanceof CraftingRecipe r) {
                CraftingInput input;
                if (r instanceof ShapedRecipe shaped) {
                    input=CraftingInput.of(shaped.getWidth(),shaped.getHeight(),shaped.getIngredients().stream()
                            .map(i->i.map(EngineeringTests::sample).orElse(ItemStack.EMPTY)).toList());
                } else {
                    var stacks=r.placementInfo().ingredients().stream().map(EngineeringTests::sample).toList();
                    var grid=NonNullList.withSize(9,ItemStack.EMPTY);
                    for(int i=0;i<stacks.size();i++) grid.set(i,stacks.get(i));
                    input=CraftingInput.of(3,3,grid);
                }
                h.assertTrue(r.matches(input,level) && !r.assemble(input).isEmpty(),name+" cannot be crafted");
                var picked=manager.getRecipeFor(RecipeType.CRAFTING,input,level).orElseThrow();
                if (!ItemStack.matches(picked.value().assemble(input),r.assemble(input)))
                    conflicts.add(name+" -> "+picked.id().identifier());
            } else if (holder.value() instanceof SingleItemRecipe r) {
                var input=new SingleRecipeInput(sample(r.input()));
                h.assertTrue(r.matches(input,level) && !r.assemble(input).isEmpty(),name+" cannot be processed");
            } else throw new IllegalStateException(name);
            tested++;
        }
        h.assertTrue(conflicts.isEmpty(),"Recipe collisions: "+conflicts);
        h.assertTrue(tested==509,"loaded "+tested+" IE recipes");
        System.out.println("IE tested recipe book: "+tested);
        h.succeed();
    }
    @GameTest
    public void persistedWorldData(GameTestHelper h) throws java.io.IOException {
        var level=h.getLevel();
        var dir=java.nio.file.Files.createTempDirectory(java.nio.file.Files.createDirectories(java.nio.file.Path.of("reports")),"world-data-");
        var from=h.absolutePos(new BlockPos(1,2,1));
        var to=from.east(9);
        try (var data=new SavedDataStorage(dir,level.getServer().getFixerUpper(),level.registryAccess())) {
            var deposit=new Minerals.Deposit(data.computeIfAbsent(Minerals.TYPE),"3,-4",Minerals.MIXES[0]);
            deposit.deplete();
            data.computeIfAbsent(Grid.Cuts.TYPE).mark(from,to);
        }
        try (var data=new SavedDataStorage(dir,level.getServer().getFixerUpper(),level.registryAccess())) {
            var deposit=new Minerals.Deposit(data.computeIfAbsent(Minerals.TYPE),"3,-4",Minerals.MIXES[0]);
            h.assertTrue(deposit.remaining()==CONFIG.excavatorYield-1,"depletion survives disk reload");
            var cuts=data.computeIfAbsent(Grid.Cuts.TYPE);
            h.assertTrue(cuts.consume(to,from) && !cuts.consume(to,from),"offline endpoint reconciled once");
        }
        h.succeed();
    }
    @GameTest
    public void recoverOldSave(GameTestHelper h) {
        var l=h.getLevel();
        var p=h.absolutePos(new BlockPos(2,2,2));
        var m=place(h,p,"connector_lv");
        var tag=m.saveWithFullMetadata(l.registryAccess());
        tag.putInt("links",3);
        tag.putLong("end0",p.asLong());
        tag.putString("coil0","wirecoil_copper");
        tag.putLong("end1",p.north().asLong());
        tag.putString("coil1","wirecoil_removed");
        tag.putLong("end2",p.south().asLong());
        tag.putString("coil2","wirecoil_steel");
        tag.putInt("amount",Integer.MAX_VALUE);
        tag.putString("fluid","old");
        tag.putInt("energy",-1234);
        var result=(MachineEntity)BlockEntity.loadStatic(p,m.getBlockState(),tag,l.registryAccess());
        h.assertTrue(result.wires.isEmpty() && result.energy==0 && result.amount==0 && result.bucket().isEmpty(),
                "invalid legacy data cannot create items or energy");
        // The stored endpoint is valid, but the other connector has since been replaced.
        var pipe=place(h,p.south(),"fluid_pipe");
        pipe.fill("minecraft:water",999);
        tag.putString("coil2","wirecoil_copper");
        result=(MachineEntity)BlockEntity.loadStatic(p,m.getBlockState(),tag,l.registryAccess());
        result.setLevel(l);
        h.assertTrue(result.wires.containsKey(p.south()),"stale link restored before pruning");
        Grid.disconnect(result);
        h.assertTrue(result.wires.isEmpty() && pipe.wires.isEmpty() && pipe.amount==999,
                "cut stale wire without touching replacement pipe");
        System.out.println("IE stale wire PASS replacement=fluid_pipe water="+pipe.amount);
        var oven=place(h,p,"coke_oven");
        oven.setItem(0,new ItemStack(Items.COAL,2));
        Processing.tick(oven);
        oven.progress=Processing.RECIPES[oven.recipe].duration()-1;
        tag=oven.saveWithFullMetadata(l.registryAccess());
        tag.putInt("recipe",0);
        result=(MachineEntity)BlockEntity.loadStatic(p,oven.getBlockState(),tag,l.registryAccess());
        result.setLevel(l);
        result.setItem(0,new ItemStack(Items.COAL,16));
        h.assertTrue(Processing.tick(result) && result.getItem(0).getCount()==14 && result.getItem(18).getCount()==2
                && result.amount==1000,"stable recipe and original batch after reload");
        h.succeed();
    }
    @GameTest
    public void slotRules(GameTestHelper h) {
        var p=h.absolutePos(new BlockPos(2,2,2));
        var player=h.makeMockPlayer(GameType.SURVIVAL);
        var m=place(h,p,"cloche");
        var menu=new MachineMenu(1,player.getInventory(),m);
        menu.slots.get(21).set(new ItemStack(Items.DIRT));
        menu.quickMoveStack(player,21);
        h.assertTrue(m.getItem(10).getItem()==Items.DIRT && m.getItem(0).isEmpty(),"route soil");
        menu.slots.get(21).set(new ItemStack(Items.WHEAT_SEEDS));
        menu.quickMoveStack(player,21);
        h.assertTrue(m.getItem(0).getItem()==Items.WHEAT_SEEDS && !menu.slots.get(1).mayPlace(new ItemStack(Items.WHEAT_SEEDS)),
                "only the first slot can accept a plant");
        m=place(h,p,"refinery");
        menu=new MachineMenu(2,player.getInventory(),m);
        menu.slots.get(21).set(new ItemStack(item("dust_saltpeter")));
        menu.quickMoveStack(player,21);
        h.assertTrue(m.getItem(10).getItem()==item("dust_saltpeter") && !menu.slots.get(0).mayPlace(new ItemStack(Items.STONE)),
                "catalyst slot and invalid input");
        m=place(h,p,"silo");
        m.setItem(0,new ItemStack(Items.IRON_INGOT));
        m.storeItems();
        var refused=HopperBlockEntity.addItem(null,m,new ItemStack(Items.GOLD_INGOT,4),Direction.UP);
        h.assertTrue(refused.getCount()==4 && m.getItem(18).getCount()==1,"output maintains silo identity");
        var coil=new ItemStack(item("wirecoil_copper"));
        CustomData.update(DataComponents.CUSTOM_DATA,coil,t->{t.putLong("ie_end",1);t.putString("ie_dim","test");t.putInt("other",2);});
        player.setItemInHand(InteractionHand.MAIN_HAND,coil);
        player.setShiftKeyDown(true);
        coil.getItem().use(h.getLevel(),player,InteractionHand.MAIN_HAND);
        var data=coil.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
        h.assertTrue(data.getIntOr("other",0)==2 && !data.contains("ie_end") && !data.contains("ie_dim"),"retain foreign data");
        h.succeed();
    }
    @GameTest
    public void allMachineRecipes(GameTestHelper h) {
        var level=h.getLevel();
        int tested=0, ticks=0, reloads=0;
        long spent=0;
        var recipes = new java.util.ArrayList<>(List.of(Processing.RECIPES));
        boolean farmers = Boolean.getBoolean("ie.testFarmersDelight");
        if (farmers) {
            var counts = java.util.Map.of("cloche",4,"crusher",8,"metal_press",1,"fermenter",1,"squeezer",2);
            counts.forEach((machine,expected) -> {
                var extra = MachineRecipe.recipes(machine,level).stream()
                        .filter(r -> r.key().startsWith("farmersdelight:integration/immersiveengineering/")).toList();
                h.assertTrue(extra.size()==expected,machine+" expected "+expected+" integrations, got "+extra.size());
                recipes.addAll(extra);
            });
        }
        for (var r : recipes) {
            var m = new MachineEntity(h.absolutePos(new BlockPos(2,2,2)),BLOCKS.get(r.machine()).defaultBlockState());
            m.setLevel(level);
            int slot=0;
            for (var part : r.inputs()) {
                var stack=sample(part);
                h.assertTrue(m.canPlaceItem(slot,stack),r.key()+" rejects input "+part.id());
                m.setItem(slot++,stack);
            }
            for (var part : r.liquids()) h.assertTrue(m.receive(part.id(),part.count()),r.key()+" rejects liquid");
            if (r.plant()!=null) {
                var seed=sample(new Processing.Part(r.plant(),1,null));
                h.assertTrue(m.canPlaceItem(0,seed),r.key()+" rejects seed");
                m.setItem(0,seed);
            }
            if (r.mold()!=null) {
                var mold=sample(new Processing.Part(r.mold(),1,null));
                h.assertTrue(m.canPlaceItem(10,mold),r.key()+" rejects mold");
                m.setItem(10,mold);
            }
            if (r.blueprint()!=null) {
                m.setItem(10,blueprint(r.blueprint()));
                m.selection=Processing.BLUEPRINTS.get(r.blueprint()).indexOf(r);
            }
            m.fuel=r.duration();
            long used=0;
            for (int step=0;step<r.duration();step++) {
                if (step>0 && step==r.duration()/2) {
                    var saved=m.saveWithFullMetadata(level.registryAccess());
                    m=(MachineEntity)BlockEntity.loadStatic(m.getBlockPos(),m.getBlockState(),saved,level.registryAccess());
                    m.setLevel(level);
                    h.assertTrue(m.progress==step && m.recipe==r.index(),r.key()+" resume step "+step);
                    if (r.index()<0) h.assertTrue(r.key().equals(m.externalRecipe),r.key()+" lost data-pack identity");
                    reloads++;
                }
                m.energy=MachineEntity.ENERGY_CAPACITY;
                if (!Processing.tick(m) || m.recipe!=r.index() || m.progress!=(step+1)%r.duration())
                    throw new AssertionError(r.key()+" step "+step+" recipe="+m.recipe+" progress="+m.progress);
                used+=MachineEntity.ENERGY_CAPACITY-m.energy;
                ticks++;
            }
            h.assertTrue(used==r.energy(),r.key()+" energy "+used+" expected "+r.energy());
            spent+=used;
            for (int j=0;j<slot;j++)
                h.assertTrue(m.getItem(j).isEmpty() || m.getItem(j).getItem()==item("wirecutter") &&
                        m.getItem(j).getDamageValue()==1,r.key()+" leftover input "+j);
            h.assertTrue(m.inputs.isEmpty() && m.progress==0 && m.amount==r.amount()*
                    (r.machine().equals("coke_oven") ? r.inputs()[0].count() : 1),r.key()+" incorrect liquid balance");
            for (var result:r.results()) if (result.chance()==null || result.chance()>=1) {
                var product=result.stack(1);
                h.assertTrue(java.util.Arrays.stream(m.outputs()).anyMatch(s -> s.getItem()==product.getItem()
                        && s.getCount()>=product.getCount()),r.key()+" missing "+result.id());
            }
            if (r.index()<0) checkFarmersOutput(h,m,r,used);
            tested++;
        }
        System.out.println("IE tested machine recipes: "+tested+" ticks="+ticks+" reloads="+reloads+" IF="+spent);
        h.succeed();
    }
    private static void checkFarmersOutput(GameTestHelper h, MachineEntity m, Processing r, long used) {
        String key=r.key();
        h.assertTrue(key.equals(m.externalRecipe),key+" selected a different recipe");
        String path=key.substring(key.lastIndexOf('/')+1);
        if (r.machine().equals("cloche")) {
            String product=path.equals("rice") ? "rice_panicle" : path;
            h.assertTrue(m.getItem(18).typeHolder().is(net.minecraft.resources.Identifier.parse("farmersdelight:"+product))
                    && m.getItem(18).getCount()==2 && !m.getItem(0).isEmpty() && m.getItem(10).is(Items.DIRT)
                    && used==(path.equals("rice") ? 8000 : 6400),key+" harvest, seed, soil or IF");
        } else if (r.machine().equals("metal_press")) {
            h.assertTrue(m.getItem(18).getCount()==4 && m.getItem(10).getItem()==item("mold_unpacking")
                    && used==3200,key+" four slices, reusable mold");
        } else if (r.machine().equals("crusher")) {
            h.assertTrue(used==3200,key+" crusher IF");
            if (path.equals("rice_panicle")) h.assertTrue(m.getItem(19).typeHolder().is(
                    net.minecraft.resources.Identifier.parse("farmersdelight:straw")),key+" missing straw");
            if (path.equals("wild_onions")) h.assertTrue(r.results().length==3 && r.results()[1].chance()==.2f
                    && r.results()[1].count()==3 && r.results()[2].chance()==.1f,key+" secondary chances");
        } else {
            String expected=path.equals("tomato") ? "ethanol" : "plantoil";
            h.assertTrue(m.fluid.equals(MODID+":"+expected) && m.amount==(path.equals("tomato_seeds") ? 60 : 80)
                    && used==6400,key+" wrong fluid");
        }
        System.out.println("IE integration PASS "+key+" IF="+used+" mB="+m.amount+" output="+m.getItem(18));
    }
    @GameTest
    public void fluidTailsAndBuckets(GameTestHelper h) {
        var p=h.absolutePos(new BlockPos(1,2,2));
        var l=h.getLevel();
        l.setBlockAndUpdate(p,BLOCKS.get("fluid_pipe").defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.EAST));
        var pipe=Grid.at(l,p);
        var r=place(h,p.east(),"refinery");
        String id=MODID+":ethanol";
        h.assertTrue(r.receive(id,11992) && pipe.receive(id,2000),"prime line");
        Grid.pushFluid(pipe);
        h.assertTrue(r.inputs.get(id)==12000 && pipe.amount==1992,"fill final 8 mB without loss");
        var player=h.makeMockPlayer(GameType.SURVIVAL);
        var hand=InteractionHand.MAIN_HAND;
        player.setItemInHand(hand,new ItemStack(item("ethanol_bucket")));
        h.assertTrue(!r.transferBucket(player,hand) && player.getItemInHand(hand).getItem()==item("ethanol_bucket"),
                "no partial bucket acceptance");
        h.assertTrue(pipe.transferBucket(player,hand) && pipe.amount==2992 && player.getItemInHand(hand).getItem()==Items.BUCKET,
                "empty full bucket into pipe");
        h.assertTrue(pipe.transferBucket(player,hand) && pipe.amount==1992 && player.getItemInHand(hand).getItem()==item("ethanol_bucket"),
                "retrieve exactly one bucket");
        player.setItemInHand(InteractionHand.OFF_HAND,new ItemStack(Items.BUCKET));
        player.setItemInHand(hand,ItemStack.EMPTY);
        l.getBlockState(p).useItemOn(ItemStack.EMPTY,l,player,hand,new net.minecraft.world.phys.BlockHitResult(
                net.minecraft.world.phys.Vec3.atCenterOf(p),Direction.UP,p,false));
        h.assertTrue(pipe.amount==992 && player.getItemInHand(InteractionHand.OFF_HAND).getItem()==item("ethanol_bucket"),
                "offhand transfers exactly once");
        h.assertTrue(!pipe.receive(id,-10) && !pipe.receive(id,Integer.MAX_VALUE) && !pipe.receive("unknown",1),"invalid fills");
        h.succeed();
    }
    @GameTest
    public void fluidRecovery(GameTestHelper h) {
        var relative=new BlockPos(2,2,2);
        var p=h.absolutePos(relative);
        var r=place(h,p,"refinery");
        var l=h.getLevel();
        r.receive(MODID+":ethanol",1097);
        r.receive(MODID+":plantoil",1003);
        r.fill(MODID+":biodiesel",16);
        l.removeBlock(p,false);
        h.assertItemEntityCountIs(item("recovered_fluid"),relative,2,3);
        h.assertItemEntityNotPresent(Items.BUCKET,relative,2);
        var player=h.makeMockPlayer(GameType.SURVIVAL);
        var hand=InteractionHand.MAIN_HAND;
        var tank=place(h,p,"tank");
        var restored=new java.util.HashMap<String,Integer>();
        for (var drop:h.getEntities(net.minecraft.world.entity.EntityTypes.ITEM,relative,2)) {
            var stack=drop.getItem();
            if (stack.getItem()!=item("recovered_fluid")) continue;
            player.setItemInHand(hand,stack.copy());
            drop.discard();
            h.assertTrue(tank.transferBucket(player,hand) && player.getItemInHand(hand).isEmpty(),"return fluid, no free container");
            restored.put(tank.fluid,tank.amount);
            tank.fill(tank.fluid,-tank.amount);
        }
        h.assertTrue(restored.equals(java.util.Map.of(MODID+":ethanol",1097,MODID+":plantoil",1003,MODID+":biodiesel",16)),
                "exact input and output recovery");
        tank.receive("minecraft:water",511950);
        player.setItemInHand(hand,MachineEntity.salvage("minecraft:water",200));
        h.assertTrue(tank.transferBucket(player,hand) && tank.amount==512000,"partial salvage transfer");
        h.assertTrue(!tank.transferBucket(player,hand),"cannot overfill");
        tank.fill(tank.fluid,-512000);
        h.assertTrue(tank.transferBucket(player,hand) && tank.amount==150 && player.getItemInHand(hand).isEmpty(),"remainder retained");
        h.succeed();
    }
    @GameTest(maxTicks=45)
    public void movingConveyor(GameTestHelper h) {
        var l=h.getLevel();
        var start=h.absolutePos(new BlockPos(1,2,1));
        var belt=BLOCKS.get("conveyor_basic").defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.EAST);
        l.setBlockAndUpdate(start,belt);
        l.setBlockAndUpdate(start.east(),belt);
        var crate=place(h,start.east(2),"crate");
        var drop=new net.minecraft.world.entity.item.ItemEntity(l,start.getX()+.5,start.getY()+.35,start.getZ()+.5,
                new ItemStack(Items.GOLD_INGOT,12),0,0,0);
        l.addFreshEntity(drop);
        h.runAfterDelay(30,() -> {
            h.assertTrue(drop.isRemoved() && crate.countItem(Items.GOLD_INGOT)==12,"two belts deliver all twelve items once, offset "+
                    drop.position().subtract(net.minecraft.world.phys.Vec3.atLowerCornerOf(start)));
            h.succeed();
        });
    }
    @GameTest(maxTicks=45)
    public void machineDismantling(GameTestHelper h) {
        var l=h.getLevel();
        var relative=new BlockPos(2,2,1);
        var p=h.absolutePos(relative);
        for (int x=-1;x<=1;x++) for (int y=-1;y<=1;y++) for (int z=0;z<3;z++)
            l.setBlockAndUpdate(p.offset(x,y,z),BLOCKS.get("cokebrick").defaultBlockState());
        h.assertTrue(Assembly.form(l,p,Direction.NORTH),"form oven");
        var m=Grid.at(l,p);
        h.assertTrue(l.getBlockState(p).getCloneItemStack(l,p,false).getItem()==item("cokebrick")
                && l.getBlockState(p.east()).getCloneItemStack(l,p.east(),false).getItem()==item("cokebrick"),
                "middle click returns brick instead of invisible machine");
        m.setItem(0,new ItemStack(Items.COAL,7));
        m.fill(MODID+":creosote",1790);
        h.runAfterDelay(2,()->l.removeBlock(p.east(),false));
        // Check the initial ejection before vanilla item motion carries it away.
        h.runAfterDelay(4,() -> {
            h.assertTrue(l.getBlockState(p).is(BLOCKS.get("cokebrick")),"controller restored");
            h.assertItemEntityCountIs(Items.COAL,relative.east(),1,7);
            h.assertItemEntityCountIs(item("recovered_fluid"),relative.east(),1,1);
        });
        h.runAfterDelay(22,() -> {
            h.assertItemEntityCountIs(item("recovered_fluid"),relative,4,1);
            h.assertItemEntityCountIs(Items.COAL,relative,4,7);
            var fluid=l.getEntities(net.minecraft.world.entity.EntityTypes.ITEM,new net.minecraft.world.phys.AABB(p).inflate(4),
                    e->e.getItem().getItem()==item("recovered_fluid")).getFirst().getItem();
            h.assertTrue(ItemStack.matches(fluid,MachineEntity.salvage(MODID+":creosote",1790)),"exact recovered oil");
            h.succeed();
        });
    }
    @GameTest
    public void outputSpaceAndTools(GameTestHelper h) {
        var p=h.absolutePos(new BlockPos(2,2,2));
        var m=place(h,p,"blast_furnace");
        m.setItem(0,new ItemStack(Items.IRON_INGOT));
        m.setItem(9,new ItemStack(item("coal_coke")));
        m.setItem(19,new ItemStack(item("ingot_steel"),63));
        for (int i=20;i<27;i++) m.setItem(i,new ItemStack(Items.STONE,64));
        for (int i=0;i<1200;i++) Processing.tick(m);
        h.assertTrue(m.getItem(19).getCount()==64 && m.getItem(18).getItem()==item("slag"),
                "merge steel to leave a free slot for slag");
        var a=place(h,p,"assembler");
        a.energy=160;
        a.setItem(7,new ItemStack(item("hammer")));
        a.setItem(8,new ItemStack(Items.IRON_INGOT,2));
        h.runAfterDelay(10-h.getLevel().getGameTime()%10,()->{
            h.assertTrue(Processing.assemble(a) && Processing.assemble(a),"repeat crafts with same hammer");
            h.assertTrue(a.getItem(7).getItem()==item("hammer") && a.getItem(7).getDamageValue()==2 &&
                    a.getItem(8).isEmpty() && a.getItem(18).getCount()==2 && a.getItem(19).isEmpty()
                    && a.energy==0,"offset grid retains exactly one worn tool");
            h.succeed();
        });
    }
    @GameTest
    public void independentPowerLines(GameTestHelper h) {
        var p=h.absolutePos(new BlockPos(1,2,1));
        var source=place(h,p,"capacitor_creative");
        var low=place(h,p.above(),"connector_lv");
        var floating=place(h,p.above().south(),"electric_lantern");
        Grid.tick(source);
        h.assertTrue(floating.energy==0,"unwired connector cannot bridge a one-block gap");
        var lowEnd=place(h,p.above().south(3),"connector_lv");
        var high=place(h,p.east(),"connector_hv");
        var highEnd=place(h,p.east(3),"connector_hv");
        var target=place(h,p.east(3).south(),"metal_press");
        h.assertTrue(Grid.connect(low,lowEnd,"wirecoil_copper") && Grid.connect(high,highEnd,"wirecoil_steel"),"parallel lines");
        Grid.tick(source);
        h.assertTrue(target.energy>30000 && target.energy<32768 && floating.energy==0,"idle LV branch cannot throttle HV");
        var capacitor=place(h,p.south(2),"capacitor_lv");
        var a=place(h,p.south(2).east(),"capacitor_creative");
        var b=place(h,p.south(2).west(),"capacitor_creative");
        Grid.tick(a);
        Grid.tick(b);
        h.assertTrue(capacitor.energy==256,"one input budget across two sources");
        h.succeed();
    }
    @GameTest
    public void farmingAndDeposits(GameTestHelper h) {
        var level=h.getLevel();
        var p=h.absolutePos(new BlockPos(2,2,2));
        level.setBlockAndUpdate(p,BLOCKS.get("cloche").defaultBlockState());
        var garden=Grid.at(level,p);
        garden.setItem(0,new ItemStack(Items.WHEAT_SEEDS));
        garden.setItem(10,new ItemStack(Items.DIRT));
        garden.energy=5120;
        h.assertTrue(!Processing.tick(garden),"needs water");
        garden.receive("minecraft:water",1000);
        for(int i=0;i<640;i++) garden.tick();
        h.assertTrue(garden.getItem(18).getItem()==Items.WHEAT && garden.getItem(18).getCount()==2
                && garden.inputs.get("minecraft:water")==750 && garden.energy==0,"cloche harvest balance");
        h.assertTrue(!garden.getItem(0).isEmpty() && !garden.getItem(10).isEmpty(),"seeds and soil retained");
        var deposit=Minerals.at(level,p);
        int count=deposit.remaining();
        deposit.deplete();
        var same=Minerals.at(level,p);
        h.assertTrue(same.mix()==deposit.mix() && same.remaining()==count-1,"same deposit, depletion persists");
        level.setBlockAndUpdate(p,BLOCKS.get("excavator").defaultBlockState());
        var excavator=Grid.at(level,p);
        // The empty GameTest biome is not in the Overworld tag. Supply an eligible mix for the extraction check.
        excavator.deposit=new Minerals.Deposit(same.world(),same.key(),Minerals.MIXES[0]);
        for (int i=0;i<45;i++) {
            excavator.energy=4096;
            h.assertTrue(Minerals.mine(excavator) && excavator.energy==0,"excavator powered tick");
        }
        h.assertTrue(!excavator.getItem(18).isEmpty() && deposit.remaining()==count-2,"one extraction");
        h.succeed();
    }

    @GameTest
    public void storageAndDrops(GameTestHelper h) {
        var l=h.getLevel();
        var relative=new BlockPos(2,2,2);
        var p=h.absolutePos(relative);
        l.setBlockAndUpdate(p,BLOCKS.get("tank").defaultBlockState());
        var tank=Grid.at(l,p);
        h.assertTrue(tank.receive("minecraft:water",512000) && !tank.receive("minecraft:water",1)
                && !tank.receive(MODID+":ethanol",1),"tank capacity and liquid separation");
        l.setBlockAndUpdate(p,BLOCKS.get("silo").defaultBlockState());
        var silo=Grid.at(l,p);
        silo.setItem(0,new ItemStack(Items.IRON_INGOT,64));
        silo.setItem(1,new ItemStack(Items.IRON_INGOT,52));
        silo.setItem(2,new ItemStack(Items.GOLD_INGOT,4));
        silo.storeItems();
        var saved=silo.saveWithFullMetadata(l.registryAccess());
        var restored=(MachineEntity)BlockEntity.loadStatic(p,silo.getBlockState(),saved,l.registryAccess());
        h.assertTrue(restored!=null && restored.storedCount==52 && restored.stored.getItem()==Items.IRON_INGOT
                && restored.getItem(18).getCount()==64 && restored.getItem(2).getCount()==4,"silo saved");
        l.removeBlock(p,false);
        h.assertItemEntityCountIs(Items.IRON_INGOT,relative,2,116);
        h.assertItemEntityCountIs(Items.GOLD_INGOT,relative,2,4);
        h.succeed();
    }

    @GameTest
    public void automatedCrafting(GameTestHelper h) {
        var l=h.getLevel();
        var p=h.absolutePos(new BlockPos(2,2,2));
        l.setBlockAndUpdate(p,BLOCKS.get("assembler").defaultBlockState());
        var m=Grid.at(l,p);
        m.energy=80;
        for (int i=0;i<9;i++) m.setItem(i,new ItemStack(i==4 ? item("creosote_bucket") : Items.OAK_PLANKS));
        h.runAfterDelay((10-l.getGameTime()%10),() -> {
            h.assertTrue(Processing.assemble(m),"craft treated wood");
            h.assertTrue(m.getItem(18).getItem()==item("treated_wood_horizontal") && m.getItem(18).getCount()==8
                    && m.getItem(19).getItem()==Items.BUCKET && m.getItem(4).isEmpty() && m.energy==0,"bucket returned and energy spent");
            h.succeed();
        });
    }

    @GameTest
    public void oresInOverworld(GameTestHelper h) {
        var access = h.getLevel().registryAccess();
        var biomes = access.lookupOrThrow(Registries.BIOME);
        var plains = biomes.getOrThrow(Biomes.PLAINS).value().getGenerationSettings();
        var nether = biomes.getOrThrow(Biomes.NETHER_WASTES).value().getGenerationSettings();
        for (String name : List.of("bauxite","lead","silver","nickel","deep_nickel","uranium")) {
            var feature = access.lookupOrThrow(Registries.PLACED_FEATURE)
                    .getOrThrow(ResourceKey.create(Registries.PLACED_FEATURE,id(name))).value();
            h.assertTrue(plains.hasFeature(feature) && !nether.hasFeature(feature),name+" biome placement");
        }
        h.succeed();
    }

    @GameTest(maxTicks=50)
    public void rotatedPressAndRestoration(GameTestHelper h) {
        var l = h.getLevel();
        var p = h.absolutePos(new BlockPos(2,1,2));
        l.setBlockAndUpdate(p,BLOCKS.get("rs_engineering").defaultBlockState());
        l.setBlockAndUpdate(p.above(),Blocks.PISTON.defaultBlockState().setValue(BlockStateProperties.FACING,Direction.DOWN));
        var top = p.above(2);
        l.setBlockAndUpdate(top,BLOCKS.get("heavy_engineering").defaultBlockState());
        for (var side : List.of(p.south(),p.north())) {
            l.setBlockAndUpdate(side,BLOCKS.get("steel_scaffolding_standard").defaultBlockState());
            l.setBlockAndUpdate(side.above(),BLOCKS.get("conveyor_basic").defaultBlockState());
        }
        h.assertTrue(Assembly.form(l,p,Direction.WEST),"press along Z");
        var m = Grid.at(l,p);
        h.assertTrue(m.name.equals("metal_press") && Grid.at(l,top)==m, "part points to controller");
        var target = HopperBlockEntity.getContainerAt(l,top);
        h.assertTrue(target==m,"hopper can find machine through shell");
        var inserted = HopperBlockEntity.addItem(null,target,new ItemStack(Items.IRON_INGOT),Direction.UP);
        h.assertTrue(inserted.isEmpty() && m.getItem(0).getItem()==Items.IRON_INGOT,"insert iron through top");
        var mold = HopperBlockEntity.addItem(null,target,new ItemStack(item("mold_plate")),Direction.EAST);
        h.assertTrue(mold.isEmpty() && m.getItem(10).getItem()==item("mold_plate"),"insert mold through side");
        m.setItem(18,new ItemStack(item("plate_iron")));
        l.setBlockAndUpdate(p.below(),Blocks.HOPPER.defaultBlockState());
        var hopper = (HopperBlockEntity)l.getBlockEntity(p.below());
        h.assertTrue(HopperBlockEntity.suckInItems(l,hopper) && hopper.getItem(0).getItem()==item("plate_iron")
                && !m.getItem(0).isEmpty(),"hopper extracts only finished products");
        var be = l.getBlockEntity(top);
        var drops = Block.getDrops(l.getBlockState(top),l,top,be);
        h.assertTrue(drops.size()==1 && drops.getFirst().getItem()==item("heavy_engineering"),"broken part drops original");
        l.setBlockAndUpdate(top.above(),BLOCKS.get("capacitor_creative").defaultBlockState());
        Grid.tick(Grid.at(l,top.above()));
        h.assertTrue(m.energy>0,"power through casing");
        l.removeBlock(top,false);
        h.runAfterDelay(22,() -> {
            h.assertTrue(l.getBlockState(p).is(BLOCKS.get("rs_engineering")) && l.isEmptyBlock(top),"restore only unbroken parts");
            h.assertTrue(l.getBlockState(p.above()).is(Blocks.PISTON)
                    && l.getBlockState(p.above()).getValue(BlockStateProperties.FACING)==Direction.DOWN, "orientation preserved");
            h.succeed();
        });
    }

    @GameTest
    public void fluidsAndBlueprints(GameTestHelper h) {
        var l = h.getLevel();
        var p = h.absolutePos(new BlockPos(2,2,2));
        l.setBlockAndUpdate(p, BLOCKS.get("refinery").defaultBlockState());
        var refinery = Grid.at(l,p);
        refinery.energy=10000;
        h.assertTrue(refinery.receive(MODID+":ethanol",1000) && refinery.receive(MODID+":plantoil",1000), "input liquids");
        h.assertTrue(!Processing.tick(refinery), "needs catalyst");
        refinery.setItem(10, new ItemStack(item("dust_saltpeter")));
        for(int i=0;i<125;i++) Processing.tick(refinery);
        h.assertTrue(refinery.inputs.isEmpty() && refinery.amount==2000 && refinery.energy==0, "energy and fluid balance");
        h.assertTrue(refinery.bucket().getItem()==item("biodiesel_bucket") && !refinery.getItem(10).isEmpty(), "biodiesel");
        l.setBlockAndUpdate(p, BLOCKS.get("bottling_machine").defaultBlockState());
        var bottler = Grid.at(l,p);
        bottler.energy=500;
        bottler.receive(MODID+":creosote",1000);
        bottler.setItem(0,new ItemStack(item("mold_plate")));
        bottler.setItem(1,new ItemStack(item("dust_hop_graphite")));
        for (int i=0;i<60;i++) Processing.tick(bottler);
        h.assertTrue(bottler.inputs.get(MODID+":creosote")==750 && bottler.getItem(18).getItem()==item("plate_hop_graphite"), "graphite plate and 750 mB left");
        l.setBlockAndUpdate(p, BLOCKS.get("workbench").defaultBlockState());
        var bench = Grid.at(l,p);
        bench.setItem(10,blueprint("molds"));
        bench.setItem(0,new ItemStack(item("plate_steel"),3));
        bench.setItem(1,new ItemStack(item("wirecutter")));
        for(int i=0;i<8 && !bench.selectedPlan().results()[0].id().endsWith("mold_plate");i++) bench.selection++;
        Processing.tick(bench);
        h.assertTrue(bench.getItem(18).getItem()==item("mold_plate") && bench.getItem(1).getDamageValue()==1, "selected mold and cutter wear");
        h.succeed();
    }

    @GameTest
    public void poweredPress(GameTestHelper h) {
        var l = h.getLevel();
        var p = h.absolutePos(new BlockPos(1,2,1));
        l.setBlockAndUpdate(p, BLOCKS.get("capacitor_creative").defaultBlockState());
        l.setBlockAndUpdate(p.above(), BLOCKS.get("connector_lv").defaultBlockState());
        l.setBlockAndUpdate(p.east(3), BLOCKS.get("metal_press").defaultBlockState());
        l.setBlockAndUpdate(p.east(3).above(), BLOCKS.get("connector_lv").defaultBlockState());
        var source = Grid.at(l,p);
        var a = Grid.at(l,p.above());
        var b = Grid.at(l,p.east(3).above());
        var target = Grid.at(l,p.east(3));
        target.setItem(0,new ItemStack(Items.IRON_INGOT));
        target.setItem(10,new ItemStack(item("mold_plate")));
        h.assertTrue(!Processing.tick(target), "press needs power");
        h.assertTrue(!Grid.connect(a,b,"wirecoil_steel"), "wrong voltage");
        h.assertTrue(Grid.connect(a,b,"wirecoil_copper"), "connect LV");
        Grid.tick(source);
        h.assertTrue(target.energy>0 && target.energy<2048, "transfer loss");
        int stored = target.energy;
        for (int i=18;i<27;i++) target.setItem(i,new ItemStack(Items.STONE,64));
        h.assertTrue(!Processing.tick(target) && target.energy==stored && target.getItem(0).getCount()==1,
                "full output pauses without spending power or inputs");
        target.setItem(18,ItemStack.EMPTY);
        Grid.tick(source);
        h.assertTrue(target.energy==stored,"LV budget cannot be spent twice this tick");
        h.runAfterDelay(1,() -> {
            Grid.tick(source);
            for (int i=0; i<60; i++) Processing.tick(target);
            h.assertTrue(target.getItem(18).getItem()==item("plate_iron"), "pressed plate");
            h.assertTrue(!target.getItem(10).isEmpty(), "mold retained");
            var saved = target.saveWithFullMetadata(l.registryAccess());
            var loaded = (MachineEntity)BlockEntity.loadStatic(target.getBlockPos(),target.getBlockState(),saved,l.registryAccess());
            h.assertTrue(loaded != null && loaded.getItem(18).getItem()==item("plate_iron") && loaded.energy==target.energy, "saved inventory and energy");
            Grid.disconnect(a);
            int before = target.energy;
            Grid.tick(source);
            h.assertTrue(target.energy == before && b.wires.isEmpty(), "wire removal cuts power");
            h.succeed();
        });
    }

    @GameTest
    public void toolWear(GameTestHelper h) {
        var l = h.getLevel();
        ItemStack hammer = new ItemStack(item("hammer"));
        var input = CraftingInput.of(2,1,List.of(hammer, new ItemStack(Items.IRON_INGOT)));
        var recipe = l.recipeAccess().getRecipeFor(RecipeType.CRAFTING,input,l).orElseThrow().value();
        var remaining = recipe.getRemainingItems(input);
        h.assertTrue(remaining.get(0).getItem()==hammer.getItem() && remaining.get(0).getDamageValue()==1, "hammer wears once");
        hammer.setDamageValue(hammer.getMaxDamage()-1);
        h.assertTrue(recipe.getRemainingItems(input).get(0).isEmpty(), "broken hammer is consumed");
        h.succeed();
    }

    @GameTest
    public void cokeAndSteel(GameTestHelper h) {
        var l = h.getLevel();
        var p = h.absolutePos(new BlockPos(2,2,1));
        for (int x=-1;x<=1;x++) for (int y=-1;y<=1;y++) for(int z=0;z<3;z++)
            l.setBlockAndUpdate(p.offset(x,y,z), BLOCKS.get("cokebrick").defaultBlockState());
        h.assertTrue(Assembly.form(l,p,Direction.NORTH), "3x3x3 coke oven");
        var m = Grid.at(l,p);
        m.setItem(0,new ItemStack(Items.COAL, 2));
        Processing.tick(m);
        m.progress = Processing.RECIPES[m.recipe].time()-1;
        Processing.tick(m);
        h.assertTrue(m.getItem(18).getItem()==item("coal_coke") && m.getItem(18).getCount()==2, "partial batch");
        h.assertTrue(m.amount==1000 && m.bucket().getItem()==item("creosote_bucket"), "creosote");
        l.setBlockAndUpdate(p, BLOCKS.get("blast_furnace").defaultBlockState());
        var furnace = Grid.at(l,p);
        furnace.setItem(0, new ItemStack(Items.IRON_INGOT));
        h.assertTrue(!Processing.tick(furnace), "requires fuel");
        furnace.setItem(9,new ItemStack(item("coal_coke")));
        for (int i=0;i<1200;i++) Processing.tick(furnace);
        h.assertTrue(furnace.getItem(18).getItem()==item("ingot_steel") && furnace.getItem(19).getItem()==item("slag"), "steel & slag");
        h.succeed();
    }
}
