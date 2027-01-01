package blusunrize.immersiveengineering.fabric;

import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererRegistry;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.joml.Vector3f;
import java.util.Map;

public final class WireRenderer implements ClientModInitializer, BlockEntityRenderer<MachineEntity, WireRenderer.State> {
    private static final Assembly.Part CENTER = new Assembly.Part(0,0,0,"");
    private static final AABB CLOCHE = new AABB(-.05,-.05,-.05,1.05,3.05,1.05);
    // Include the swept area, even with the hub, controller or both wire ends outside the view.
    private static final AABB ROTOR = new AABB(-5,-5,-5,6,6,6);
    private static final AABB MACHINE = new AABB(-8,-8,-8,9,9,9);
    private static final AABB EXCAVATOR = new AABB(-14,-14,-14,15,15,15);
    static final class State extends BlockEntityRenderState {
        Map<BlockPos, String> links = Map.of();
        MachineMesh mesh;
        Assembly.Part part;
        AABB bounds;
        int rotation;
        boolean running;
        float time, phase, pour;
        ItemStackRenderState crop;
    }
    @Override public void onInitializeClient() {
        Manual.register();
        MenuScreens.register(ImmersiveEngineering.MENU,MachineScreen::new);
        BlockEntityRendererRegistry.register(ImmersiveEngineering.MACHINE, ctx -> this);
    }
    @Override public State createRenderState() { return new State(); }
    @Override public boolean shouldRenderOffScreen() { return true; }
    @Override public boolean shouldRender(MachineEntity m, Vec3 camera) {
        if (m.plan==null && !m.name.equals("cloche") && !m.name.equals("windmill") && !m.name.equals("watermill")) {
            if (m.wires.isEmpty()) return false;
            boolean owner=false;
            for (var end:m.wires.keySet()) if (m.getBlockPos().compareTo(end)<0) { owner=true; break; }
            if (!owner) return false;
        }
        return BlockEntityRenderer.super.shouldRender(m,camera);
    }
    @Override public void extractRenderState(MachineEntity entity, State state, float delta, Vec3 camera,
                                             ModelFeatureRenderer.CrumblingOverlay overlay) {
        BlockEntityRenderState.extractBase(entity, state, overlay);
        state.links = entity.renderLinks();
        state.mesh = null;
        if (entity.plan!=null && entity.anchor>=0 && entity.anchor < entity.plan.parts().length) {
            state.mesh = MachineMesh.get(entity.name);
            state.bounds = entity.name.equals("excavator") ? EXCAVATOR : MACHINE;
            state.part = entity.plan.parts()[entity.anchor];
            state.rotation = entity.rotation;
        } else if (entity.name.equals("windmill") || entity.name.equals("watermill") || entity.name.equals("cloche")) {
            state.mesh = MachineMesh.get(entity.name);
            state.part = CENTER;
            state.bounds = entity.name.equals("cloche") ? CLOCHE : ROTOR;
            state.rotation = entity.getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING).get2DDataValue();
        }
        if (state.mesh==null) return;
        state.running = entity.getBlockState().getValue(BlockStateProperties.LIT);
        state.time=state.phase=0;
        state.pour=-1;
        state.crop=null;
        var motion=entity.motion;
        if (motion==null) return;
        long now=entity.getLevel().getGameTime();
        long elapsed=state.running ? Math.max(0,now-motion.snapshot) : 0;
        float partial=state.running ? delta : 0;
        state.time=(motion.ticks+elapsed)%MachineMotion.PERIOD+partial;
        if (motion.duration>0)
            state.phase=Math.min(1,(motion.progress+elapsed+partial)/motion.duration);
        if (motion.pourStart>=0 && now>=motion.pourStart && now-motion.pourStart<MachineMotion.POUR)
            state.pour=(now-motion.pourStart+delta)/MachineMotion.POUR;
        if (!motion.display.isEmpty() && state.phase>0 && state.phase<1) {
            state.crop=new ItemStackRenderState();
            Minecraft.getInstance().getItemModelResolver().updateForTopItem(state.crop,motion.display,
                    ItemDisplayContext.FIXED,entity.getLevel(),null,0);
        }
    }
    @Override public void submit(State state, PoseStack stack, SubmitNodeCollector collector, CameraRenderState camera) {
        var frustum=camera.cullFrustum;
        if (state.mesh!=null && (frustum==null || frustum.isVisible(state.bounds.move(state.blockPos))))
            state.mesh.draw(state,stack,collector);
        for (var edge : state.links.entrySet()) {
            if (state.blockPos.compareTo(edge.getKey()) >= 0) continue;
            BlockPos d = edge.getKey().subtract(state.blockPos);
            float slack = (float)Math.hypot(d.getX(),d.getZ())*.12F;
            if (frustum!=null && !frustum.isVisible(new AABB(state.blockPos).expandTowards(d.getX(),d.getY(),d.getZ())
                    .expandTowards(0,-slack*.25,0).inflate(.25))) continue;
            float height = switch (Grid.tier(edge.getValue())) {
                case "lv" -> .47F;
                case "mv" -> .53F;
                default -> .72F;
            };
            int color = switch (edge.getValue()) {
                case "wirecoil_copper" -> 0xFFB8693B;
                case "wirecoil_electrum" -> 0xFFE2C064;
                case "wirecoil_steel" -> 0xFF888B92;
                default -> 0xFF322E30;
            };
            collector.submitCustomGeometry(stack, RenderTypes.lines(), (pose, buf) -> {
                var normal=new Vector3f();
                var pos=new Vector3f();
                for (int i=0;i<24;i++) {
                    float mid = (i+.5F)/24;
                    normal.set(d.getX(),d.getY()-slack*(1-2*mid),d.getZ()).normalize();
                    pose.transformNormal(normal,normal);
                    for (int j=i; j<=i+1; j++) {
                        float t = j/24F;
                        pose.pose().transformPosition(.5F+d.getX()*t,height+d.getY()*t-slack*t*(1-t),.5F+d.getZ()*t,pos);
                        buf.addVertex(pos.x,pos.y,pos.z).setColor(color).setNormal(normal.x,normal.y,normal.z).setLineWidth(3F);
                    }
                }
            });
        }
    }
}
