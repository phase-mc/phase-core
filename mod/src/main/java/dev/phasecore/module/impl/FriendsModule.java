package dev.phasecore.module.impl;

import dev.phasecore.combat.FriendList;
import dev.phasecore.hud.Notices;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.ChoiceSetting;
import dev.phasecore.module.setting.ColorSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.hit.EntityHitResult;
import org.lwjgl.glfw.GLFW;

/**
 * Friends: players marked by a click of the middle mouse button (or a side button) or by name in the Pult. They get
 * their own colour in the hitboxes, the target card and the target mark, may be left out of targeting, and whoever
 * a friend just hit gets a quiet mark of the friend's colour. Everything stays on this computer.
 */
public final class FriendsModule extends Module {
    private static final int[] SWATCHES = {Colors.MINT, Colors.OK, Colors.ICE, Colors.MOONLIGHT, Colors.BONE, Colors.SUN, Colors.CORAL};

    private final FriendList list = new FriendList();

    private final ColorSetting color = add(ColorSetting.themed("friend_color", Colors.MINT, SWATCHES));
    private final ChoiceSetting button = add(new ChoiceSetting("friend_button", "middle", "middle", "back", "forward", "off"));
    public final BoolSetting skip = add(new BoolSetting("friend_skip", true));
    /** The server rules know this option as {@code friends.friend_marks}. */
    public final BoolSetting marks = add(new BoolSetting("friend_marks", true));
    private final FloatSetting keep = add(new FloatSetting("friend_mark_time", 4f, 2f, 8f, 0.5f, FloatSetting.Format.NUMBER));

    public FriendsModule() {
        super(ModuleIds.FRIENDS, ModuleCategory.COMBAT, true);
        keep.visibleWhen(marks::on);
    }

    public FriendList list() {
        return list;
    }

    public int color() {
        return color.argb();
    }

    /** How long a friend's hit keeps its mark, ms. */
    public double markMillis() {
        return keep.value() * 1000.0;
    }

    /** Whether this entity is a player on the list. Allocates nothing. */
    public boolean isFriend(Entity entity) {
        return isActive() && entity instanceof PlayerEntity p && list.size() > 0
                && list.contains(p.getGameProfile().getName(), p.getUuid());
    }

    /** Friends left out of the target mark and the target card. */
    public boolean skipped(Entity entity) {
        return skip.on() && isFriend(entity);
    }

    /** The GLFW mouse button that adds and removes friends, or -1. */
    public int mouseButton() {
        return switch (button.get()) {
            case "middle" -> GLFW.GLFW_MOUSE_BUTTON_MIDDLE;
            case "back" -> GLFW.GLFW_MOUSE_BUTTON_4;
            case "forward" -> GLFW.GLFW_MOUSE_BUTTON_5;
            default -> -1;
        };
    }

    /** A mouse button in game: the player under the crosshair joins or leaves the list. Returns true when used. */
    public boolean click(MinecraftClient client, int glfwButton) {
        if (!isActive() || glfwButton != mouseButton() || client.player == null
                || !(client.crosshairTarget instanceof EntityHitResult hit) || !(hit.getEntity() instanceof PlayerEntity p)
                || p == client.player) {
            return false;
        }
        String name = p.getGameProfile().getName();
        if (!FriendList.validName(name)) {
            Notices.show(Notices.Kind.WARN, Txt.tr("phase-core.friends.bad_name"), 1800);
            return true;
        }
        boolean friend = list.toggle(name, p.getUuid());
        Notices.show(friend ? Notices.Kind.ON : Notices.Kind.OFF,
                Txt.tr(friend ? "phase-core.friends.added" : "phase-core.friends.removed", name), 1800);
        return true;
    }
}
