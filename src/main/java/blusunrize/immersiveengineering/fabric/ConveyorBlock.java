package blusunrize.immersiveengineering.fabric;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.InsideBlockEffectApplier;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.shapes.*;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED;

final class ConveyorBlock extends Block {
    final String kind;
    private static final VoxelShape SHAPE = Block.box(0,0,0,16,2,16);
    private static final VoxelShape CONTACT = Block.box(0,0,0,16,4,16);

    ConveyorBlock(String kind, Properties properties) {
        super(properties);
        this.kind = kind;
        registerDefaultState(defaultBlockState().setValue(POWERED,false));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(HORIZONTAL_FACING,POWERED);
    }
    @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(HORIZONTAL_FACING, ctx.getHorizontalDirection())
                .setValue(POWERED,ctx.getLevel().hasNeighborSignal(ctx.getClickedPos()));
    }
    @Override protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        if (!old.is(this) && !level.isClientSide()) updateSignal(state,level,pos,level.hasNeighborSignal(pos));
    }
    @Override protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block,
                                              net.minecraft.world.level.redstone.Orientation orientation, boolean moved) {
        if (!level.isClientSide()) updateSignal(state,level,pos,level.hasNeighborSignal(pos));
    }
    private static void updateSignal(BlockState state, Level level, BlockPos pos, boolean powered) {
        if (state.getValue(POWERED)!=powered) level.setBlock(pos,state.setValue(POWERED,powered),Block.UPDATE_CLIENTS);
    }
    @Override protected VoxelShape getShape(BlockState state, BlockGetter world, BlockPos pos, CollisionContext ctx) {
        return SHAPE;
    }
    @Override public void stepOn(Level level, BlockPos pos, BlockState state, Entity entity) {
        if (!(entity instanceof ItemEntity)) convey(level,pos,state,entity);
    }
    // Dropped items do not emit step events. Detect contact just above the belt surface.
    @Override protected VoxelShape getEntityInsideCollisionShape(BlockState state, BlockGetter level, BlockPos pos, Entity entity) {
        return CONTACT;
    }
    @Override protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity,
                                          InsideBlockEffectApplier effects, boolean inside) {
        if (entity instanceof ItemEntity && !level.isClientSide() && entity.blockPosition().equals(pos))
            convey(level,pos,state,entity);
    }
    private void convey(Level level, BlockPos pos, BlockState state, Entity entity) {
        if (entity.isRemoved() || entity.isShiftKeyDown()) return;
        boolean powered=level.hasNeighborSignal(pos);
        // Belts loaded from older saves have no powered property until the first neighbor update.
        if (!level.isClientSide()) updateSignal(state,level,pos,powered);
        boolean lift=kind.equals("conveyor_vertical");
        Direction d = state.getValue(HORIZONTAL_FACING);
        if (!level.isClientSide() && entity instanceof ItemEntity drop) {
            // Renew only in transit. A drop that leaves the belt still ages normally.
            if (drop.getAge()>=4800) drop.setExtendedLifetime();
            Direction output = kind.equals("conveyor_dropper") ? Direction.DOWN : d;
            var target = pos.relative(output);
            if (lift) target=target.above();
            if (!level.isLoaded(target) || powered) {
                drop.setDeltaMovement(0,0,0);
                return;
            }
            var container = HopperBlockEntity.getContainerAt(level,target);
            if (container!=null) {
                var stack = drop.getItem();
                var remaining = HopperBlockEntity.addItem(null,container,stack.copy(),output.getOpposite());
                if (remaining.isEmpty()) { drop.discard(); return; }
                if (remaining.getCount()!=stack.getCount()) drop.setItem(remaining);
                drop.setDeltaMovement(0,0,0);
                return;
            }
            if (lift && level.getBlockState(target).getBlock() instanceof ConveyorBlock &&
                    level.isEmptyBlock(pos.above())) {
                drop.setPos(target.getX()+.5,target.getY()+.18,target.getZ()+.5);
                drop.setDeltaMovement(0,0,0);
                return;
            }
        } else if (powered) return;
        double y = lift ? .42 : entity.getDeltaMovement().y;
        if (kind.equals("conveyor_dropper") && level.isEmptyBlock(pos.below())) {
            entity.setPos(entity.getX(), pos.getY()-.32, entity.getZ());
            entity.setDeltaMovement(0, -.12, 0);
        } else {
            entity.setDeltaMovement(d.getStepX()*.16, y, d.getStepZ()*.16);
        }
    }
}
