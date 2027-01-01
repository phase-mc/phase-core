package dev.phasecore.compat;

import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWNativeWin32;
import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.SharedConstants;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.Screenshot;
import net.minecraft.client.User;
import net.minecraft.client.gui.components.EditBox;
//? if >=1.21 {
import net.minecraft.client.gui.screens.GenericMessageScreen;
//?} else
/*import net.minecraft.client.gui.screens.GenericDirtMessageScreen;*/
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
import net.minecraft.world.level.material.FogType;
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

    /** The display scaling of the monitor the window is on, 1 at 100 %. */
    public static float contentScale(long window) {
        float[] x = new float[1];
        float[] y = new float[1];
        GLFW.glfwGetWindowContentScale(window, x, y);
        return Math.max(x[0], y[0]);
    }

    /** The handle Windows knows the window by. */
    public static long windowsHandle(Window window) {
        return GLFWNativeWin32.glfwGetWin32Window(window(window));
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
        //? if >=1.21.4 {
        /*return client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        *///?} else if >=1.21 {
        return client.getTimer().getGameTimeDeltaPartialTick(false);
        //?} else
        /*return client.getFrameTime();*/
    }

    /** True for a game started without a sign-in token: the launcher could not reach Microsoft. */
    public static boolean offline(Minecraft client) {
        return client.getUser().getType() != User.Type.MSA;
    }

    /** Shows another text in a field than the one typed into it; the text itself stays. */
    public static void showAs(EditBox field, UnaryOperator<String> shown) {
        field.setFormatter((text, first) -> FormattedCharSequence.forward(shown.apply(text), Style.EMPTY));
    }

    public static void setModelPart(Options o, PlayerModelPart part, boolean on) {
        //? if >=1.21.4 {
        /*o.setModelPart(part, on);
        *///?} else
        o.toggleModelPart(part, on);
    }

    public static boolean shiftDown() {
        return Screen.hasShiftDown();
    }

    /** Whether the player has hidden the HUD (F1). */
    public static boolean hudHidden(Minecraft client) {
        return client.options.hideGui;
    }

    public static void hideHud(Minecraft client, boolean hidden) {
        client.options.hideGui = hidden;
    }

    /** Opens a folder in the file manager of the system. */
    public static void openFolder(Path folder) {
        Util.getPlatform().openFile(folder.toFile());
    }

    /** Leaves the world or the server; a local world is saved behind the game's own message. */
    public static void leaveWorld(Minecraft client) {
        boolean singleplayer = client.isLocalServer();
        if (client.level != null) {
            client.level.disconnect();
        }
        //? if >=1.21 {
        if (singleplayer) {
            client.disconnect(new GenericMessageScreen(Component.translatable("menu.savingLevel")));
        } else {
            client.disconnect();
        }
        //?} else {
        /*if (singleplayer) {
            client.clearLevel(new GenericDirtMessageScreen(Component.translatable("menu.savingLevel")));
        } else {
            client.clearLevel();
        }
        *///?}
    }

    public static void ping(ServerStatusPinger pinger, ServerData server, Runnable save, Runnable done) throws UnknownHostException {
        //? if >=1.21 {
        pinger.pingServer(server, save, done);
        //?} else
        /*pinger.pingServer(server, save); // ServerState sees the end of it by itself*/
    }

    // ---- camera ---------------------------------------------------------------------------------

    public static Camera camera(Minecraft client) {
        return client.gameRenderer.getMainCamera();
    }

    /** What the camera is in. */
    public static FogType fluid(Camera camera) {
        return camera.getFluidInCamera();
    }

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

    /** Time of the day as this world shows it, in ticks since its first day. */
    public static long dayTime(Level level) {
        return level.getDayTime();
    }

    /** The same time as the server tells it, also while the Atmosphere module shows another one. */
    public static long serverDayTime(Level level) {
        return level.getLevelData().getDayTime();
    }

    /** Builds every visible part of the world anew. */
    public static void rebuildWorld(Minecraft client) {
        client.levelRenderer.allChanged();
    }

    /** True when the world around the player is drawn and nothing is still being built. */
    public static boolean worldDrawn(Minecraft client) {
        //? if >=1.21 {
        return client.levelRenderer.countRenderedSections() > 10 && client.levelRenderer.hasRenderedAllSections();
        //?} else
        /*return client.levelRenderer.countRenderedChunks() > 10 && client.levelRenderer.hasRenderedAllChunks();*/
    }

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
        //? if >=1.21.5 {
        /*return root.getCompoundOrEmpty("Data").getLongOr("DayTime", -1L);
        *///?} else {
        CompoundTag data = root.getCompound("Data");
        return data.contains("DayTime") ? data.getLong("DayTime") : -1L;
        //?}
    }

    // ---- players --------------------------------------------------------------------------------

    public static String name(GameProfile profile) {
        return profile.getName();
    }

    public static UUID uuid(GameProfile profile) {
        return profile.getId();
    }

    public static ResourceLocation skin(AbstractClientPlayer player) {
        //? if >=1.21 {
        return player.getSkin().texture();
        //?} else
        /*return player.getSkinTextureLocation();*/
    }

    public static int selectedSlot(Inventory inventory) {
        //? if >=1.21.5 {
        /*return inventory.getSelectedSlot();
        *///?} else
        return inventory.selected;
    }

    /** Share of the item's cooldown that is still left, 0..1. */
    public static float cooldown(Player player, ItemStack stack, float delta) {
        return player.getCooldowns().getCooldownPercent(/*? if >=1.21.4 {*//*stack*//*?} else {*/stack.getItem()/*?}*/, delta);
    }

    // ---- images ---------------------------------------------------------------------------------

    /** A texture of an image; {@code smooth} blurs it when it is drawn larger or smaller. */
    public static DynamicTexture texture(String name, NativeImage image, boolean smooth) {
        //? if >=1.21.4 {
        /*return new PhaseTexture(name, image, smooth);
        *///?} else {
        DynamicTexture texture = new DynamicTexture(image);
        if (smooth) {
            texture.setFilter(true, false);
        }
        return texture;
        //?}
    }

    public static void register(ResourceLocation id, DynamicTexture texture) {
        Minecraft.getInstance().getTextureManager().register(id, texture);
    }

    /** Forgets a texture registered here and frees it. */
    public static void release(ResourceLocation id) {
        Minecraft.getInstance().getTextureManager().release(id);
    }

    /** A pixel as 0xAABBGGRR. */
    public static int pixelAbgr(NativeImage image, int x, int y) {
        //? if >=1.21.4 {
        /*return net.minecraft.util.ARGB.toABGR(image.getPixel(x, y));
        *///?} else
        return image.getPixelRGBA(x, y);
    }

    /** The picture the game is drawn into. */
    public static RenderTarget frame(Minecraft client) {
        return client.getMainRenderTarget();
    }

    /** Hands the picture of {@code target} to {@code ready}, which owns it from then on. */
    public static void screenshot(RenderTarget target, Consumer<NativeImage> ready) {
        //? if >=1.21.5 {
        /*Screenshot.takeScreenshot(target, ready);
        *///?} else
        ready.accept(Screenshot.takeScreenshot(target));
    }

    /** What a chat line does to open a file on a click. */
    public static ClickEvent openFile(Path file) {
        //? if >=1.21.5 {
        /*return new ClickEvent.OpenFile(file.toString());
        *///?} else
        return new ClickEvent(ClickEvent.Action.OPEN_FILE, file.toString());
    }

    /** The file a chat line opens on a click, or null. */
    public static Path openedFile(ClickEvent click) {
        //? if >=1.21.5 {
        /*return click instanceof ClickEvent.OpenFile open ? Path.of(open.path()) : null;
        *///?} else
        return click != null && click.getAction() == ClickEvent.Action.OPEN_FILE ? Path.of(click.getValue()) : null;
    }

    //? if >=1.21.4 {
    /*/^* Here every drawing sets the filter anew from the default of the texture, so that default has to be ours. ^/
    private static final class PhaseTexture extends DynamicTexture {
        PhaseTexture(String name, NativeImage image, boolean smooth) {
            super(/^? if >=1.21.5 {^//^() -> name, ^//^?}^/image);
            defaultBlur = smooth;
        }
    }
    *///?}
}
