package dev.phasecore.module.impl;

import dev.phasecore.compat.GuiImages;
//? if <1.21
/*import dev.phasecore.compat.GuiPose;*/
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.ColorSetting;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.render.Gfx;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
//? if >=1.21
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;

/** A thin line of saturation under the hunger row, and what the food in hand would give. */
public final class SaturationModule extends Module {
    private static final int FULL = 20;
    private static final float ROW = 81f;
    private static final float GHOST = 0.45f;
    //? if >=1.21 {
    private static final ResourceLocation[] FULL_ICON = {ResourceLocation.withDefaultNamespace("hud/food_full"), ResourceLocation.withDefaultNamespace("hud/food_full_hunger")};
    private static final ResourceLocation[] HALF_ICON = {ResourceLocation.withDefaultNamespace("hud/food_half"), ResourceLocation.withDefaultNamespace("hud/food_half_hunger")};
    //?} else {
    /*private static final ResourceLocation ICONS = ResourceLocation.withDefaultNamespace("textures/gui/icons.png");
    private static final int[] FULL_ICON = {52, 88};
    private static final int[] HALF_ICON = {61, 97};
    *///?}

    private final BoolSetting preview = add(new BoolSetting("food_preview", true));
    private final ColorSetting color = add(ColorSetting.themed("saturation_color", ColorSetting.THEME));

    public SaturationModule() {
        super(ModuleIds.SATURATION, ModuleCategory.INTERFACE, true);
    }

    static int foodAfter(int food, int nutrition) {
        return Math.min(FULL, food + nutrition);
    }

    /** The game never lets saturation grow past the hunger bar. */
    static float saturationAfter(float saturation, float gain, int foodAfter) {
        return Math.max(0f, Math.min(foodAfter, saturation + gain));
    }

    private static FoodProperties food(Player player) {
        FoodProperties food = food(player.getMainHandItem());
        if (food == null) {
            food = food(player.getOffhandItem());
        }
        return food != null && player.canEat(food.canAlwaysEat()) ? food : null;
    }

    private static FoodProperties food(ItemStack stack) {
        //? if >=1.21 {
        return stack.get(DataComponents.FOOD);
        //?} else {
        /*return stack.getItem().getFoodProperties();
        *///?}
    }

    private static int nutrition(FoodProperties food) {
        //? if >=1.21 {
        return food.nutrition();
        //?} else {
        /*return food.getNutrition();
        *///?}
    }

    private static float gain(FoodProperties food) {
        //? if >=1.21 {
        return food.saturation();
        //?} else {
        /*return food.getNutrition() * food.getSaturationModifier() * 2f;
        *///?}
    }

    /** Called after the game drew the hunger row; {@code right} is its right edge. */
    public void render(GuiGraphics context, Player player, int top, int right) {
        Minecraft client = Minecraft.getInstance();
        int food = player.getFoodData().getFoodLevel();
        float saturation = Math.max(0f, Math.min(FULL, player.getFoodData().getSaturationLevel()));
        FoodProperties held = preview.on() ? food(player) : null;
        int after = held == null ? food : foodAfter(food, nutrition(held));
        if (after > food) {
            ghost(context, player.hasEffect(MobEffects.HUNGER) ? 1 : 0, food, after, top, right);
        }
        Gfx g = Gfx.begin(context, (float) client.getWindow().getGuiScale());
        float y = top + 9f;
        g.rect(right - ROW, y, ROW, 1f, Colors.withAlpha(Colors.NIGHT, 0.55f));
        int c = color.argb();
        if (held != null) {
            line(g, right, y, saturationAfter(saturation, gain(held), after), Colors.withAlpha(c, GHOST));
        }
        line(g, right, y, saturation, c);
        g.flush();
    }

    private static void line(Gfx g, int right, float y, float saturation, int color) {
        float w = ROW * saturation / FULL;
        g.rect(right - w, y, w, 1f, color);
    }

    private static void ghost(GuiGraphics context, int hunger, int food, int after, int top, int right) {
        for (int i = 0; i < 10; i++) {
            int point = i * 2 + 1;
            if (point >= food && point <= after) {
                //? if >=1.21 {
                GuiImages.sprite(context, point < after ? FULL_ICON[hunger] : HALF_ICON[hunger], right - i * 8 - 9, top, 9, 9, GHOST);
                //?} else {
                /*GuiPose.push(context);
                GuiPose.translate(context, right - i * 8 - 9, top);
                GuiImages.texture(context, ICONS, 9, 9, point < after ? FULL_ICON[hunger] : HALF_ICON[hunger], 27, 256, 256, GHOST);
                GuiPose.pop(context);
                *///?}
            }
        }
    }
}
