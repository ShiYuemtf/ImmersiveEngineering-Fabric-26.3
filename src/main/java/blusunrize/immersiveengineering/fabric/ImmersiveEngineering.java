package blusunrize.immersiveengineering.fabric;

import blusunrize.immersiveengineering.api.EnumMetals;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.biome.v1.BiomeModifications;
import net.fabricmc.fabric.api.biome.v1.BiomeSelectors;
import net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab;
import net.fabricmc.fabric.api.loot.v3.LootTableEvents;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.*;
import net.minecraft.tags.TagKey;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.item.*;
import net.minecraft.world.item.equipment.*;
import net.minecraft.world.level.ItemLike;
import net.minecraft.core.BlockPos;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.material.PushReaction;
import org.slf4j.LoggerFactory;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class ImmersiveEngineering implements ModInitializer {
    public static final String MODID = "immersiveengineering";
    static final IEConfig CONFIG = IEConfig.load();
    static final Map<String, Block> BLOCKS = new LinkedHashMap<>();
    static final Map<String, Item> ITEMS = new LinkedHashMap<>();
    static BlockEntityType<MachineEntity> MACHINE;
    static Shell SHELL;
    static BlockEntityType<Shell.Entity> SHELL_TYPE;
    static MenuType<MachineMenu> MENU;
    static Set<String> structures;
    private record Catalog(Map<String,String> blocks, List<String> items, Set<String> machines) {}
    static Identifier id(String path) { return Identifier.fromNamespaceAndPath(MODID, path); }
    static Item item(String name) { return Objects.requireNonNull(ITEMS.get(name), name); }
    static <T> T data(String name, Class<T> type) {
        try (var reader = new InputStreamReader(Objects.requireNonNull(ImmersiveEngineering.class
                .getResourceAsStream("/ie/"+name+".json")), StandardCharsets.UTF_8)) {
            return new Gson().fromJson(reader, type);
        } catch (IOException ex) { throw new UncheckedIOException(ex); }
    }

    @Override public void onInitialize() {
        MENU = Registry.register(BuiltInRegistries.MENU, id("machine"),
                new MenuType<>(MachineMenu::new, FeatureFlags.DEFAULT_FLAGS));
        Catalog catalog = data("registry", Catalog.class);
        structures = catalog.machines();
        catalog.blocks.forEach((name, kind) -> {
            var key = ResourceKey.create(Registries.BLOCK, id(name));
            BLOCKS.put(name, Registry.register(BuiltInRegistries.BLOCK, key, block(name, kind, key)));
        });
        var type = FabricBlockEntityTypeBuilder.create(MachineEntity::new);
        BLOCKS.values().stream().filter(MachineBlock.class::isInstance).forEach(type::addBlock);
        MACHINE = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, id("machine"), type.build());
        var partKey = ResourceKey.create(Registries.BLOCK,id("multiblock_part"));
        SHELL = new Shell(BlockBehaviour.Properties.ofFullCopy(Blocks.IRON_BLOCK).setId(partKey)
                .noOcclusion().pushReaction(PushReaction.IMMOVEABLE));
        Registry.register(BuiltInRegistries.BLOCK,partKey,SHELL);
        SHELL_TYPE = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE,id("multiblock_part"),
                FabricBlockEntityTypeBuilder.create(Shell.Entity::new,SHELL).build());
        for (String n : catalog.items) {
            var key = ResourceKey.create(Registries.ITEM, id(n));
            var props = new Item.Properties().setId(key);
            if (Set.of("coke", "dust_wood", "stick_treated", "coal_coke").contains(n))
                props.cookingFuel(ResourceKey.create(Registries.CONTEXT_INT_PROVIDER, id(n)));
            ITEMS.put(n, Registry.register(BuiltInRegistries.ITEM, key, makeItem(n, props)));
        }
        MachineRecipe.register();
        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, id("main"), FabricCreativeModeTab.builder()
                .title(Component.translatable("itemGroup.immersiveengineering"))
                .icon(() -> new ItemStack(item("hammer")))
                .displayItems((params, out) -> ITEMS.forEach((name, item) -> {
                    if (name.equals("blueprint")) {
                        for (String kind : List.of("molds","components")) out.accept(blueprint(kind));
                    } else if (!structures.contains(name) && !name.equals("recovered_fluid") && !name.equals("silo_stock") &&
                            !name.equals("nugget_copper") && !name.equals("ingot_hop_graphite")) out.accept(item);
                })).build());
        LootTableEvents.MODIFY_DROPS.register((table, context, drops) -> {
            if ((table.is(Identifier.withDefaultNamespace("blocks/short_grass")) ||
                    table.is(Identifier.withDefaultNamespace("blocks/tall_grass"))) && context.getRandom().nextInt(8)==0)
                drops.add(new ItemStack(item("seed")));
        });
        if (CONFIG.ores) data("veins", JsonObject.class).entrySet().forEach(e -> {
            var metal = EnumMetals.valueOf(e.getValue().getAsString().toUpperCase(Locale.ROOT));
            if (metal.shouldAddOre()) BiomeModifications.addFeature(BiomeSelectors.tag(BiomeTags.IS_OVERWORLD),
                    GenerationStep.Decoration.UNDERGROUND_ORES, ResourceKey.create(Registries.PLACED_FEATURE, id(e.getKey())));
        });
        LoggerFactory.getLogger(MODID).info("IE Fabric: {} blocks, {} items, {} machine recipes, {} structures",
                BLOCKS.size()+1, ITEMS.size(), Processing.RECIPES.length, Assembly.TEMPLATES.length);
    }

    static ItemStack blueprint(String type) {
        var stack = new ItemStack(item("blueprint"));
        net.minecraft.world.item.component.CustomData.update(net.minecraft.core.component.DataComponents.CUSTOM_DATA,
                stack, tag -> tag.putString("ie_blueprint",type));
        stack.set(net.minecraft.core.component.DataComponents.ITEM_NAME,Component.translatable("desc.immersiveengineering.info.blueprint."+type));
        return stack;
    }

    private static Block block(String n, String kind, ResourceKey<Block> key) {
        boolean wood = n.contains("treated_") || Set.of("crate","windmill","watermill","fiberboard",
                "craftingtable","wooden_barrel").contains(n);
        Block base = wood ? Blocks.OAK_PLANKS : n.contains("glass") ? Blocks.GLASS :
                n.contains("ore_") ? Blocks.IRON_ORE : n.contains("concrete") || n.contains("brick") ?
                Blocks.STONE : n.equals("grit_sand") || n.equals("slag_gravel") ? Blocks.GRAVEL : Blocks.IRON_BLOCK;
        var p = BlockBehaviour.Properties.ofFullCopy(base).setId(key);
        if (n.contains("scaffold")) p.noOcclusion();
        var material = wood ? BlockSetType.OAK : BlockSetType.IRON;
        return switch (kind) {
            case "slab" -> new SlabBlock(p);
            case "stairs" -> new StairBlock(base.defaultBlockState(), p);
            case "wall" -> new WallBlock(p);
            case "pillar" -> new RotatedPillarBlock(p);
            case "fence" -> new FenceBlock(p);
            case "gate" -> new FenceGateBlock(WoodType.OAK, p);
            case "door" -> new DoorBlock(material, p.noOcclusion());
            case "trapdoor" -> new TrapDoorBlock(material, p.noOcclusion());
            case "crop" -> new CropBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.WHEAT).setId(key)) {
                @Override protected ItemLike getBaseSeedId() { return item("seed"); }
            };
            case "machine" -> new MachineBlock(n, p.noOcclusion().pushReaction(PushReaction.IMMOVEABLE)
                    .lightLevel(s -> s.getValue(BlockStateProperties.LIT) ? (n.equals("electric_lantern") ? 15 :
                            n.equals("windmill") || n.equals("watermill") ? 0 : 10) : 0));
            case "belt" -> new ConveyorBlock(n, p.noOcclusion());
            default -> n.equals("craftingtable") ? new CraftingTableBlock(p) {
                @Override protected MenuProvider getMenuProvider(BlockState state, Level level, BlockPos pos) {
                    var access = ContainerLevelAccess.create(level,pos);
                    return new SimpleMenuProvider((id,inventory,owner) -> new CraftingMenu(id,inventory,access) {
                        @Override public boolean stillValid(Player player) {
                            return stillValid(access, player, state.getBlock());
                        }
                    }, Component.translatable("block."+MODID+".craftingtable"));
                }
            } : new Block(p);
        };
    }

    private static Item makeItem(String n, Item.Properties p) {
        if (BLOCKS.containsKey(n)) return new BlockItem(BLOCKS.get(n), p.useBlockDescriptionPrefix());
        if (n.equals("seed")) return new BlockItem(BLOCKS.get("hemp"), p.useItemDescriptionPrefix());
        if (n.endsWith("_bucket")) return new Item(p.stacksTo(1).craftRemainder(Items.BUCKET));
        if (n.equals("recovered_fluid")) return new Item(p.stacksTo(1));
        if (n.equals("silo_stock")) return new SiloStock(p.stacksTo(1));
        if (n.startsWith("mold_")) return new Item(p.stacksTo(1));
        if (n.startsWith("wirecoil_")) return new EngineerTool(n, p);
        var steel = TagKey.create(Registries.ITEM, Identifier.parse("c:ingots/steel"));
        var tool = new ToolMaterial(ToolMaterial.IRON.incorrectBlocksForDrops(), 641, 7, 3, 10, steel);
        if (n.startsWith("armor_")) {
            String[] parts = n.split("_");
            boolean heavy = parts[1].equals("steel");
            var ref = heavy ? ArmorMaterials.IRON : ArmorMaterials.LEATHER;
            var material = new ArmorMaterial(heavy ? 25 : 8, ref.defense(), ref.enchantmentValue(),
                    ref.equipSound(), heavy ? 1 : 0, 0, heavy ? steel : TagKey.create(Registries.ITEM,
                    Identifier.parse("c:ingots/aluminum")), ResourceKey.create(EquipmentAssets.ROOT_ID, id(parts[1])));
            return new Item(p.humanoidArmor(material, ArmorType.valueOf(parts[2].toUpperCase(Locale.ROOT))));
        }
        return switch (n) {
            case "pickaxe_steel" -> new Item(p.pickaxe(tool, 1, -2.8F));
            case "axe_steel" -> new Item(p.axe(tool, 6, -3.1F));
            case "hoe_steel" -> new Item(p.hoe(tool, -3, 0));
            case "shovel_steel" -> new Item(p.shovel(tool, 1.5F, -3));
            case "sword_steel" -> new Item(p.sword(tool, 3, -2.4F));
            case "hammer" -> new EngineerTool(n, p.durability(CONFIG.hammer));
            case "wirecutter" -> new EngineerTool(n, p.durability(CONFIG.cutter));
            case "voltmeter", "screwdriver", "manual", "survey_tools" -> new EngineerTool(n, p.stacksTo(1));
            default -> new Item(p);
        };
    }
}
