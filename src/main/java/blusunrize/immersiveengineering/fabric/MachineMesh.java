package blusunrize.immersiveengineering.fabric;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import org.joml.Vector3f;
import java.util.HashMap;
import java.util.Map;

/** Original OBJ coordinates relative to the oriented, bottom corner of the NBT structure. */
record MachineMesh(int[] origin, Group[] groups) {
    private static final Map<String, MachineMesh> CACHE = new HashMap<>();
    static final class Group {
        String texture, motion;
        float[] vertices;
        private transient RenderType off, on;
        private RenderType material(boolean active) {
            if (off==null) {
                var name=Identifier.parse(texture);
                var file=name.withPath("textures/"+name.getPath()+".png");
                off=RenderTypes.entityCutout(file);
                on=texture.contains("_off") ? RenderTypes.entityCutout(file.withPath(file.getPath().replace("_off","_on"))) : off;
            }
            return active ? on : off;
        }
    }
    static MachineMesh get(String name) {
        return CACHE.computeIfAbsent(name, k -> ImmersiveEngineering.data("mesh/"+k,MachineMesh.class));
    }
    void draw(WireRenderer.State state, PoseStack pose, SubmitNodeCollector collector) {
        var start = state.part;
        pose.pushPose();
        pose.translate(.5,0,.5);
        pose.rotateDegrees(Axis.YP,-90*state.rotation);
        pose.translate(origin[0]-start.x()-.5,origin[1]-start.y(),origin[2]-start.z()-.5);
        float t = state.running ? state.time : 0;
        float stroke = t==0 ? 0 : (float)(1-Math.cos(t*Math.PI/30))*.5F;
        for (var g : groups) {
            boolean moving=!g.motion.equals("base");
            if (moving) pose.pushPose();
            switch (g.motion) {
                case "bucket_wheel" -> {
                    pose.translate(.5,.5,-3.5);
                    pose.rotateDegrees(Axis.XP,-t);
                    pose.translate(-.5,-.5,-.5);
                }
                case "windmill", "watermill" -> {
                    pose.translate(.5,.5,0);
                    pose.rotateDegrees(Axis.ZP,t*(g.motion.equals("windmill") ? 1.5F : -.9F));
                    pose.translate(-.5,-.5,0);
                }
                case "metal_press_piston" -> pose.translate(0,-.65F*stroke,0);
                case "squeezer_piston" -> pose.translate(0,-.4F*stroke,1);
                case "crusher_drum_left", "crusher_drum_right" -> {
                    boolean left = g.motion.endsWith("left");
                    pose.translate(.5,1.5,left ? 1 : 0);
                    pose.rotateDegrees(Axis.XP,(left ? 10 : -10)*t);
                    pose.translate(-.5,-.5,-.5);
                }
                case "mixer_agitator" -> {
                    pose.translate(0,.5,1);
                    pose.rotateDegrees(Axis.YP,9*t);
                    pose.translate(-.5,-.5,-.5);
                }
                case "diesel_generator_fan" -> {
                    pose.translate(.5,.6875,.5);
                    pose.rotateDegrees(Axis.ZP,24*t);
                    pose.translate(-.5,0,-.5);
                }
                case "bottling_machine_animated" -> pose.translate(0,.125F*stroke,0);
                case "sawmill_animated" -> {
                    pose.translate(1.5,.125,0);
                    pose.rotateDegrees(Axis.ZP,36*t);
                    pose.translate(0,0,-.5);
                }
            }
            boolean conveyor = g.texture.endsWith("/conveyor");
            float frame = ((int)t)&15;
            float[] v = g.vertices;
            int light = state.lightCoords;
            collector.submitCustomGeometry(pose, g.material(state.running), (mat,buf) -> {
                // obj.mesh writes four vertices with a shared face normal, including triangle fans.
                var pos=new Vector3f();
                var normal=new Vector3f();
                for (int q=0;q<v.length;q+=32) {
                    mat.transformNormal(v[q+5],v[q+6],v[q+7],normal);
                    for (int i=q;i<q+32;i+=8) {
                        mat.pose().transformPosition(v[i],v[i+1],v[i+2],pos);
                        buf.addVertex(pos.x,pos.y,pos.z,-1,v[i+3],conveyor ? (frame+v[i+4])/16F : v[i+4],
                                OverlayTexture.NO_OVERLAY,light,normal.x,normal.y,normal.z);
                    }
                }
            });
            if (moving) pose.popPose();
        }
        pose.popPose();
    }
}
