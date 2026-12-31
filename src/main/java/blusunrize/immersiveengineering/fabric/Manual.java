package blusunrize.immersiveengineering.fabric;

import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.BookViewScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import java.util.*;
import static blusunrize.immersiveengineering.fabric.ImmersiveEngineering.*;

final class Manual {
    static void register() {
        UseItemCallback.EVENT.register((player,level,hand) -> {
            if (!level.isClientSide() || player.getItemInHand(hand).getItem()!=item("manual")) return InteractionResult.PASS;
            var client = Minecraft.getInstance();
            client.gui.setScreen(new BookViewScreen(new BookViewScreen.BookAccess(pages())));
            return InteractionResult.SUCCESS;
        });
    }
    static List<Component> pages() {
        var pages = new ArrayList<Component>();
        pages.add(Component.literal("§l工程师手册§r\n沉浸工程 · Fabric\n\n打草取得工业大麻种子。用工程师锤把锭打成板，剪线钳把板剪成线。\n\n用锤右击实心砖堆成型：焦炉、高炉 3×3×3，合金窑 2×2×2。"));
        pages.add(Component.literal("§l机器槽位§r\n\n左：放原料。\n右：依次放燃料、模具或催化剂、空桶。\n下：取成品。\n\n煤炼焦炭和杂酚油。空桶取油，配木板制作防腐木。高炉用焦炭冶铁得钢。"));
        pages.add(Component.literal("§l接线§r\n\n露天风车旁放动能发电机。发电机和机器旁各放接线器，同级线圈依次右击。中间可接继电器。\n\n电容从底面输出。多用表读取电量，剪线钳拆除接线。"));
        pages.add(Component.literal("§l工程师装配台§r\n\n蓝图放模具格，用锤右击装配台切换成品。\n\n冲压模具：左侧放 3 块钢板和剪线钳。把模具放进金属冲压机模具格。"));
        pages.add(Component.literal("§l自动化与储存§r\n\n装配机按左侧九宫格自动合成。自动化工程师装配台消耗电能使用蓝图。\n\n储罐和筒仓敲铁板金属成型，改良高炉敲强化高炉砖。\n\n拆筒仓时大宗库存会打包。持包右击筒仓回装，对空右击取一组。"));
        pages.add(Component.literal("§l采矿与种植§r\n\n用矿物探测器右击地面找矿。挖掘机按红石工程块所在区块取矿，默认每刻需 4096 IF。\n\n园艺玻璃罩左上格放种子，土壤格放泥土等基质，右击注水并供电。"));
        pages.add(Component.literal("§l流体§r\n\n桶装原料右击机器注入，空桶取出成品。压榨种子得植物油，发酵作物得乙醇。精炼机用硝石粉催化混合两者，制成生物柴油。\n\n水与红石用搅拌机制红石酸。"));
        pages.add(Component.literal("§l拆机回收§r\n\n拆机时，剩余液体按种类装成回收液体。手持它右击储罐或兼容的设备注入。装不下的部分会留在手里。\n\n储电和已经消耗的燃料不会退回。"));
        pages.add(Component.literal("§l多方块图纸§r\n\n以下按底层至顶层排列。数字对应材料表，点表示留空。\n\n搭建后用工程师锤右击红石工程块，砖炉可敲任意外侧砖。"));
        for (Assembly plan : Assembly.TEMPLATES) {
            String title = new net.minecraft.world.item.ItemStack(item(plan.machine())).getHoverName().getString();
            List<String> legend = new ArrayList<>();
            int width=0, height=0, depth=0;
            for (Assembly.Part p : plan.parts()) {
                width=Math.max(width,p.x()+1); height=Math.max(height,p.y()+1); depth=Math.max(depth,p.z()+1);
                if (!p.name().equals("minecraft:air") && !legend.contains(p.name())) legend.add(p.name());
            }
            StringBuilder materials = new StringBuilder(title+"\n");
            for (int i=0;i<legend.size();i++) {
                String name=legend.get(i);
                long count=Arrays.stream(plan.parts()).filter(p -> p.name().equals(name)).count();
                String label=Component.translatable("block."+name.replace(':','.')).getString();
                materials.append(i+1).append(" ").append(label).append(" ×").append(count).append("\n");
            }
            pages.add(Component.literal(materials.toString()));
            for (int y=0; y<height; y++) {
                StringBuilder layer = new StringBuilder(title+"\n第 "+(y+1)+" / "+height+" 层\n\n");
                int[][] grid = new int[depth][width];
                for (var p : plan.parts()) if (p.y()==y) grid[p.z()][p.x()]=legend.indexOf(p.name())+1;
                for (var row : grid) {
                    for (int n : row) layer.append(n==0?"· ":n+" ");
                    layer.append("\n");
                }
                pages.add(Component.literal(layer.toString()));
            }
        }
        return pages;
    }
}
