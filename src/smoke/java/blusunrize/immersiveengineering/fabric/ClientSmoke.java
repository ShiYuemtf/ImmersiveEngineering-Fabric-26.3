package blusunrize.immersiveengineering.fabric;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import java.util.Arrays;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.client.gui.screens.inventory.BookViewScreen;
import java.util.Set;
import static blusunrize.immersiveengineering.fabric.ImmersiveEngineering.*;

public final class ClientSmoke implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        try (var world = context.worldBuilder().create()) {
            var conn = world.getConnection();
            conn.waitForChunksDownload();
            if (Boolean.getBoolean("ie.testFarmersDelight")) {
                conn.waitForClientboundPackets();
                context.runOnClient(client -> {
                    int synced=0;
                    for (String machine:java.util.List.of("cloche","crusher","metal_press","squeezer","fermenter"))
                        for (var r:MachineRecipe.recipes(machine,client.level))
                            if (r.key().startsWith("farmersdelight:integration/immersiveengineering/")) synced++;
                    var tomato=new ItemStack(BuiltInRegistries.ITEM.getOptional(
                            Identifier.parse("farmersdelight:tomato")).orElseThrow());
                    if (synced!=16 || !MachineEntity.accepts("fermenter",new net.minecraft.world.SimpleContainer(27),
                            0,tomato,client.level)) throw new AssertionError("Farmer's Delight sync: "+synced);
                    System.out.println("IE client: 16 Farmer's Delight recipes synchronized and tomato accepted");
                });
            }
            BlockPos start = world.getServer().computeOnServer(server -> {
                var player = conn.getServerPlayer();
                var level = conn.getServerLevel();
                var base = player.blockPosition().above(8);
                for (int x=-7;x<=7;x++) for(int z=-2;z<=10;z++)
                    level.setBlockAndUpdate(base.offset(x,-1,z),BLOCKS.get("treated_wood_horizontal").defaultBlockState());
                player.teleportTo(level,base.getX()+.5,base.getY(),base.getZ()+.5,Set.of(),0,10,false);
                var p = base.offset(3,0,5);
                level.setBlockAndUpdate(p,BLOCKS.get("capacitor_creative").defaultBlockState());
                level.setBlockAndUpdate(p.west(6),BLOCKS.get("electric_lantern").defaultBlockState());
                for (var pos : new BlockPos[]{p.above(),p.west(6).above()})
                    level.setBlockAndUpdate(pos,BLOCKS.get("connector_lv").defaultBlockState());
                if (!Grid.connect(Grid.at(level,p.above()),Grid.at(level,p.west(6).above()),"wirecoil_copper"))
                    throw new AssertionError("wire placement failed");
                String[] materials={"ore_lead","ore_nickel","ore_silver","ore_uranium","ore_aluminum"};
                for (int i=0;i<materials.length;i++)
                    level.setBlockAndUpdate(p.west(1+i),BLOCKS.get(materials[i]).defaultBlockState());
                return p;
            });
            conn.waitForClientboundPackets();
            context.waitFor(c -> Grid.at(c.level,start.above())!=null && !Grid.at(c.level,start.above()).wires.isEmpty(),300);
            conn.waitForChunksRender();
            context.waitTicks(35);
            context.takeScreenshot("ie-wire");
            for (var row : new String[][]{
                    {"coke_oven","metal_press","crusher"},
                    {"arc_furnace","blast_furnace","alloy_smelter"},
                    {"squeezer","fermenter","refinery"},
                    {"diesel_generator","sawmill"},
                    {"bottling_machine","mixer"},
                    {"advanced_blast_furnace","auto_workbench","assembler"},
                    {"tank","silo"},{"excavator"}}) {
                var originPos=world.getServer().computeOnServer(server -> {
                    var player = conn.getServerPlayer();
                    var level = conn.getServerLevel();
                    var origin = player.blockPosition().above(10);
                    for (int x=-10;x<=10;x++) for(int z=-12;z<=1;z++)
                        level.setBlockAndUpdate(origin.offset(x,-1,z),BLOCKS.get("treated_wood_horizontal").defaultBlockState());
                    player.teleportTo(level,origin.getX()+.5,origin.getY()+2,origin.getZ()+.5,Set.of(),180,row.length==1 ? -8 : 10,false);
                    for (int i=0;i<row.length;i++) {
                        String key = row[i];
                        var plan = Arrays.stream(Assembly.TEMPLATES).filter(a->a.machine().equals(key)).findFirst().orElseThrow();
                        var base = origin.offset((row.length==1 ? -4 : row.length==2 ? -5 : -7)+i*5,0,-10);
                        BlockPos trigger = null;
                        for (var part : plan.parts()) {
                            var pos = key.equals("excavator") ? base.offset(part.z(),part.y(),2-part.x()) :
                                    base.offset(part.x(),part.y(),part.z());
                            var block = BuiltInRegistries.BLOCK.getOptional(Identifier.parse(part.name())).orElseThrow();
                            level.setBlockAndUpdate(pos,block.defaultBlockState());
                            if (block==BLOCKS.get(plan.trigger())) trigger = pos;
                        }
                        if (!Assembly.form(level,trigger,Direction.SOUTH)) throw new AssertionError("Failed to assemble "+key);
                        if (!Grid.at(level,trigger).name.equals(key)) throw new AssertionError("Wrong structure "+key);
                        if (key.equals("excavator")) {
                            level.setBlockAndUpdate(base.offset(9,0,2),BLOCKS.get("cloche").defaultBlockState());
                            Grid.at(level,trigger).energy=100000;
                        }
                        if (key.equals("coke_oven")) {
                            var oven = Grid.at(level,trigger);
                            oven.setItem(0,new ItemStack(Items.COAL,8));
                            oven.progress=2500;
                            oven.recipe=Arrays.stream(Processing.RECIPES).filter(r->r.machine().equals("coke_oven")
                                    && r.inputs()[0].id().equals("minecraft:coal")).findFirst().orElseThrow().index();
                            oven.fill(MODID+":creosote",2500);
                        }
                    }
                    return origin;
                });
                conn.waitForClientboundPackets();
                conn.waitForChunksRender();
                context.waitTicks(30);
                context.takeScreenshot("ie-"+row[0]);
                if (row[0].equals("coke_oven")) {
                    world.getServer().computeOnServer(server -> {
                        var player = conn.getServerPlayer();
                        var level = conn.getServerLevel();
                        var at = player.blockPosition().offset(-6,0,-8);
                        player.teleportTo(level,at.getX()+.5,at.getY(),at.getZ()+2.5,Set.of(),180,5,false);
                        level.getBlockState(at).useWithoutItem(level,player,new BlockHitResult(Vec3.atCenterOf(at),Direction.SOUTH,at,false));
                        return true;
                    });
                    conn.waitForClientboundPackets();
                    context.waitFor(c -> c.player.containerMenu instanceof MachineMenu m && m.values.get(2)==2500
                            && m.device().equals("coke_oven") && m.getSlot(0).mayPlace(new ItemStack(Items.COAL))
                            && !m.getSlot(0).mayPlace(new ItemStack(Items.STONE)),100);
                    context.waitTicks(6);
                    context.takeScreenshot("ie-menu");
                    context.runOnClient(c -> c.player.closeContainer());
                }
                if (row[0].equals("excavator")) {
                    BlockPos far=originPos.offset(-4,3,-9);
                    context.waitFor(c -> Grid.at(c.level,far)!=null && Grid.at(c.level,far).name.equals("excavator"),100);
                    world.getServer().computeOnServer(server -> {
                        var player=conn.getServerPlayer();
                        var level=conn.getServerLevel();
                        var stand=far.west(3).below();
                        level.setBlockAndUpdate(stand.below(),BLOCKS.get("treated_wood_horizontal").defaultBlockState());
                        player.teleportTo(level,stand.getX()+.5,stand.getY(),stand.getZ()+.5,Set.of(),-90,0,false);
                        if (Grid.at(level,far).stillValid(player)) throw new AssertionError("test must be beyond controller range");
                        level.getBlockState(far).useWithoutItem(level,player,new BlockHitResult(Vec3.atCenterOf(far),Direction.WEST,far,false));
                        return true;
                    });
                    conn.waitForClientboundPackets();
                    context.waitFor(c -> c.player.containerMenu instanceof MachineMenu m && m.device().equals("excavator"),100);
                    context.waitTicks(12);
                    world.getServer().computeOnServer(server -> {
                        if (!(conn.getServerPlayer().containerMenu instanceof MachineMenu)) throw new AssertionError("remote shell closed");
                        conn.getServerLevel().removeBlock(far,false);
                        return true;
                    });
                    context.waitFor(c -> !(c.player.containerMenu instanceof MachineMenu),100);
                    System.out.println("IE client: remote excavator shell menu and removal verified");
                }
            }
            world.getServer().computeOnServer(server -> {
                var player=conn.getServerPlayer();
                var level=conn.getServerLevel();
                var origin=player.blockPosition().above(10);
                var wind=origin.offset(-4,2,-11);
                var wheel=origin.offset(4,1,-11);
                level.setBlockAndUpdate(origin.below(),BLOCKS.get("treated_wood_horizontal").defaultBlockState());
                level.setBlockAndUpdate(wind,BLOCKS.get("windmill").defaultBlockState());
                level.setBlockAndUpdate(wheel,BLOCKS.get("watermill").defaultBlockState());
                level.setBlockAndUpdate(wheel.below(3),net.minecraft.world.level.block.Blocks.WATER.defaultBlockState());
                player.teleportTo(level,origin.getX()+.5,origin.getY(),origin.getZ()+.5,Set.of(),180,0,false);
                return origin;
            });
            conn.waitForClientboundPackets();
            context.waitTicks(15);
            context.takeScreenshot("ie-rotors");
            context.runOnClient(client -> {
                CreativeModeTabs.tryRebuildTabContents(client.level.enabledFeatures(),false,client.level.registryAccess());
                client.gui.setScreen(new BookViewScreen(new BookViewScreen.BookAccess(Manual.pages())));
            });
            context.waitTicks(10);
            context.takeScreenshot("ie-manual");
            context.runOnClient(client -> client.gui.setScreen(null));
            System.out.println("IE client: in-world wire synchronized and rendered");
        }
    }
}
