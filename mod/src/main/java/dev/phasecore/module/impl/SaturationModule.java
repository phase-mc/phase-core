package dev.phasecore.module.impl;

import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.ColorSetting;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.render.Gfx;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.texture.Sprite;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.FoodComponent;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Identifier;


/** A thin line of saturation under the hunger row, and what the food in hand would give. */
public final class SaturationModule extends Module {
    private static final int FULL = 20;
    private static final float ROW = 81f;
    private static final float GHOST = 0.45f;
    private static final Identifier[] FULL_ICON = {Identifier.ofVanilla("hud/food_full"), Identifier.ofVanilla("hud/food_full_hunger")};
    private static final Identifier[] HALF_ICON = {Identifier.ofVanilla("hud/food_half"), Identifier.ofVanilla("hud/food_half_hunger")};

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

    private static FoodComponent food(PlayerEntity player) {
        FoodComponent food = player.getMainHandStack().get(DataComponentTypes.FOOD);
        if (food == null) {
            food = player.getOffHandStack().get(DataComponentTypes.FOOD);
        }
        return food != null && player.canConsume(food.canAlwaysEat()) ? food : null;
    }

    /** Called after the game drew the hunger row; {@code right} is its right edge. */
    public void render(DrawContext context, PlayerEntity player, int top, int right) {
        MinecraftClient client = MinecraftClient.getInstance();
        int food = player.getHungerManager().getFoodLevel();
        float saturation = Math.max(0f, Math.min(FULL, player.getHungerManager().getSaturationLevel()));
        FoodComponent held = preview.on() ? food(player) : null;
        int after = held == null ? food : foodAfter(food, held.nutrition());
        if (after > food) {
            ghost(context, client, player.hasStatusEffect(StatusEffects.HUNGER) ? 1 : 0, food, after, top, right);
        }
        Gfx g = Gfx.begin(context, (float) client.getWindow().getScaleFactor());
        float y = top + 9f;
        g.rect(right - ROW, y, ROW, 1f, Colors.withAlpha(Colors.NIGHT, 0.55f));
        int c = color.argb();
        if (held != null) {
            line(g, right, y, saturationAfter(saturation, held.saturation(), after), Colors.withAlpha(c, GHOST));
        }
        line(g, right, y, saturation, c);
        g.flush();
    }

    private static void line(Gfx g, int right, float y, float saturation, int color) {
        float w = ROW * saturation / FULL;
        g.rect(right - w, y, w, 1f, color);
    }

    private static void ghost(DrawContext context, MinecraftClient client, int hunger, int food, int after, int top, int right) {
        Sprite full = client.getGuiAtlasManager().getSprite(FULL_ICON[hunger]);
        Sprite half = client.getGuiAtlasManager().getSprite(HALF_ICON[hunger]);
        for (int i = 0; i < 10; i++) {
            int point = i * 2 + 1;
            if (point >= food && point <= after) {
                context.drawSprite(right - i * 8 - 9, top, 0, 9, 9, point < after ? full : half, 1f, 1f, 1f, GHOST);
            }
        }
    }
}
