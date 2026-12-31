package blusunrize.immersiveengineering.fabric;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;

final class EngineerTool extends Item {
    final String name;
    EngineerTool(String name, Properties props) { super(props); this.name=name; }
    @Override public ItemStackTemplate getCraftingRemainder(ItemStack stack) {
        if (!stack.isDamageableItem() || stack.nextDamageWillBreak()) return null;
        var copy = stack.copyWithCount(1);
        copy.setDamageValue(stack.getDamageValue()+1);
        return ItemStackTemplate.fromNonEmptyStack(copy);
    }
    @Override public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (name.equals("manual")) return InteractionResult.SUCCESS;
        if (name.startsWith("wirecoil_") && player.isShiftKeyDown()) {
            clearEndpoint(player.getItemInHand(hand));
            return InteractionResult.SUCCESS;
        }
        return InteractionResult.PASS;
    }
    private static void clearEndpoint(ItemStack stack) {
        CustomData.update(DataComponents.CUSTOM_DATA,stack,tag -> {
            tag.remove("ie_end");
            tag.remove("ie_dim");
        });
    }
    @Override public InteractionResult useOn(UseOnContext ctx) {
        var level = ctx.getLevel();
        var pos = ctx.getClickedPos();
        var state = level.getBlockState(pos);
        var stack = ctx.getItemInHand();
        var m = Grid.at(level,pos);
        if (name.equals("survey_tools")) {
            if (ctx.getPlayer() instanceof ServerPlayer sp && level instanceof net.minecraft.server.level.ServerLevel server)
                sp.sendSystemMessage(Minerals.at(server,m==null ? pos : m.getBlockPos()).info(),true);
            return InteractionResult.SUCCESS;
        }
        if (name.equals("hammer") && m!=null && m.name.endsWith("workbench")) {
            if (ctx.getPlayer() instanceof ServerPlayer sp) {
                m.selection++;
                m.setChanged();
                sp.sendSystemMessage(m.status(),true);
            }
            return InteractionResult.SUCCESS;
        }
        if (name.equals("hammer") && Assembly.form(level, pos, ctx.getHorizontalDirection().getOpposite()))
            return InteractionResult.SUCCESS;
        if ((name.equals("hammer") || name.equals("screwdriver")) &&
                (state.getBlock() instanceof MachineBlock || state.getBlock() instanceof ConveyorBlock)) {
            if (!level.isClientSide()) level.setBlockAndUpdate(pos,
                    state.setValue(HORIZONTAL_FACING,state.getValue(HORIZONTAL_FACING).getClockWise()));
            return InteractionResult.SUCCESS;
        }
        if (m == null) return InteractionResult.PASS;
        if (!(ctx.getPlayer() instanceof ServerPlayer player)) return InteractionResult.SUCCESS;
        if (name.equals("wirecutter") && !m.wires.isEmpty()) {
            Grid.disconnect(m);
            stack.hurtAndBreak(1, player, ctx.getHand());
        } else if (name.startsWith("wirecoil_") && m.name.startsWith("connector_")) {
            var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
            String dim = level.dimension().identifier().toString();
            if (!tag.getStringOr("ie_dim", "").equals(dim)) {
                tag.putString("ie_dim", dim);
                tag.putLong("ie_end", pos.asLong());
                stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
                player.sendSystemMessage(Component.literal("起点: "+pos.toShortString()), true);
            } else {
                var other = Grid.at(level, BlockPos.of(tag.getLongOr("ie_end",0)));
                clearEndpoint(stack);
                if (Grid.connect(m, other, name)) {
                    if (!player.isCreative()) stack.shrink(1);
                    player.sendSystemMessage(Component.literal("导线已连接"), true);
                } else player.sendSystemMessage(Component.literal("无法连接：请检查电压等级、距离和接线器空位"), true);
            }
        } else player.sendSystemMessage(m.status(), true);
        return InteractionResult.SUCCESS;
    }
}
