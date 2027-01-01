package blusunrize.immersiveengineering.fabric;

import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import static blusunrize.immersiveengineering.fabric.ImmersiveEngineering.*;

final class MachineMenu extends AbstractContainerMenu {
    final Container machine;
    final ContainerData values;
    private final BlockEntity access;
    private final net.minecraft.world.level.Level level;
    private static final java.util.List<String> DEVICES = BLOCKS.entrySet().stream()
            .filter(e -> e.getValue() instanceof MachineBlock).map(java.util.Map.Entry::getKey).sorted().toList();

    MachineMenu(int id, Inventory player) {
        this(id,player,new SimpleContainer(27),new SimpleContainerData(9),null);
    }
    MachineMenu(int id, Inventory player, MachineEntity m) {
        this(id,player,m,m);
    }
    MachineMenu(int id, Inventory player, MachineEntity m, BlockEntity access) {
        this(id, player, m, new ContainerData() {
            final int device = DEVICES.indexOf(m.name)+1;
            @Override public int getCount() { return 9; }
            @Override public void set(int i, int value) {}
            @Override public int get(int i) {
                return switch (i) {
                    // The container protocol transmits signed shorts.
                    case 0 -> m.energy & 0xffff;
                    case 1 -> m.energy >>> 16;
                    case 2 -> m.amount & 65535;
                    case 3 -> m.name.equals("excavator") ? m.progress*100/45 : m.cycleTicks<=0 ? 0 :
                            Math.clamp(100L*m.progress/m.cycleTicks,0,100);
                    case 4 -> m.inputs.values().stream().mapToInt(Integer::intValue).sum();
                    case 5 -> m.selectedPlan() == null ? -1 : m.selectedPlan().index();
                    case 6 -> m.amount >>> 16;
                    case 7 -> device;
                    case 8 -> (m.storedCount + m.getItem(18).getCount()) & 65535;
                    default -> 0;
                };
            }
        },access);
    }
    String device() {
        int idx = values.get(7)-1;
        return idx>=0 && idx<DEVICES.size() ? DEVICES.get(idx) : "";
    }
    boolean enabled(int slot) {
        String name=device();
        var recipes=MachineRecipe.recipes(name,level);
        if (slot>=12) return true;
        if (slot==9) return name.endsWith("blast_furnace") || name.equals("alloy_smelter");
        if (slot==10) return name.endsWith("workbench") || recipes.stream().anyMatch(r->r.mold()!=null);
        if (slot==11) return name.equals("tank") || name.equals("diesel_generator") || recipes.stream().anyMatch(r->r.amount()>0);
        if (name.equals("cloche")) return slot==0;
        return name.equals("silo") || name.equals("assembler") || recipes.stream().anyMatch(r->r.inputs().length>0);
    }
    private void input(int i, int x, int y) {
        addSlot(new Slot(machine,i,x,y) {
            @Override public boolean mayPlace(ItemStack stack) {
                return MachineEntity.accepts(device(),machine,i,stack,level);
            }
        });
    }
    private MachineMenu(int id, Inventory player, Container machine, ContainerData values, BlockEntity access) {
        super(MENU,id);
        this.machine = machine;
        this.level = player.player.level();
        this.values = values;
        this.access = access;
        for (int col=0;col<9;col++) input(col,14+18*(col%3),32+18*(col/3));
        for (int col=0;col<3;col++) input(9+col,86+30*col,32);
        for (int col=0;col<9;col++) addSlot(new Slot(machine,18+col,14+18*col,98) {
            @Override public boolean mayPlace(ItemStack item) { return false; }
        });
        addStandardInventorySlots(player,14,132);
        addDataSlots(values);
    }
    @Override public boolean stillValid(Player player) {
        if (access==null) return true;
        return !access.isRemoved() && access.getLevel()==player.level() &&
                Grid.at(player.level(),access.getBlockPos())==machine && Container.stillValidBlockEntity(access,player);
    }
    @Override public ItemStack quickMoveStack(Player player, int index) {
        var slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        var stack = slot.getItem();
        var result = stack.copy();
        if (index<21) {
            if (!moveItemStackTo(stack,21,slots.size(),true)) return ItemStack.EMPTY;
        } else {
            int target=9;
            while (target<12 && !slots.get(target).mayPlace(stack)) target++;
            if (target<12) {
                if (!moveItemStackTo(stack,target,target+1,false)) return ItemStack.EMPTY;
            } else if (!slots.get(0).mayPlace(stack) || !moveItemStackTo(stack,0,device().equals("cloche") ? 1 : 9,false))
                return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        slot.onTake(player,stack);
        return result;
    }
}
