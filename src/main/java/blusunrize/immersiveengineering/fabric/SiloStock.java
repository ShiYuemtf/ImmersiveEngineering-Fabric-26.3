package blusunrize.immersiveengineering.fabric;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.*;
import net.minecraft.world.level.Level;
import java.util.List;
import static blusunrize.immersiveengineering.fabric.ImmersiveEngineering.item;

/** Bound the number of entities spawned by a large silo, even for unstackable tools. */
final class SiloStock extends Item {
    SiloStock(Properties properties) { super(properties); }
    static ItemStack pack(ItemStack original, int count) {
        if (count<=0) return ItemStack.EMPTY;
        var pack=new ItemStack(item("silo_stock"));
        pack.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(List.of(original.copyWithCount(1))));
        CustomData.update(DataComponents.CUSTOM_DATA,pack,tag->tag.putInt("ie_stock",count));
        pack.set(DataComponents.ITEM_NAME,Component.translatable("item.immersiveengineering.silo_stock.filled",
                original.getHoverName(),count));
        return pack;
    }
    private record Contents(ItemStack kind,int count) {}
    private Contents contents(ItemStack stack) {
        if (stack.getItem()!=this || stack.getCount()!=1) return null;
        var kind=stack.getOrDefault(DataComponents.CONTAINER,ItemContainerContents.EMPTY).copyOne();
        int count=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getIntOr("ie_stock",0);
        if (kind.isEmpty() || kind.getItem()==this || count<=0 || count>41472) return null;
        return new Contents(kind,count);
    }
    boolean restore(MachineEntity m,Player player,InteractionHand hand) {
        var stock=contents(player.getItemInHand(hand));
        if (stock==null || !m.name.equals("silo") || !m.canPlaceItem(0,stock.kind)) return false;
        int space=41472-m.storedCount-m.getItem(18).getCount();
        for (int i=0;i<9;i++) space-=m.getItem(i).getCount();
        int moved=Math.min(space,stock.count);
        if (moved<=0) return false;
        m.stored=stock.kind;
        m.storedCount+=moved;
        m.setChanged();
        player.setItemInHand(hand,pack(stock.kind,stock.count-moved));
        return true;
    }
    @Override public InteractionResult use(Level level,Player player,InteractionHand hand) {
        if (level.isClientSide()) return InteractionResult.SUCCESS;
        var stock=contents(player.getItemInHand(hand));
        if (stock==null) return InteractionResult.FAIL;
        int take=Math.min(stock.count,stock.kind.getMaxStackSize());
        if (stock.count==take) player.setItemInHand(hand,stock.kind.copyWithCount(take));
        else {
            if (player.hasInfiniteMaterials() && player.getInventory().getFreeSlot()<0) return InteractionResult.FAIL;
            var received=stock.kind.copyWithCount(take);
            player.addItem(received);
            int moved=take-received.getCount();
            if (moved<=0) return InteractionResult.FAIL;
            player.setItemInHand(hand,pack(stock.kind,stock.count-moved));
        }
        return InteractionResult.SUCCESS;
    }
}
