package blusunrize.immersiveengineering.fabric;

import java.lang.management.ManagementFactory;
import java.lang.ref.Reference;
import java.util.Arrays;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import static blusunrize.immersiveengineering.fabric.ImmersiveEngineering.BLOCKS;

/** Test only: measure retained heap deltas with both the array and positions excluded. */
public final class EntityFootprint implements FabricClientGameTest {
    private static long live() {
        System.gc();
        return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
    }
    @Override public void runTest(ClientGameTestContext ctx) {
        ctx.runOnClient(client -> {
            var state=BLOCKS.get("fluid_pipe").defaultBlockState();
            var held=new MachineEntity[65536];
            for (int run=0;run<=3;run++) {
                Arrays.fill(held,null);
                long empty=live();
                for (int i=0;i<held.length;i++) held[i]=new MachineEntity(BlockPos.ZERO,state);
                long used=live()-empty;
                Reference.reachabilityFence(held);
                if (run>0) System.out.println("IE footprint sample run="+run+" entities="+held.length+
                        " retainedBytes="+used+" perPipe="+Math.round((double)used/held.length));
            }
        });
    }
}
