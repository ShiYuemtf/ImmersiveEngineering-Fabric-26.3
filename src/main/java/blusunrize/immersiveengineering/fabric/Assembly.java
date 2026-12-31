package blusunrize.immersiveengineering.fabric;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.Container;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import static blusunrize.immersiveengineering.fabric.ImmersiveEngineering.*;

record Assembly(String machine, Part[] parts) {
    record Part(int x, int y, int z, String name) {}
    static final Assembly[] TEMPLATES = data("structures", Assembly[].class);

    static final java.util.Map<String,Assembly> BY_NAME = java.util.Arrays.stream(TEMPLATES)
            .collect(java.util.stream.Collectors.toUnmodifiableMap(Assembly::machine,a -> a));

    String trigger() {
        return switch (machine) {
            case "coke_oven" -> "cokebrick";
            case "alloy_smelter" -> "alloybrick";
            case "blast_furnace" -> "blastbrick";
            case "advanced_blast_furnace" -> "blastbrick_reinforced";
            case "silo", "tank" -> "sheetmetal_iron";
            default -> "rs_engineering";
        };
    }

    enum Check { READY, UNLOADED, INVALID }

    long anchorKey(int index) {
        var p=parts[index];
        return new BlockPos(p.x,p.y,p.z).asLong();
    }
    int anchorIndex(long key) {
        for (int i=0;i<parts.length;i++)
            if (anchorKey(i)==key && parts[i].name.equals(id(trigger()).toString())) return i;
        return -1;
    }

    BlockPos position(BlockPos pos, int anchor, int rotation, Part part) {
        Part start = parts[anchor];
        int dx = part.x-start.x, dz = part.z-start.z;
        for (int i=0; i<rotation; i++) {
            int old = dx;
            dx = -dz;
            dz = old;
        }
        return pos.offset(dx, part.y-start.y, dz);
    }

    Check check(Level level, BlockPos pos, int anchor, int rotation, boolean formed) {
        if (anchor<0 || anchor>=parts.length || !parts[anchor].name.equals(id(trigger()).toString())) return Check.INVALID;
        MachineEntity owner=null;
        if (formed) {
            if (!(level.getBlockEntity(pos) instanceof MachineEntity m) || m.plan!=this) return Check.INVALID;
            owner=m;
        }
        boolean unloaded=false;
        for (Part part : parts) {
            if (part == parts[anchor] || formed && part.name.equals("minecraft:air")) continue;
            BlockPos target = position(pos, anchor, rotation, part);
            if (!level.isLoaded(target)) {
                if (!formed) return Check.UNLOADED;
                unloaded=true;
                continue;
            }
            var state = level.getBlockState(target);
            if (formed) {
                if (!(level.getBlockEntity(target) instanceof Shell.Entity shell) || !shell.belongsTo(owner))
                    return Check.INVALID;
                state = shell.original;
            }
            if (!BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString().equals(part.name)) return Check.INVALID;
            if (formed || level.isClientSide() || !state.hasBlockEntity()) continue;
            var be = level.getBlockEntity(target);
            if (be instanceof Container c && !c.isEmpty()) return Check.INVALID;
            if (be instanceof MachineEntity m && (m.amount>0 || m.energy>0 || !m.inputs.isEmpty() || !m.wires.isEmpty())) return Check.INVALID;
        }
        return unloaded ? Check.UNLOADED : Check.READY;
    }

    BlockPos dropAt(MachineEntity m) {
        var l=m.getLevel();
        var p=m.getBlockPos();
        for (Part part:parts) {
            if (part==parts[m.anchor] || part.name.equals("minecraft:air")) continue;
            var target=position(p,m.anchor,m.rotation,part);
            if (l.isLoaded(target) && l.isEmptyBlock(target)) return target;
        }
        for (var side:Direction.values()) {
            var target=p.relative(side);
            if (l.isLoaded(target) && l.isEmptyBlock(target)) return target;
        }
        return p;
    }

    void surround(MachineEntity m, boolean restore) {
        var level = m.getLevel();
        for (Part part : parts) {
            if (part == parts[m.anchor] || part.name.equals("minecraft:air")) continue;
            var target = position(m.getBlockPos(), m.anchor, m.rotation, part);
            if (!level.isLoaded(target)) continue;
            if (restore) {
                if (level.getBlockEntity(target) instanceof Shell.Entity shell && shell.belongsTo(m))
                    shell.restore();
            } else {
                var old = level.getBlockState(target);
                var be = level.getBlockEntity(target);
                var tag = be == null ? null : be.saveWithFullMetadata(level.registryAccess());
                level.setBlock(target, SHELL.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                if (level.getBlockEntity(target) instanceof Shell.Entity shell) {
                    shell.original = old;
                    shell.controller = m.getBlockPos();
                    shell.assemblyId = m.assemblyId;
                    shell.originalData = tag;
                    shell.setChanged();
                }
            }
        }
    }

    static boolean form(Level level, BlockPos pos, Direction face) {
        for (Assembly plan : TEMPLATES) {
            if (level.getBlockState(pos).getBlock() != BLOCKS.get(plan.trigger())) continue;
            for (int a=0; a<plan.parts.length; a++) {
                if (!plan.parts[a].name.equals(id(plan.trigger()).toString())) continue;
                for (int rot=0; rot<4; rot++) {
                    if (!plan.trigger().equals("rs_engineering") && rot!=face.get2DDataValue()) continue;
                    if (plan.check(level, pos, a, rot, false) != Check.READY) continue;
                    if (!level.isClientSide()) {
                        level.setBlockAndUpdate(pos, BLOCKS.get(plan.machine).defaultBlockState()
                                .setValue(BlockStateProperties.HORIZONTAL_FACING, face));
                        if (level.getBlockEntity(pos) instanceof MachineEntity entity) {
                            entity.anchor = a;
                            entity.rotation = rot;
                            do { entity.assemblyId=level.getRandom().nextLong(); } while (entity.assemblyId==0);
                            plan.surround(entity, false);
                            entity.sync();
                        }
                    }
                    return true;
                }
            }
        }
        return false;
    }
}
