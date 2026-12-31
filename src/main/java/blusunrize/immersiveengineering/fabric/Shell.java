package blusunrize.immersiveengineering.fabric;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import java.util.List;

/** Each assembled position owns exactly one original block, even across chunk boundaries. */
final class Shell extends Block implements EntityBlock, WorldlyContainerHolder {
    Shell(Properties props) { super(props); }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new Entity(pos,state); }
    @Override public WorldlyContainer getContainer(BlockState state, LevelAccessor level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof Entity part ? part.machine() : null;
    }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.INVISIBLE; }
    @Override protected ItemStack getCloneItemStack(net.minecraft.world.level.LevelReader level, BlockPos p,
                                                    BlockState state, boolean includeData) {
        return level.getBlockEntity(p) instanceof Entity part && !part.original.is(this) ?
                part.original.getCloneItemStack(level,p,false) : ItemStack.EMPTY;
    }
    @Override protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        if (params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof Entity part && !part.original.is(this))
            return part.original.getDrops(params);
        return List.of();
    }
    @Override protected InteractionResult useItemOn(ItemStack stack, BlockState s, Level l, BlockPos pos,
                                                   Player player, InteractionHand hand, BlockHitResult hit) {
        return MachineBlock.interact(l,pos,player,hand);
    }
    @Override protected InteractionResult useWithoutItem(BlockState s, Level l, BlockPos pos, Player player, BlockHitResult hit) {
        return MachineBlock.interact(l,pos,player,null);
    }
    @Override protected void onPlace(BlockState s, Level l, BlockPos p, BlockState old, boolean moved) {
        if (!l.isClientSide()) l.scheduleTick(p, this, 80);
    }
    @Override protected void tick(BlockState state, ServerLevel l, BlockPos p, RandomSource random) {
        if (!(l.getBlockEntity(p) instanceof Entity part)) return;
        if (l.isLoaded(part.controller) && part.machine()==null) part.restore();
        else l.scheduleTick(p, this, 80);
    }
    static final class Entity extends BlockEntity {
        BlockState original = Blocks.AIR.defaultBlockState();
        BlockPos controller = BlockPos.ZERO;
        long assemblyId;
        CompoundTag originalData;
        private int partIndex=-1;
        Entity(BlockPos p, BlockState s) { super(ImmersiveEngineering.SHELL_TYPE, p, s); }
        @Override public void preRemoveSideEffects(BlockPos pos, BlockState state) {
            // Invalidate the cached structure check before the next processing tick.
            // A chunk unload alone must not dismantle a working machine.
            if (level!=null && !level.isClientSide()) {
                var owner=machine();
                if (owner!=null) owner.recheckStructure();
            }
            super.preRemoveSideEffects(pos,state);
        }
        boolean belongsTo(MachineEntity m) {
            return m.assemblyId==assemblyId && controller.equals(m.getBlockPos());
        }
        MachineEntity machine() {
            if (!level.isLoaded(controller) || !(level.getBlockEntity(controller) instanceof MachineEntity m)
                    || !belongsTo(m) || m.plan == null || m.anchor < 0 || m.anchor >= m.plan.parts().length) return null;
            if (partIndex>=0 && partIndex<m.plan.parts().length && matches(m,m.plan.parts()[partIndex])) return m;
            for (int i=0;i<m.plan.parts().length;i++) {
                if (matches(m,m.plan.parts()[i])) { partIndex=i; return m; }
            }
            return null;
        }
        private boolean matches(MachineEntity m, Assembly.Part part) {
            return !part.name().equals("minecraft:air") &&
                    m.plan.position(controller,m.anchor,m.rotation,part).equals(worldPosition) &&
                    (level.isClientSide() || net.minecraft.core.registries.BuiltInRegistries.BLOCK
                            .getKey(original.getBlock()).toString().equals(part.name()));
        }
        @Override public net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket getUpdatePacket() {
            return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
        }
        @Override public CompoundTag getUpdateTag(net.minecraft.core.HolderLookup.Provider lookup) {
            var tag=new CompoundTag();
            tag.putLong("controller",controller.asLong());
            tag.putLong("assemblyId",assemblyId);
            tag.putString("material",net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(original.getBlock()).toString());
            return tag;
        }
        void restore() {
            // Ordinary shape notifications may synchronously load the adjacent chunk.
            // At a cold boundary we already know the exact saved shape of this block.
            int flags=Block.UPDATE_ALL;
            for (var side:net.minecraft.core.Direction.Plane.HORIZONTAL) {
                if (!level.isLoaded(worldPosition.relative(side))) {
                    flags=Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
                    break;
                }
            }
            level.setBlock(worldPosition, original, flags);
            if (originalData!=null && original.hasBlockEntity()) {
                var restored = BlockEntity.loadStatic(worldPosition, original, originalData, level.registryAccess());
                if (restored!=null) level.setBlockEntity(restored);
            }
        }
        @Override protected void saveAdditional(ValueOutput out) {
            super.saveAdditional(out);
            out.store("original", BlockState.CODEC, original);
            out.putLong("controller",controller.asLong());
            out.putLong("assemblyId",assemblyId);
            if (originalData!=null) out.store("data",CompoundTag.CODEC,originalData);
        }
        @Override protected void loadAdditional(ValueInput in) {
            super.loadAdditional(in);
            original = in.read("original", BlockState.CODEC).orElse(Blocks.AIR.defaultBlockState());
            var material=net.minecraft.resources.Identifier.tryParse(in.getStringOr("material",""));
            if (material!=null && original.isAir()) original=net.minecraft.core.registries.BuiltInRegistries.BLOCK
                    .getOptional(material).orElse(Blocks.AIR).defaultBlockState();
            if (original.is(ImmersiveEngineering.SHELL)) original=Blocks.AIR.defaultBlockState();
            originalData = in.read("data",CompoundTag.CODEC).orElse(null);
            controller = BlockPos.of(in.getLongOr("controller",0));
            assemblyId = in.getLongOr("assemblyId",0);
            partIndex=-1;
        }
    }
}
