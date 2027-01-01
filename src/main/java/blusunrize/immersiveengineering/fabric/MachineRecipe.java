package blusunrize.immersiveengineering.fabric;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import net.fabricmc.fabric.api.recipe.v1.FabricRecipeAccess;
import net.fabricmc.fabric.api.recipe.v1.sync.RecipeSynchronization;
import net.fabricmc.fabric.api.recipe.v1.sync.SynchronizedRecipes;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.Level;
import java.util.*;
import static blusunrize.immersiveengineering.fabric.ImmersiveEngineering.id;
import static blusunrize.immersiveengineering.fabric.Processing.Part;

/** IE machine recipes supplied by data packs. The actual machine also checks IF, tanks and output space. */
record MachineRecipe(Processing process, JsonObject source) implements Recipe<RecipeInput> {
    private static final Map<String,RecipeType<MachineRecipe>> TYPES = new LinkedHashMap<>();
    private static final Map<String,RecipeSerializer<MachineRecipe>> SERIALIZERS = new HashMap<>();
    // Fabric replaces the synced collection on reload/disconnect. Never retain a world or renumber built-in recipes.
    private static final Map<SynchronizedRecipes,Map<String,List<Processing>>> BOOKS = new WeakHashMap<>();

    static void register() {
        for (String machine : List.of("cloche","crusher","fermenter","metal_press","squeezer")) {
            var type = new RecipeType<MachineRecipe>() {
                @Override public String toString() { return id(machine).toString(); }
            };
            TYPES.put(machine,Registry.register(BuiltInRegistries.RECIPE_TYPE,id(machine),type));
            MapCodec<MachineRecipe> codec = MapCodec.assumeMapUnsafe(ExtraCodecs.JSON.flatXmap(
                    json -> decode(machine,json), r -> DataResult.success(r.source)));
            var serializer = new RecipeSerializer<>(codec,ByteBufCodecs.fromCodecWithRegistries(codec.codec()));
            Registry.register(BuiltInRegistries.RECIPE_SERIALIZER,id(machine),serializer);
            SERIALIZERS.put(machine,serializer);
            RecipeSynchronization.synchronizeRecipeSerializer(serializer);
        }
    }

    static boolean supports(String machine) { return TYPES.containsKey(machine); }

    static List<Processing> recipes(String machine, Level level) {
        if (level==null || !supports(machine)) return Processing.forDevice(machine);
        var synced = ((FabricRecipeAccess)level.recipeAccess()).getSynchronizedRecipes();
        synchronized (BOOKS) {
            return BOOKS.computeIfAbsent(synced, MachineRecipe::buildBook).get(machine);
        }
    }

    private static Map<String,List<Processing>> buildBook(SynchronizedRecipes synced) {
        Map<String,List<Processing>> book = new HashMap<>();
        TYPES.forEach((machine,type) -> {
            List<Processing> all = new ArrayList<>(Processing.forDevice(machine));
            synced.getAllOfType(type).stream().sorted(Comparator.comparing(h -> h.id().identifier())).forEach(holder -> {
                Processing p = holder.value().process;
                all.add(new Processing(holder.id().identifier().toString(), machine, p.inputs(), p.liquids(), p.results(),
                        p.mold(), null, p.energy(), p.time(), p.fluid(), p.amount(), p.plant()));
            });
            book.put(machine,List.copyOf(all));
        });
        return book;
    }

    @Override public RecipeType<MachineRecipe> getType() { return TYPES.get(process.machine()); }
    @Override public RecipeSerializer<MachineRecipe> getSerializer() { return SERIALIZERS.get(process.machine()); }
    @Override public boolean isSpecial() { return true; }
    @Override public boolean showNotification() { return false; }
    @Override public String group() { return ""; }
    @Override public PlacementInfo placementInfo() { return PlacementInfo.NOT_PLACEABLE; }
    @Override public RecipeBookCategory recipeBookCategory() { return RecipeBookCategories.CRAFTING_MISC; }
    @Override public boolean matches(RecipeInput input, Level level) {
        if (input.size()==0) return false;
        if (process.mold()!=null && (input.size()<2 || !new Part(process.mold(),1,null).accepts(input.getItem(1)))) return false;
        if (process.plant()!=null) return new Part(process.plant(),1,null).accepts(input.getItem(0));
        Part part = process.inputs()[0];
        return part.accepts(input.getItem(0)) && input.getItem(0).getCount()>=part.count();
    }
    @Override public ItemStack assemble(RecipeInput input) {
        return process.results().length==0 ? ItemStack.EMPTY : process.results()[0].stack(1);
    }

    private static DataResult<MachineRecipe> decode(String machine, JsonElement json) {
        try {
            JsonObject data = json.getAsJsonObject().deepCopy();
            data.remove("type"); // dispatch writes the type separately
            data.remove("fabric:load_conditions");
            return DataResult.success(new MachineRecipe(parse(machine,data),data));
        } catch (RuntimeException ex) {
            return DataResult.error(() -> "Invalid IE "+machine+" recipe: "+ex.getMessage());
        }
    }

    private static int number(JsonObject o, String field, int fallback, int min, int max) {
        int n = o.has(field) ? o.get(field).getAsBigDecimal().intValueExact() : fallback;
        if (n<min || n>max) throw new IllegalArgumentException(field+" out of range: "+n);
        return n;
    }
    private static int count(JsonObject o) {
        return number(o,o.has("Count") ? "Count" : "count",1,1,576);
    }
    private static String itemId(JsonElement item) {
        if (item==null) throw new IllegalArgumentException("missing item");
        if (item.isJsonObject()) {
            var o=item.getAsJsonObject();
            if (o.has("tag")) return itemId(new com.google.gson.JsonPrimitive("#"+o.get("tag").getAsString()));
            for (String key : List.of("item","id","basePredicate","ingredient"))
                if (o.has(key)) return itemId(o.get(key));
            throw new IllegalArgumentException("missing item id");
        }
        String name=item.getAsString();
        if (name.startsWith("#")) {
            Identifier tag=Identifier.parse(name.substring(1));
            // Legacy integration recipes refer to Forge's crop tags; Fabric publishes them under c:.
            return tag.getNamespace().equals("forge") ? "#c:"+tag.getPath() : "#"+tag;
        }
        var key=Identifier.parse(name);
        if (!BuiltInRegistries.ITEM.containsKey(key) || key.equals(Identifier.withDefaultNamespace("air")))
            throw new IllegalArgumentException("unknown item "+key);
        return key.toString();
    }
    private static Part output(JsonElement value) {
        JsonObject o=value.getAsJsonObject();
        float chance=o.has("chance") ? o.get("chance").getAsFloat() : 1;
        if (!(chance>=0 && chance<=1)) throw new IllegalArgumentException("invalid output chance");
        if (o.has("conditions") && !o.getAsJsonArray("conditions").isEmpty())
            throw new IllegalArgumentException("unsupported conditional output");
        if (o.has("output")) o=o.getAsJsonObject("output");
        String item=itemId(o);
        if (item.startsWith("#")) throw new IllegalArgumentException("expected concrete output item");
        return new Part(item,count(o),chance);
    }

    private static Processing parse(String machine, JsonObject o) {
        boolean cloche=machine.equals("cloche");
        var input=o.get("input");
        String ingredient=itemId(input);
        int size=input.isJsonObject() ? count(input.getAsJsonObject()) : 1;
        String mold=cloche ? itemId(o.get("soil")) : machine.equals("metal_press") ? itemId(o.get("mold")) : null;
        List<Part> results=new ArrayList<>();
        if (o.has("result")) results.add(output(o.get("result")));
        for (String key:List.of("results","secondaries","secondaryOutputs"))
            if (o.has(key)) for (var entry:o.getAsJsonArray(key)) results.add(output(entry));
        int ticks=number(o,"time",switch (machine) {
            case "crusher" -> 50;
            case "metal_press" -> 60;
            default -> 200;
        },1,10_000_000);
        int energy=number(o,"energy",cloche ? 8*ticks : 0,0,Integer.MAX_VALUE);
        String fluid="";
        int amount=0;
        if (o.has("fluid")) {
            var f=o.getAsJsonObject("fluid");
            fluid=f.get(f.has("FluidName") ? "FluidName" : "id").getAsString();
            if (MachineEntity.bucketItem(fluid)==null) throw new IllegalArgumentException("unknown fluid "+fluid);
            amount=number(f,f.has("Amount") ? "Amount" : "amount",0,1,MachineEntity.TANK);
        }
        if (results.isEmpty() && amount==0) throw new IllegalArgumentException("missing output");
        return new Processing("",machine,cloche ? new Part[0] : new Part[]{new Part(ingredient,size,null)},
                cloche ? new Part[]{new Part("minecraft:water",250,null)} : new Part[0],
                results.toArray(Part[]::new),mold,null,energy,ticks,fluid,amount,cloche ? ingredient : null);
    }
}
