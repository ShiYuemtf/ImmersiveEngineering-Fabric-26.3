package blusunrize.immersiveengineering.fabric;

import net.minecraft.core.registries.*;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.server.level.ServerLevel;
import java.util.*;
import static blusunrize.immersiveengineering.fabric.ImmersiveEngineering.*;

/** Slots 0..8 input, 9 fuel, 10 press mold, 11 empty buckets, 18..26 output. */
record Processing(String key, String machine, Part[] inputs, Part[] liquids, Part[] results, String mold, String blueprint, int energy, int time,
                  String fluid, int amount, String plant) {
    static final Processing[] RECIPES = data("processes", Processing[].class);
    static final Map<String,Integer> BY_KEY = new HashMap<>();
    static final Map<String,List<Processing>> MACHINES = new HashMap<>(), BLUEPRINTS = new HashMap<>();
    private static final IdentityHashMap<Processing,Integer> IDS = new IdentityHashMap<>();
    static {
        for (int i=0;i<RECIPES.length;i++) {
            Processing r = RECIPES[i];
            IDS.put(r,i);
            if (BY_KEY.put(r.key,i)!=null) throw new IllegalStateException("Duplicate recipe "+r.key);
            MACHINES.computeIfAbsent(r.machine,k -> new ArrayList<>()).add(r);
            if (r.blueprint!=null) BLUEPRINTS.computeIfAbsent(r.blueprint,k -> new ArrayList<>()).add(r);
        }
        // Composite recipes such as insulating glass must win over smelting the iron dust alone.
        MACHINES.values().forEach(list -> list.sort(Comparator.comparingInt(
                (Processing r) -> r.inputs.length + r.liquids.length).reversed()));
    }
    int index() { return IDS.getOrDefault(this,-1); }
    static List<Processing> forDevice(String name) {
        return MACHINES.getOrDefault(switch (name) {
            case "advanced_blast_furnace" -> "blast_furnace";
            case "auto_workbench" -> "workbench";
            default -> name;
        }, List.of());
    }
    boolean acceptsInput(ItemStack stack) {
        for (Part part : inputs) if (part.accepts(stack)) return true;
        return false;
    }
    // Even at the fastest configured speed a single tick's cost must fit the machine's buffer.
    int duration() { return Math.max(Math.max(1,Math.ceilDiv(energy,MachineEntity.ENERGY_CAPACITY)),
            (int)Math.round(time*CONFIG.speed)); }
    record Part(String id, int count, Float chance) {
        boolean accepts(ItemStack stack) {
            if (stack.isEmpty()) return false;
            if (id.startsWith("#"))
                return stack.typeHolder().is(TagKey.create(Registries.ITEM, Identifier.parse(id.substring(1))));
            return stack.typeHolder().is(Identifier.parse(id));
        }
        ItemStack stack(int multiplier) {
            return new ItemStack(BuiltInRegistries.ITEM.getOptional(Identifier.parse(id)).orElseThrow(), count*multiplier);
        }
    }

    private int take(MachineEntity m, int[] used) {
        if (mold != null && !new Part(mold,1,null).accepts(m.getItem(10))) return 0;
        if (plant != null && !new Part(plant,1,null).accepts(m.getItem(0))) return 0;
        for (Part liquid : liquids) if (m.inputs.getOrDefault(liquid.id,0)<liquid.count) return 0;
        int batches = 1;
        for (Part p : inputs) {
            int left = p.count;
            for (int i=0; i<9 && left>0; i++) {
                ItemStack stack = m.getItem(i);
                if (p.accepts(stack)) {
                    int n = Math.min(left, stack.getCount()-used[i]);
                    used[i] += n;
                    left -= n;
                }
            }
            if (machine.equals("coke_oven")) {
                batches = Math.min(p.count-left, (MachineEntity.TANK-m.amount)/amount);
                if (m.recipe==index() && m.progress>0 && m.batch>0) {
                    if (batches<m.batch) return 0;
                    batches=m.batch;
                }
                int keep = batches;
                for (int i=0; i<9; i++) {
                    used[i] = Math.min(keep, used[i]);
                    keep -= used[i];
                }
            } else if (left > 0) return 0;
        }
        return batches;
    }

    static boolean insert(ItemStack[] slots, ItemStack output) {
        if (output.isEmpty()) return false;
        // Fill existing stacks before reserving an empty slot needed by a different byproduct.
        for (int pass=0; pass<2; pass++) for (int i=0; i<slots.length; i++) {
            ItemStack stack = slots[i];
            if (stack.isEmpty() != (pass==1)) continue;
            if (!stack.isEmpty() && !ItemStack.isSameItemSameComponents(stack, output)) continue;
            int moved = Math.min(output.getMaxStackSize()-stack.getCount(), output.getCount());
            if (moved <= 0) continue;
            slots[i] = output.copyWithCount(stack.getCount()+moved);
            output.shrink(moved);
            if (output.isEmpty()) return true;
        }
        return false;
    }

    private static boolean reset(MachineEntity m) {
        if (m.progress!=0 || m.recipe!=-1 || m.batch!=0 || m.externalRecipe!=null) {
            m.progress=m.batch=m.cycleTicks=0;
            m.recipe=-1;
            m.externalRecipe=null;
            m.setChanged();
        }
        return false;
    }
    private static boolean hasItems(MachineEntity m) {
        for (int i=0;i<9;i++) if (!m.getItem(i).isEmpty()) return true;
        return false;
    }
    static boolean tick(MachineEntity m) {
        if (m.inputs.isEmpty() && !hasItems(m)) {
            return reset(m);
        }
        List<Processing> candidates = MachineRecipe.recipes(m.name,m.getLevel());
        if (m.name.endsWith("workbench")) {
            var selected = m.selectedPlan();
            if (selected == null) return reset(m);
            candidates = List.of(selected);
        }
        int[] used = new int[9];
        Processing running = m.progress>0 && m.recipe>=0 && m.recipe<RECIPES.length ? RECIPES[m.recipe] : null;
        if (m.progress>0 && m.externalRecipe!=null) {
            for (Processing r:candidates) if (r.key.equals(m.externalRecipe)) { running=r; break; }
        } else if (running!=null && !candidates.contains(running)) running=null;
        for (int n=running==null ? 0 : -1; n<candidates.size(); n++) {
            Processing r = n<0 ? running : candidates.get(n);
            if (n>=0 && r==running) continue;
            Arrays.fill(used,0);
            int batches = r.take(m, used);
            if (batches == 0 || r.amount>0 && !m.canFill(r.fluid, batches*r.amount)) continue;
            int id = r.index();
            String external = id<0 ? r.key : null;
            if (m.recipe != id || !Objects.equals(m.externalRecipe,external)) {
                m.recipe = id;
                m.externalRecipe = external;
                m.progress = 0;
                m.cycleTicks = 0;
                m.setChanged();
            }
            int total = m.progress>0 && m.cycleTicks>0 ? m.cycleTicks : r.duration(m.name);
            int progress = Math.min(m.progress, total-1);
            int energy = m.name.equals("auto_workbench") ? 256 : r.energy;
            int cost = (int)(((long)(progress+1)*energy)/total - ((long)progress*energy)/total);
            if (cost>m.energy) return false;
            // Reserve space for all possible secondaries before consuming the last tick or inputs.
            boolean finish = progress+1 == total;
            ItemStack[] out = m.outputs();
            for (Part result : r.results) if (!insert(out, result.stack(batches))) return false;
            if (r.machine.equals("blast_furnace") || r.machine.equals("alloy_smelter")) {
                if (!m.burnFuel()) return false;
            }
            m.energy -= cost;
            m.cycleTicks=total;
            m.batch = batches;
            m.progress = progress+1;
            if (m.name.equals("cloche") && r.results.length>0) m.motion.crop=r.results[0].id;
            if (finish) {
                out = m.outputs();
                for (Part result : r.results)
                    if (result.chance == null || m.getLevel().getRandom().nextFloat() < result.chance)
                        insert(out, result.stack(batches));
                for (int i=0; i<9; i++) if (used[i]>0) {
                    var stack = m.getItem(i);
                    if (r.blueprint != null && stack.getItem() == item("wirecutter") && !stack.nextDamageWillBreak())
                        stack.setDamageValue(stack.getDamageValue()+1);
                    else stack.shrink(used[i]);
                }
                for (Part liquid : r.liquids)
                    m.inputs.compute(liquid.id, (key, old) -> old==liquid.count ? null : old-liquid.count);
                m.commit(out);
                if (r.amount>0) m.fill(r.fluid, batches*r.amount);
                m.progress = m.batch = m.cycleTicks = 0;
            }
            m.setChanged();
            return true;
        }
        return reset(m);
    }
    int duration(String device) {
        return switch (device) {
            case "auto_workbench" -> 20;
            case "advanced_blast_furnace" -> Math.max(1,duration()/2);
            default -> duration();
        };
    }
    static boolean assemble(MachineEntity m) {
        if (m.energy<80 || !(m.getLevel() instanceof ServerLevel level)) return false;
        if (level.getGameTime()%10!=0 || !hasItems(m)) return false;
        var positioned = CraftingInput.ofPositioned(3,3,m.getItems().subList(0,9));
        var input = positioned.input();
        if (input.isEmpty()) return false;
        var found = level.recipeAccess().getRecipeFor(RecipeType.CRAFTING,input,level);
        if (found.isEmpty()) return false;
        var recipe = found.get().value();
        var out = m.outputs();
        var result = recipe.assemble(input);
        if (result.isEmpty() || !insert(out,result.copy())) return false;
        var remainders = recipe.getRemainingItems(input);
        ItemStack[] tools = new ItemStack[9];
        for (int i=0;i<remainders.size();i++) {
            var stack=remainders.get(i);
            if (stack.isEmpty()) continue;
            int slot=(positioned.top()+i/input.width())*3+positioned.left()+i%input.width();
            var used=m.getItem(slot);
            if (stack.getItem() instanceof EngineerTool && stack.isDamageableItem()
                    && used.getItem()==stack.getItem() && used.getCount()==1) tools[slot]=stack.copy();
            else if (!insert(out,stack.copy())) return false;
        }
        for (int i=0;i<9;i++) {
            if (tools[i]!=null) m.setItem(i,tools[i]);
            else if (!m.getItem(i).isEmpty()) m.getItem(i).shrink(1);
        }
        m.energy-=80;
        m.commit(out);
        return true;
    }
}
