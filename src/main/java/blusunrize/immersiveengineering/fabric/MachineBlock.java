package blusunrize.immersiveengineering.fabric;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.*;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.*;
import static blusunrize.immersiveengineering.fabric.ImmersiveEngineering.*;

final class MachineBlock extends Block implements EntityBlock {
    final String name;
    MachineBlock(String name, Properties properties) {
        super(properties);
        this.name = name;
        registerDefaultState(defaultBlockState().setValue(LIT, false));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(HORIZONTAL_FACING, LIT);
    }
    @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        if (structures.contains(name)) return null;
        return defaultBlockState().setValue(HORIZONTAL_FACING, ctx.getHorizontalDirection().getOpposite());
    }
    @Override protected ItemStack getCloneItemStack(LevelReader level, BlockPos p, BlockState state, boolean includeData) {
        if (level.getBlockEntity(p) instanceof MachineEntity m && m.plan!=null)
            return new ItemStack(item(m.plan.trigger()));
        return super.getCloneItemStack(level,p,state,includeData);
    }
    @Override protected VoxelShape getShape(BlockState state, BlockGetter world, BlockPos pos, CollisionContext ctx) {
        if (name.startsWith("connector_")) return Block.box(4,0,4,12,
                name.contains("_hv") ? 13 : name.contains("_mv") ? 9 : 8,12);
        if (name.equals("electric_lantern")) return Block.box(4,0,4,12,16,12);
        return Shapes.block();
    }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new MachineEntity(pos, state);
    }
    @Override protected RenderShape getRenderShape(BlockState state) {
        return structures.contains(name) || name.equals("cloche") || name.equals("windmill") || name.equals("watermill") ?
                RenderShape.INVISIBLE : RenderShape.MODEL;
    }
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide() || type != MACHINE || name.endsWith("crate")) return null;
        return (l, p, s, be) -> ((MachineEntity)be).tick();
    }
    @Override protected InteractionResult useItemOn(ItemStack stack, BlockState s, Level level, BlockPos pos,
                                                   Player player, InteractionHand hand, BlockHitResult hit) {
        return interact(level,pos,player,hand);
    }
    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        return interact(level,pos,player,null);
    }
    static InteractionResult interact(Level level, BlockPos pos, Player player, InteractionHand hand) {
        if (hand==InteractionHand.MAIN_HAND && player.getItemInHand(hand).isEmpty() &&
                !player.getItemInHand(InteractionHand.OFF_HAND).isEmpty()) hand=InteractionHand.OFF_HAND;
        if (hand!=null && player.getItemInHand(hand).getItem() instanceof EngineerTool) return InteractionResult.PASS;
        if (level.isClientSide()) return InteractionResult.SUCCESS;
        var machine=Grid.at(level,pos);
        if (machine==null) return InteractionResult.PASS;
        if (hand!=null && machine.transferBucket(player,hand)) return InteractionResult.SUCCESS;
        if (!(player instanceof ServerPlayer sp)) return InteractionResult.SUCCESS;
        var access=level.getBlockEntity(pos);
        if (access instanceof Shell.Entity) {
            sp.openMenu(new SimpleMenuProvider((id,inv,owner) -> machine.canOpen(owner) ?
                    new MachineMenu(id,inv,machine,access) : null,machine.getDisplayName()));
        } else if (machine.name.endsWith("crate") || machine.name.equals("workbench") ||
                machine.name.equals("cloche") || machine.plan!=null) sp.openMenu(machine);
        else sp.sendSystemMessage(machine.status(), true);
        return InteractionResult.SUCCESS;
    }
}
