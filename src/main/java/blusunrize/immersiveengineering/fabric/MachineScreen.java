package blusunrize.immersiveengineering.fabric;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

final class MachineScreen extends AbstractContainerScreen<MachineMenu> {
    MachineScreen(MachineMenu menu, Inventory inventory, Component title) {
        super(menu,inventory,title,188,214);
    }
    @Override public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float delta) {
        super.extractBackground(g,mx,my,delta);
        int x=leftPos, y=topPos;
        g.fill(x,y,x+188,y+214,0xff171a1c);
        g.fill(x+1,y+1,x+187,y+213,0xffa5a4a0);
        g.fill(x+2,y+2,x+186,y+212,0xff575653);
        g.fill(x+4,y+4,x+184,y+19,0xff24272a);
        g.fill(x+4,y+4,x+7,y+19,0xffeba847);
        g.fill(x+4,y+118,x+184,y+210,0xff373b3f);
        for (var slot : menu.slots) {
            int sx=x+slot.x, sy=y+slot.y;
            if (!menu.enabled(slot.index) && !slot.hasItem()) {
                g.fill(sx-1,sy-1,sx+17,sy+17,0xff4b4b49);
                continue;
            }
            g.fill(sx-1,sy-1,sx+17,sy+17,0xff202326);
            g.fill(sx,sy,sx+17,sy+17,0xffa6a5a1);
            g.fill(sx,sy,sx+16,sy+16,slot.index>=12 && slot.index<21 ? 0xff526957 : 0xff797977);
        }
        g.fill(x+82,y+77,x+175,y+82,0xff24272a);
        g.fill(x+83,y+78,x+83+91*menu.values.get(3)/100,y+81,0xffeba847);
    }
    @Override protected void extractLabels(GuiGraphicsExtractor g,int mx,int my) {
        int white=0xfff7f0dc, amber=0xffffc26a;
        int energy=(menu.values.get(0)&65535)|(menu.values.get(1)<<16);
        String power = energy+" IF";
        g.text(font,font.plainSubstrByWidth(title.getString(),162-font.width(power)),11,8,white,false);
        g.text(font,power,177-font.width(power),8,amber,false);
        String device=menu.device();
        if (menu.enabled(0)) g.text(font,device.equals("cloche") ? "种子" : "输入",14,22,white,false);
        if (menu.enabled(9)) g.text(font,"燃料",85,22,white,false);
        if (menu.enabled(10)) g.text(font,switch (device) {
            case "cloche" -> "土壤";
            case "auto_workbench","workbench" -> "蓝图";
            case "refinery" -> "催化剂";
            default -> "模具";
        },115,22,white,false);
        if (menu.enabled(11)) g.text(font,"空桶",145,22,white,false);
        int selected = menu.values.get(5);
        if (device.equals("assembler")) g.text(font,"3×3 自动合成",82,54,amber,false);
        else if (device.equals("silo")) g.text(font,"库存 "+(menu.values.get(8)&65535),82,54,amber,false);
        else if (selected>=0 && selected<Processing.RECIPES.length) {
            var result = Processing.RECIPES[selected].results()[0].stack(1).getHoverName();
            g.text(font,font.plainSubstrByWidth(result.getString(),95),82,54,amber,false);
        } else g.text(font,"入液 "+(menu.values.get(4)&65535)+" mB",82,54,white,false);
        g.text(font,"进度 "+menu.values.get(3)+"%",82,66,amber,false);
        g.text(font,"成品",14,87,0xffcde7b0,false);
        int amount = (menu.values.get(2)&65535)|(menu.values.get(6)<<16);
        g.text(font,"储液 "+amount+" mB",82,87,white,false);
        g.text(font,playerInventoryTitle,14,121,white,false);
    }
}
