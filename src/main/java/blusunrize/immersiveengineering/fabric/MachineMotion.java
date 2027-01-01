package blusunrize.immersiveengineering.fabric;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/** Server-owned working time. Clients interpolate from a snapshot, without a packet per tick. */
final class MachineMotion {
    // Whole revolutions for all rotors, and a whole number of 16-frame belt loops.
    static final int PERIOD = 7200;
    static final int POUR = 40;
    int ticks, progress, duration;
    long snapshot = -1, pourStart = -1;
    String crop = "";
    ItemStack display = ItemStack.EMPTY;

    static MachineMotion forDevice(String name) {
        return switch (name) {
            case "windmill", "watermill", "excavator", "crusher", "mixer", "diesel_generator",
                 "sawmill", "metal_press", "bottling_machine", "squeezer", "auto_workbench",
                 "cloche", "arc_furnace", "assembler" -> new MachineMotion();
            default -> null;
        };
    }

    boolean advance(MachineEntity m, boolean active) {
        // Block updates can be flushed at the beginning of the following world tick.
        // Anchor interpolation to the work just performed, not to packet serialization.
        snapshot=m.getLevel().getGameTime();
        if (active) ticks = (ticks+1)%PERIOD;
        // The last successful tick resets processing progress to zero.
        boolean pour = active && m.progress==0 && m.name.equals("arc_furnace");
        if (pour) pourStart = snapshot;
        boolean restart = m.progress>0 && m.cycleTicks>0 && (progress+1!=m.progress || duration!=m.cycleTicks);
        boolean reset = !active && progress>0 && m.progress==0;
        progress=m.progress;
        duration=m.cycleTicks;
        if (progress==0) crop="";
        return pour || active && restart || reset;
    }

    void save(ValueOutput out) {
        out.putInt("motionTicks",ticks);
        if (!crop.isEmpty()) out.putString("motionCrop",crop);
        if (pourStart>=0) out.putLong("motionPour",pourStart);
    }

    void load(ValueInput in, int savedProgress) {
        ticks=Math.floorMod(in.getIntOr("motionTicks",savedProgress),PERIOD);
        crop=in.getStringOr("motionCrop","");
        pourStart=in.getLongOr("motionPour",-1);
    }

    void writeSnapshot(CompoundTag tag, MachineEntity m) {
        tag.putLong("motionTime",snapshot<0 ? m.getLevel().getGameTime() : snapshot);
        tag.putInt("motionTicks",ticks);
        tag.putInt("motionProgress",m.progress);
        tag.putInt("motionDuration",m.cycleTicks);
        if (pourStart>=0) tag.putLong("motionPour",pourStart);
        if (!crop.isEmpty()) tag.putString("motionCrop",crop);
    }

    void readSnapshot(ValueInput in) {
        load(in,0);
        snapshot=in.getLongOr("motionTime",0);
        progress=in.getIntOr("motionProgress",0);
        duration=in.getIntOr("motionDuration",0);
        var id=Identifier.tryParse(crop);
        display=id==null ? ItemStack.EMPTY : BuiltInRegistries.ITEM.getOptional(id)
                .map(ItemStack::new).orElse(ItemStack.EMPTY);
    }
}
