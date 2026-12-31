package blusunrize.immersiveengineering.fabric;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.core.BlockPos;
import static blusunrize.immersiveengineering.fabric.ImmersiveEngineering.*;

/** Runs only in a separate probe JAR against the packaged mod. Times use the wall clock, not game ticks. */
public final class FactoryBenchmark implements FabricClientGameTest {
    private static final ThreadMXBean THREADS = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
    private static final int FRAMES = 180;
    private final long[] intervals = new long[FRAMES];
    private int count = -1, states;
    private long start, last, allocated;
    private static long allocated() { return THREADS.getCurrentThreadAllocatedBytes(); }

    private void sample(String angle, int round, ClientGameTestContext ctx) {
        ctx.runOnClient(c -> count=0);
        ctx.waitFor(c -> count>FRAMES,1800);
        ctx.runOnClient(c -> {
            count=-1;
            Arrays.sort(intervals);
            System.out.printf(Locale.ROOT,"IE bench sample angle=%s run=%d frames=%d fps=%.2f p50=%.3f p95=%.3f KiBPerFrame=%.2f states=%d%n",
                    angle,round,FRAMES,FRAMES*1e9/(last-start),intervals[FRAMES/2]/1e6,
                    intervals[FRAMES*95/100-1]/1e6,allocated/(1024.0*FRAMES),states);
        });
    }

    @Override public void runTest(ClientGameTestContext ctx) {
        LevelRenderEvents.END_MAIN.register(context -> {
            if (count<0 || count>FRAMES) return;
            long now=System.nanoTime();
            if (count==0) {
                allocated=allocated();
                start=now;
            } else intervals[count-1]=now-last;
            last=now;
            if (count++==FRAMES) {
                allocated=allocated()-allocated;
                states=context.levelState().blockEntityRenderStates.size();
            }
        });
        try (var world=ctx.worldBuilder().create()) {
            var conn=world.getConnection();
            conn.waitForChunksDownload();
            var pos=world.getServer().computeOnServer(server -> {
                var level=conn.getServerLevel();
                var player=conn.getServerPlayer();
                var p=new BlockPos(0,190,0);
                level.setBlockAndUpdate(p.below(),BLOCKS.get("treated_wood_horizontal").defaultBlockState());
                player.teleportTo(level,.5,190,.5,Set.of(),180,1,false);
                return p;
            });
            conn.waitForClientboundPackets();
            conn.waitForChunksDownload();
            ctx.runOnClient(c -> {
                c.options.enableVsync().set(false);
                c.getFramerateLimitTracker().setFramerateLimit(260);
                System.out.println("IE bench resolution="+c.getWindow().getWidth()+"x"+c.getWindow().getHeight()+
                        " view="+c.options.getEffectiveRenderDistance()+" vsync="+c.options.enableVsync().get());
            });
            world.getServer().runOnServer(server -> {
                var l=conn.getServerLevel();
                for (int x=-3;x<=3;x++) for(int y=-2;y<=2;y++)
                    l.setBlockAndUpdate(pos.offset(x*9,2+y*9,-29),BLOCKS.get("windmill").defaultBlockState());
                for (int x=-12;x<=12;x++) for(int z=0;z<6;z++)
                    l.setBlockAndUpdate(pos.offset(x*2,-1-z*2,-19+z*2),BLOCKS.get("cloche").defaultBlockState());
                for (int x=-24;x<24;x++) for (int z=0;z<16;z++)
                    l.setBlockAndUpdate(pos.offset(x,-14,-8-z),BLOCKS.get("fluid_pipe").defaultBlockState());
                for (int x=-3;x<3;x++) for (int y=0;y<12;y++) {
                    var a=pos.offset(x*8,4+y,-22);
                    var b=a.east(7);
                    l.setBlockAndUpdate(a,BLOCKS.get("connector_lv").defaultBlockState());
                    l.setBlockAndUpdate(b,BLOCKS.get("connector_lv").defaultBlockState());
                    if (!Grid.connect(Grid.at(l,a),Grid.at(l,b),"wirecoil_copper")) throw new AssertionError("link");
                }
            });
            conn.waitForClientboundPackets();
            ctx.waitFor(c -> Grid.at(c.level,pos.offset(0,2,-29))!=null &&
                    Grid.at(c.level,pos.offset(-24,-14,-23))!=null,300);
            conn.waitForChunksRender();
            ctx.waitTicks(75);
            ctx.takeScreenshot("bench-front");
            ctx.runOnClient(c -> {
                var pipe=BLOCKS.get("fluid_pipe").defaultBlockState();
                for(int j=0;j<2;j++) {
                    var entities=new MachineEntity[8192];
                    long initial=allocated();
                    for(int i=0;i<entities.length;i++) entities[i]=new MachineEntity(pos,pipe);
                    long bytes=allocated()-initial;
                    java.lang.ref.Reference.reachabilityFence(entities);
                    if (j==1) System.out.println("IE bench pipeConstructBytes="+bytes/entities.length);
                }
            });
            for (int a=0;a<2;a++) {
                if (a==1) {
                    world.getServer().runOnServer(s -> conn.getServerPlayer().teleportTo(conn.getServerLevel(),
                            .5,190,.5,Set.of(),0,1,false));
                    conn.waitForClientboundPackets();
                    ctx.waitTicks(30);
                    ctx.takeScreenshot("bench-back");
                }
                ctx.runOnClient(c -> {
                    System.gc();
                    var mem=ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
                    System.out.println("IE bench heapMiB="+mem.getUsed()/1048576+" yaw="+c.player.getYRot());
                });
                ctx.waitTicks(25);
                for (int r=1;r<=3;r++) sample(a==0?"front":"back",r,ctx);
            }
        }
    }
}
