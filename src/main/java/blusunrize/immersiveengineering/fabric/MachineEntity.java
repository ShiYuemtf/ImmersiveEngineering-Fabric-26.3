package blusunrize.immersiveengineering.fabric;

import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.tags.FluidTags;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.*;
import java.util.*;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT;
import static blusunrize.immersiveengineering.fabric.ImmersiveEngineering.*;

final class MachineEntity extends BaseContainerBlockEntity implements WorldlyContainer {
    static final int TANK = 12000;
    static final int ENERGY_CAPACITY = 100000;
    private static final int[] TOP = {0,1,2,3,4,5,6,7,8};
    private static final int[] SIDE = {9,10,11,0,1,2,3,4,5,6,7,8};
    private static final int[] BOTTOM = {18,19,20,21,22,23,24,25,26};
    private static final int[] ALL = java.util.stream.IntStream.range(0,27).toArray();
    final String name;
    final Assembly plan;
    final MachineMotion motion;
    private boolean paused;
    private boolean invalidStructure;
    private BlockPos dismantleDrop;
    long assemblyId; // Zero is reserved for paired legacy controllers and shells.
    private long nextCheck;
    private BlockPos[] remoteChunks;
    void recheckStructure() { nextCheck=0; }
    private boolean missingChunks() {
        // A controller can tick at a simulation boundary while a remote shell is unloaded.
        if (remoteChunks==null) {
            var chunks=new HashMap<Long,BlockPos>();
            for (var part:plan.parts()) {
                if (part.name().equals("minecraft:air")) continue;
                var pos=plan.position(worldPosition,anchor,rotation,part);
                if (pos.getX()>>4==worldPosition.getX()>>4 && pos.getZ()>>4==worldPosition.getZ()>>4) continue;
                chunks.putIfAbsent(new BlockPos(pos.getX()>>4,0,pos.getZ()>>4).asLong(),pos);
            }
            remoteChunks=chunks.values().toArray(BlockPos[]::new);
        }
        for (var pos:remoteChunks) if (!level.isLoaded(pos)) return true;
        return false;
    }
    int anchor = -1, rotation, energy, progress, fuel, amount, recipe = -1;
    String externalRecipe;
    String fluid = "";
    final Map<BlockPos, String> wires;
    private Map<BlockPos, String> linkSnapshot;
    Map<BlockPos, String> renderLinks() {
        if (wires.isEmpty()) return Map.of();
        if (linkSnapshot==null) linkSnapshot=Map.copyOf(wires);
        return linkSnapshot;
    }
    private static final Map<String,Integer> NO_INPUTS = Collections.emptyMap();
    Map<String,Integer> inputs = NO_INPUTS;
    private Map<String,Integer> fluidInputs() {
        if (inputs==NO_INPUTS) inputs=new LinkedHashMap<>();
        return inputs;
    }
    int selection, batch, cycleTicks;
    private Grid.Throughput throughput;
    Grid.Throughput throughput(long time) {
        if (throughput==null) throughput=new Grid.Throughput();
        return throughput.at(time);
    }
    ItemStack stored = ItemStack.EMPTY;
    int storedCount;
    Minerals.Deposit deposit;
    ItemStack pendingOre;
    static final List<String> FLUIDS = List.of("creosote", "biodiesel", "ethanol", "plantoil",
            "acetaldehyde", "phenolic_resin", "redstone_acid", "concrete", "water");
    Processing selectedPlan() {
        if (getItem(10).getItem()!=item("blueprint")) return null;
        String type = getItem(10).getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                .copyTag().getStringOr("ie_blueprint","");
        var plans = Processing.BLUEPRINTS.getOrDefault(type,List.of());
        return plans.isEmpty() ? null : plans.get(Math.floorMod(selection, plans.size()));
    }
    private NonNullList<ItemStack> slots;

    MachineEntity(BlockPos pos, BlockState state) {
        super(MACHINE, pos, state);
        name = ((MachineBlock)state.getBlock()).name;
        motion = MachineMotion.forDevice(name);
        plan = Assembly.BY_NAME.get(name);
        wires = name.startsWith("connector_") ? new LinkedHashMap<>() : Collections.emptyMap();
    }
    @Override protected Component getDefaultName() { return Component.translatable("block."+MODID+"."+name); }
    @Override public int getContainerSize() { return 27; }
    @Override public boolean isEmpty() { return slots==null || super.isEmpty(); }
    @Override public ItemStack getItem(int slot) {
        if (slots!=null) return slots.get(slot);
        Objects.checkIndex(slot,getContainerSize());
        return ItemStack.EMPTY;
    }
    @Override protected NonNullList<ItemStack> getItems() {
        if (slots==null) slots=NonNullList.withSize(getContainerSize(),ItemStack.EMPTY);
        return slots;
    }
    @Override protected void setItems(NonNullList<ItemStack> value) { slots = value; }
    @Override protected AbstractContainerMenu createMenu(int id, Inventory inventory) {
        return name.endsWith("crate") ? ChestMenu.threeRows(id, inventory, this) : new MachineMenu(id,inventory,this);
    }
    @Override public boolean canPlaceItem(int slot, ItemStack stack) {
        if (name.endsWith("crate")) return true;
        return accepts(name, this, slot, stack, level);
    }
    static boolean accepts(String name, Container inventory, int slot, ItemStack stack, net.minecraft.world.level.Level world) {
        if (stack.isEmpty() || slot<0 || slot>=12) return false;
        if (name.equals("assembler")) return slot<9;
        if (name.equals("silo")) {
            if (slot>=9 || stack.getItem() instanceof SiloStock) return false;
            if (inventory instanceof MachineEntity m && m.storedCount>0 &&
                    !ItemStack.isSameItemSameComponents(stack,m.stored)) return false;
            for (int i : TOP) {
                var existing = inventory.getItem(i);
                if (!existing.isEmpty() && !ItemStack.isSameItemSameComponents(stack,existing)) return false;
            }
            var output = inventory.getItem(18);
            return output.isEmpty() || ItemStack.isSameItemSameComponents(stack,output);
        }
        var recipes = MachineRecipe.recipes(name,world);
        return switch (slot) {
            case 9 -> (name.endsWith("blast_furnace") || name.equals("alloy_smelter")) && fuelTime(name,stack.getItem())>0;
            case 10 -> (name.endsWith("workbench") && stack.getItem()==item("blueprint")) ||
                    recipes.stream().anyMatch(r -> r.mold()!=null && new Processing.Part(r.mold(),1,null).accepts(stack));
            case 11 -> stack.getItem()==Items.BUCKET && (name.equals("tank") || name.equals("diesel_generator") ||
                    recipes.stream().anyMatch(r -> r.amount()>0));
            default -> name.equals("cloche") ? slot==0 && recipes.stream()
                    .anyMatch(r -> new Processing.Part(r.plant(),1,null).accepts(stack)) :
                    recipes.stream().anyMatch(r -> r.acceptsInput(stack));
        };
    }
    @Override public boolean canTakeItem(Container other, int slot, ItemStack stack) {
        return name.endsWith("crate") || slot>=18;
    }
    @Override public int[] getSlotsForFace(Direction dir) {
        if (name.endsWith("crate")) return ALL;
        return dir==Direction.UP ? TOP : dir==Direction.DOWN ? BOTTOM : SIDE;
    }
    @Override public boolean canPlaceItemThroughFace(int slot, ItemStack stack, Direction dir) {
        return canPlaceItem(slot,stack);
    }
    @Override public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction dir) {
        return name.endsWith("crate") || slot>=18;
    }
    ItemStack[] outputs() {
        var out=new ItemStack[9];
        for (int i=0;i<9;i++) out[i]=getItem(i+18);
        return out;
    }
    void commit(ItemStack[] out) {
        var items=getItems();
        for (int i=0; i<9; i++) items.set(i+18, out[i]);
        setChanged();
    }
    Component status() {
        if (name.equals("excavator") && level instanceof net.minecraft.server.level.ServerLevel server)
            return Minerals.at(server,worldPosition).info().copy().append(" | "+energy+" IF");
        if (name.equals("silo") && (storedCount>0 || !getItem(18).isEmpty())) {
            ItemStack kind=storedCount>0 ? stored : getItem(18);
            return getDefaultName().copy().append(" | ").append(kind.getHoverName()).append(" ×"+(storedCount+getItem(18).getCount()));
        }
        if (name.endsWith("workbench") && selectedPlan()!=null)
            return getDefaultName().copy().append(" → ").append(selectedPlan().results()[0].stack(1).getHoverName());
        return getDefaultName().copy().append(" | "+energy+" IF | "+amount+" mB "+fluid.replace(MODID+":", "")
                + (plan == null && !name.equals("cloche") ? "" : " | "+progress+" t") + (inputs.isEmpty() ? "" : " | "+inputs));
    }
    int capacity() { return name.equals("tank") ? 512000 : TANK; }
    static Item bucketItem(String id) {
        if ("minecraft:water".equals(id)) return Items.WATER_BUCKET;
        if (id==null || !id.startsWith(MODID+":")) return null;
        String path=id.substring(MODID.length()+1);
        return FLUIDS.contains(path) ? ITEMS.get(path+"_bucket") : null;
    }
    boolean canFill(String id, int count) {
        return bucketItem(id)!=null && (amount == 0 || id.equals(fluid)) && count > 0 && count <= capacity()-amount;
    }
    void fill(String id, int count) {
        fluid = id;
        amount += count;
        if (amount == 0) fluid = "";
        setChanged();
    }
    ItemStack bucket() {
        Item bucket = bucketItem(fluid);
        return amount < 1000 || bucket==null ? ItemStack.EMPTY : new ItemStack(bucket);
    }
    int spaceFor(String id) {
        if (bucketItem(id)==null) return 0;
        if (name.equals("fluid_pipe") || name.equals("wooden_barrel") || name.equals("diesel_generator") || name.equals("tank")) {
            if (name.equals("diesel_generator") && !id.endsWith(":biodiesel") && !id.endsWith(":creosote")) return 0;
            return amount==0 || id.equals(fluid) ? capacity()-amount : 0;
        }
        for (Processing r : Processing.MACHINES.getOrDefault(name,List.of())) {
            for (var liquid : r.liquids()) if (liquid.id().equals(id)) return TANK-inputs.getOrDefault(id,0);
        }
        return 0;
    }
    boolean receive(String id, int count) {
        if (count<=0 || count>spaceFor(id)) return false;
        if (Processing.MACHINES.containsKey(name)) {
            fluidInputs().merge(id,count,Integer::sum);
            setChanged();
        } else fill(id,count);
        return true;
    }
    // A dismantled tank can contain fractions of a bucket. Salvage carries only the
    // liquid and is consumed on use: it never grants a free reusable container.
    static ItemStack salvage(String id, int count) {
        if (count<=0 || bucketItem(id)==null) return ItemStack.EMPTY;
        var result=new ItemStack(item("recovered_fluid"));
        CustomData.update(DataComponents.CUSTOM_DATA,result,tag -> {
            tag.putString("ie_fluid",id);
            tag.putInt("ie_mb",count);
        });
        var label=Component.translatable(id.equals("minecraft:water") ? "block.minecraft.water" :
                "fluid_type."+id.replace(':','.'));
        result.set(DataComponents.ITEM_NAME,Component.translatable("item.immersiveengineering.recovered_fluid.filled",label,count));
        return result;
    }
    boolean transferBucket(Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide()) return false;
        if (stack.getItem() instanceof SiloStock stock && name.equals("silo"))
            return stock.restore(this,player,hand);
        if (stack.getItem()==item("recovered_fluid")) {
            var data=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
            var id=data.getStringOr("ie_fluid","");
            int count=data.getIntOr("ie_mb",0);
            int moved=Math.min(count,spaceFor(id));
            if (count>512000 || !receive(id,moved)) return false;
            player.setItemInHand(hand,salvage(id,count-moved));
            return true;
        }
        if (stack.getItem() == Items.BUCKET && !bucket().isEmpty()) {
            player.setItemInHand(hand, ItemUtils.createFilledResult(stack, player, bucket()));
            fill(fluid, -1000);
            return true;
        }
        for (String path : FLUIDS) {
            boolean water = path.equals("water");
            String id = water ? "minecraft:water" : MODID+":"+path;
            if (stack.getItem() != (water ? Items.WATER_BUCKET : item(path+"_bucket"))) continue;
            if (!receive(id,1000)) return false;
            if (!player.hasInfiniteMaterials())
                player.setItemInHand(hand,ItemUtils.createFilledResult(stack,player,new ItemStack(Items.BUCKET)));
            return true;
        }
        return false;
    }
    static int fuelTime(String name, Item it) {
        if (name.equals("alloy_smelter")) {
            if (it==Items.COAL || it==Items.CHARCOAL) return 1600;
            if (it==Items.COAL_BLOCK) return 16000;
            if (it==item("coal_coke")) return 3200;
        }
        return it==item("coal_coke") ? 1200 : it==item("coke") ? 12000 : it==Items.CHARCOAL ? 300 : 0;
    }
    boolean burnFuel() {
        if (fuel <= 0) {
            ItemStack stack = getItem(9);
            int duration = fuelTime(name,stack.getItem());
            if (duration <= 0) return false;
            fuel = Math.max(1, (int)Math.round(duration*CONFIG.speed));
            stack.shrink(1);
        }
        fuel--;
        return true;
    }
    void storeItems() {
        for (int i=0;i<9;i++) {
            var stack = getItem(i);
            int space=41472-storedCount-getItem(18).getCount();
            if (stack.isEmpty() || space<=0) continue;
            if (!getItem(18).isEmpty() && !ItemStack.isSameItemSameComponents(stack,getItem(18))) continue;
            if (storedCount==0) stored = stack.copyWithCount(1);
            if (!ItemStack.isSameItemSameComponents(stack,stored)) continue;
            int moved = Math.min(stack.getCount(),space);
            stack.shrink(moved);
            storedCount+=moved;
            setChanged();
        }
        if (storedCount>0 && getItem(18).isEmpty()) {
            int moved = Math.min(storedCount,stored.getMaxStackSize());
            setItem(18,stored.copyWithCount(moved));
            storedCount-=moved;
            if (storedCount==0) stored=ItemStack.EMPTY;
            setChanged();
        }
    }
    void tick() {
        boolean active = false;
        if (name.equals("windmill")) active=level.canSeeSky(worldPosition.above());
        if (name.equals("watermill")) active=Grid.waterAtWheel(level,worldPosition);
        if (name.equals("cloche") && !level.hasNeighborSignal(worldPosition)) active=Processing.tick(this);
        if (name.equals("workbench")) {
            if (!level.hasNeighborSignal(worldPosition)) Processing.tick(this);
            return;
        }
        if (name.equals("fluid_pump") && energy>=250 && canFill("minecraft:water",1000)
                && level.getFluidState(worldPosition.below()).is(FluidTags.WATER)) {
            energy-=250;
            fill("minecraft:water",1000);
        }
        if (plan != null) {
            if (invalidStructure) {
                level.setBlockAndUpdate(worldPosition, BLOCKS.get(plan.trigger()).defaultBlockState());
                return;
            }
            if (anchor < 0 || anchor >= plan.parts().length) return;
            if (level.getGameTime()>=nextCheck || paused!=missingChunks()) {
                nextCheck=level.getGameTime()+20;
                var check = plan.check(level, worldPosition, anchor, rotation,true);
                paused = check == Assembly.Check.UNLOADED;
                if (check == Assembly.Check.INVALID) {
                    dismantleDrop=plan.dropAt(this);
                    level.setBlockAndUpdate(worldPosition, BLOCKS.get(plan.trigger()).defaultBlockState());
                    return;
                }
            }
            if (paused) {
                finishTick(false);
                return;
            }
            if (!level.hasNeighborSignal(worldPosition)) {
                if (name.equals("diesel_generator")) {
                    boolean space=energy<=ENERGY_CAPACITY-4096;
                    if (space && fuel == 0 && amount >= 1000 && (fluid.endsWith(":biodiesel") || fluid.endsWith(":creosote"))) {
                        fuel = fluid.endsWith(":creosote") ? 20 : 250;
                        fill(fluid, -1000);
                    }
                    if (fuel>0 && space) { fuel--; energy+=4096; setChanged(); active=true; }
                } else if (name.equals("silo")) storeItems();
                else if (name.equals("excavator")) active=Minerals.mine(this);
                else if (name.equals("assembler")) active=Processing.assemble(this);
                else if (!name.equals("tank")) active = Processing.tick(this);
            }
            if (getItem(11).getItem()==Items.BUCKET && !bucket().isEmpty()) {
                var out = outputs();
                if (Processing.insert(out, bucket())) {
                    getItem(11).shrink(1);
                    fill(fluid, -1000);
                    commit(out);
                }
            }
        }
        Grid.tick(this);
        if (name.equals("electric_lantern") && energy>0) { active=true; energy--; setChanged(); }
        finishTick(active);
    }
    private void finishTick(boolean active) {
        boolean refresh = motion!=null && motion.advance(this,active);
        if (getBlockState().getValue(LIT) != active)
            level.setBlockAndUpdate(worldPosition, getBlockState().setValue(LIT, active));
        else if (refresh)
            level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),Block.UPDATE_CLIENTS);
    }
    void sync() {
        linkSnapshot=null;
        setChanged();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
    }
    @Override public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        BlockPos drop=dismantleDrop!=null ? dismantleDrop : pos;
        if (level != null && !level.isClientSide()) {
            Grid.disconnect(this);
            if (plan != null && anchor >= 0 && anchor < plan.parts().length) plan.surround(this,true);
            Map<String,Integer> recovered=new LinkedHashMap<>(inputs);
            if (amount>0) recovered.merge(fluid,amount,Integer::sum);
            recovered.forEach((id,count) -> Block.popResource(level,drop,salvage(id,count)));
            inputs.clear();
            amount=0;
            fluid="";
            if (!stored.isEmpty() && storedCount>stored.getMaxStackSize()*16) {
                Block.popResource(level,drop,SiloStock.pack(stored,storedCount));
                storedCount=0;
            }
            while (!stored.isEmpty() && storedCount>0) {
                int n = Math.min(storedCount,stored.getMaxStackSize());
                Block.popResource(level,drop,stored.copyWithCount(n));
                storedCount-=n;
            }
        }
        super.preRemoveSideEffects(drop, state);
    }
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider lookup) {
        var tag = new CompoundTag();
        tag.putInt("anchor",anchor);
        tag.putLong("assemblyId",assemblyId);
        tag.putInt("rotation",rotation);
        if (motion!=null && level!=null) motion.writeSnapshot(tag,this);
        int i = 0;
        for (var entry : wires.entrySet()) {
            tag.putLong("end"+i, entry.getKey().asLong());
            tag.putString("coil"+i++, entry.getValue());
        }
        tag.putInt("links", i);
        return tag;
    }
    @Override protected void saveAdditional(ValueOutput out) {
        super.saveAdditional(out);
        if (slots!=null) ContainerHelper.saveAllItems(out, slots);
        out.putInt("anchor", anchor);
        if (plan!=null && anchor>=0 && anchor<plan.parts().length) out.putLong("anchorKey",plan.anchorKey(anchor));
        out.putLong("assemblyId",assemblyId);
        out.putInt("rotation", rotation);
        out.putInt("energy", energy);
        out.putInt("fuel", fuel);
        out.putInt("progress", progress);
        if (motion!=null) motion.save(out);
        out.putInt("recipe", recipe);
        if (recipe>=0 && recipe<Processing.RECIPES.length) out.putString("recipeKey",Processing.RECIPES[recipe].key());
        else if (externalRecipe!=null) out.putString("recipeKey",externalRecipe);
        out.putInt("batch",batch);
        if (progress>0 && cycleTicks>0) out.putInt("cycleTicks",cycleTicks);
        out.putInt("amount", amount);
        out.putString("fluid", fluid);
        out.putInt("selection",selection);
        if (name.endsWith("workbench") && selectedPlan()!=null) out.putString("selectionKey",selectedPlan().key());
        if (pendingOre!=null) out.store("pendingOre",ItemStack.CODEC,pendingOre);
        if (!stored.isEmpty()) {
            out.store("stored",ItemStack.CODEC,stored);
            out.putInt("storedCount",storedCount);
        }
        inputs.forEach((id,count) -> out.putInt("in_"+id, count));
        int i=0;
        for (var entry : wires.entrySet()) {
            out.putLong("end"+i, entry.getKey().asLong());
            out.putString("coil"+i++, entry.getValue());
        }
        out.putInt("links", i);
    }
    @Override protected void loadAdditional(ValueInput in) {
        super.loadAdditional(in);
        if (slots!=null) slots.clear();
        if (!in.childrenListOrEmpty("Items").isEmpty()) ContainerHelper.loadAllItems(in,getItems());
        anchor = in.getIntOr("anchor", -1);
        assemblyId = in.getLongOr("assemblyId",0);
        if (plan!=null && in.getLong("anchorKey").isPresent()) anchor=plan.anchorIndex(in.getLongOr("anchorKey",-1));
        invalidStructure=plan!=null && (anchor<0 || anchor>=plan.parts().length ||
                !plan.parts()[anchor].name().equals(id(plan.trigger()).toString()));
        rotation = in.getIntOr("rotation", 0) & 3;
        if (motion!=null && in.getLong("motionTime").isPresent()) {
            // An animation packet contains neither inventory nor a recipe to validate.
            motion.readSnapshot(in);
            return;
        }
        paused = plan != null;
        remoteChunks=null;
        nextCheck=0;
        // Retain legitimate excess IF after a configuration change; the grid only drains it.
        int limit=CONFIG.wires.containsKey(name.replace("capacitor_","")) ? 1_000_000_000 : Grid.capacity(this);
        energy = Math.clamp(in.getIntOr("energy", 0),0,limit);
        fuel = Math.max(0,in.getIntOr("fuel", 0));
        progress = Math.max(0,in.getIntOr("progress", 0));
        recipe = in.getIntOr("recipe", -1);
        String key=in.getStringOr("recipeKey","");
        if (!key.isEmpty()) recipe=Processing.BY_KEY.getOrDefault(key,-1);
        // A block entity may not have a level during load. Resolve data-pack keys on the first processing tick.
        externalRecipe=key.contains(":") && MachineRecipe.supports(name) ? key : null;
        if (externalRecipe==null && (recipe<0 || recipe>=Processing.RECIPES.length || !Processing.forDevice(name).contains(Processing.RECIPES[recipe]))) {
            recipe=-1;
            progress=name.equals("excavator") ? Math.min(progress,44) : 0;
        }
        batch = progress>0 ? Math.clamp(in.getIntOr("batch",0),0,16) : 0;
        cycleTicks=0;
        if (progress>0 && externalRecipe!=null) {
            cycleTicks=Math.clamp(in.getIntOr("cycleTicks",1),1,1_000_000_000);
            progress=Math.min(progress,cycleTicks-1);
        } else if (progress>0 && recipe>=0) {
            var r=Processing.RECIPES[recipe];
            cycleTicks=Math.clamp(in.getIntOr("cycleTicks",r.duration(name)),1,Math.max(20,r.time()*100));
            progress=Math.min(progress,cycleTicks-1);
        }
        if (motion!=null) motion.load(in,progress);
        amount = Math.clamp(in.getIntOr("amount", 0),0,capacity());
        fluid = in.getStringOr("fluid", "");
        if (amount==0 || bucketItem(fluid)==null) { amount=0; fluid=""; }
        selection = in.getIntOr("selection",0);
        if (name.endsWith("workbench") && selectedPlan()!=null) {
            String selected=in.getStringOr("selectionKey","");
            if (!selected.isEmpty()) {
                var plans=Processing.BLUEPRINTS.get(selectedPlan().blueprint());
                for (int i=0;i<plans.size();i++) if (plans.get(i).key().equals(selected)) selection=i;
            }
        }
        deposit=null;
        pendingOre=in.read("pendingOre",ItemStack.CODEC).orElse(null);
        stored = in.read("stored",ItemStack.CODEC).orElse(ItemStack.EMPTY);
        storedCount = stored.isEmpty() ? 0 : Math.clamp(in.getIntOr("storedCount",0),0,41472);
        inputs.clear();
        for (String path : FLUIDS) {
            String id = path.equals("water") ? "minecraft:water" : MODID+":"+path;
            int count = in.getIntOr("in_"+id,0);
            if (count>0) fluidInputs().put(id,Math.min(count,TANK));
        }
        wires.clear();
        linkSnapshot=null;
        for (int i=0; i<Math.min(8, in.getIntOr("links", 0)); i++) {
            var end=in.getLong("end"+i);
            if (end.isEmpty()) continue;
            var pos=BlockPos.of(end.get());
            String coil=in.getStringOr("coil"+i,"");
            if (Grid.validLink(this,pos,coil)) wires.put(pos,coil);
            if (!wires.isEmpty() && !name.endsWith("relay")) break;
        }
    }
}
