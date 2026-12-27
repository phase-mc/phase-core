package dev.phasecore.compat;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.SharedConstants;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.Screenshot;
import net.minecraft.client.User;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerStatusPinger;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.net.UnknownHostException;
import java.nio.file.Path;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/** Small things of the game that have another name or another shape in another Minecraft version. */
public final class GameCompat {
    private GameCompat() {
    }

    // ---- the game and its window ----------------------------------------------------------------

    /** The GLFW handle of the game window. */
    public static long window(Window window) {
        return window.getWindow();
    }

    /** The Minecraft version as the player knows it, for example 1.21.1. */
    public static String version() {
        return SharedConstants.getCurrentVersion().getName();
    }

    public static int protocol() {
        return SharedConstants.getCurrentVersion().getProtocolVersion();
    }

    /** Part of the current tick that has passed, 0..1. */
    public static float partialTick(Minecraft client) {
        return client.getTimer().getGameTimeDeltaPartialTick(false);
    }

    /** True for a session without a Microsoft account. */
    public static boolean offline(Minecraft client) {
        return client.getUser().getType() != User.Type.MSA;
    }

    /** Shows another text in a field than the one typed into it; the text itself stays. */
    public static void showAs(EditBox field, UnaryOperator<String> shown) {
        field.setFormatter((text, first) -> FormattedCharSequence.forward(shown.apply(text), Style.EMPTY));
    }

    public static void setModelPart(Options o, PlayerModelPart part, boolean on) {
        o.toggleModelPart(part, on);
    }

    public static boolean shiftDown() {
        return Screen.hasShiftDown();
    }

    /** Leaves the world or the server; a local world is saved behind the game's own message. */
    public static void leaveWorld(Minecraft client) {
        boolean singleplayer = client.isLocalServer();
        if (client.level != null) {
            client.level.disconnect();
        }
        if (singleplayer) {
            client.disconnect(new GenericMessageScreen(Component.translatable("menu.savingLevel")));
        } else {
            client.disconnect();
        }
    }

    public static void ping(ServerStatusPinger pinger, ServerData server, Runnable save, Runnable done) throws UnknownHostException {
        pinger.pingServer(server, save, done);
    }

    // ---- camera ---------------------------------------------------------------------------------

    public static Vec3 position(Camera camera) {
        return camera.getPosition();
    }

    public static Entity entity(Camera camera) {
        return camera.getEntity();
    }

    public static float yRot(Camera camera) {
        return camera.getYRot();
    }

    // ---- world ----------------------------------------------------------------------------------

    /** Phase of the moon in the sky of this world, 0 (full) to 7. */
    public static int moonPhase(Level level) {
        return level.getMoonPhase();
    }

    /** Phase of the moon at a time of the world, 0 (full) to 7. */
    public static int moonPhase(Level level, long time) {
        return level.dimensionType().moonPhase(time);
    }

    public static boolean isClientSide(Level level) {
        return level.isClientSide;
    }

    public static ResourceLocation id(ResourceKey<?> key) {
        return key.location();
    }

    public static ResourceLocation id(SoundInstance sound) {
        return sound.getLocation();
    }

    /** Day time of a saved world from the {@code Data} of its level.dat, or -1 when it has none. */
    public static long dayTime(CompoundTag root) {
        CompoundTag data = root.getCompound("Data");
        return data.contains("DayTime") ? data.getLong("DayTime") : -1L;
    }

    // ---- players --------------------------------------------------------------------------------

    public static String name(GameProfile profile) {
        return profile.getName();
    }

    public static UUID uuid(GameProfile profile) {
        return profile.getId();
    }

    public static ResourceLocation skin(AbstractClientPlayer player) {
        return player.getSkin().texture();
    }

    public static int selectedSlot(Inventory inventory) {
        return inventory.selected;
    }

    /** Share of the item's cooldown that is still left, 0..1. */
    public static float cooldown(Player player, ItemStack stack, float delta) {
        return player.getCooldowns().getCooldownPercent(stack.getItem(), delta);
    }

    // ---- images ---------------------------------------------------------------------------------

    /** A texture of an image; {@code smooth} blurs it when it is drawn larger or smaller. */
    public static DynamicTexture texture(String name, NativeImage image, boolean smooth) {
        DynamicTexture texture = new DynamicTexture(image);
        if (smooth) {
            texture.setFilter(true, false);
        }
        return texture;
    }

    /** A pixel as 0xAABBGGRR. */
    public static int pixelAbgr(NativeImage image, int x, int y) {
        return image.getPixelRGBA(x, y);
    }

    /** Hands the picture of {@code target} to {@code ready}, which owns it from then on. */
    public static void screenshot(RenderTarget target, Consumer<NativeImage> ready) {
        ready.accept(Screenshot.takeScreenshot(target));
    }

    /** The file a chat line opens on a click, or null. */
    public static Path openedFile(ClickEvent click) {
        return click != null && click.getAction() == ClickEvent.Action.OPEN_FILE ? Path.of(click.getValue()) : null;
    }
}
