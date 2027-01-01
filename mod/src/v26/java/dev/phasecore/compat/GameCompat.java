package dev.phasecore.compat;

//? if >=26.3 {
/*import org.lwjgl.sdl.SDLProperties;
import org.lwjgl.sdl.SDLVideo;
import com.mojang.blaze3d.Blaze3D;
*///?} else {
import org.lwjgl.glfw.GLFWNativeWin32;
import net.minecraft.util.Util;
//?}
import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.SharedConstants;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerStatusPinger;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.server.network.EventLoopGroupHolder;
import net.minecraft.util.ARGB;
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
//? if >=26.4 {
/*import java.util.HashMap;
import java.util.Map;
*///?}

/** Small things of the game that have another name or another shape in another Minecraft version. */
public final class GameCompat {
    private static final int SHORTEST_TOKEN = 64;
    //? if >=26.4
    /*private static final Map<Identifier, DynamicTexture> TEXTURES = new HashMap<>();*/

    private static boolean serverClock;

    private GameCompat() {
    }

    // ---- the game and its window ----------------------------------------------------------------

    /** The handle of the game window: SDL has it since 26.3, GLFW before. */
    public static long window(Window window) {
        return window.handle();
    }

    /** The display scaling of the monitor the window is on, 1 at 100 %. */
    public static float contentScale(long window) {
        //? if >=26.3 {
        /*return SDLVideo.SDL_GetWindowDisplayScale(window);
        *///?} else {
        float[] x = new float[1];
        float[] y = new float[1];
        org.lwjgl.glfw.GLFW.glfwGetWindowContentScale(window, x, y);
        return Math.max(x[0], y[0]);
        //?}
    }

    /** The handle Windows knows the window by. */
    public static long windowsHandle(Window window) {
        //? if >=26.3 {
        /*return SDLProperties.SDL_GetPointerProperty(SDLVideo.SDL_GetWindowProperties(window.handle()),
                SDLVideo.SDL_PROP_WINDOW_WIN32_HWND_POINTER, 0L);
        *///?} else {
        return GLFWNativeWin32.glfwGetWin32Window(window.handle());
        //?}
    }

    /** The Minecraft version as the player knows it, for example 1.21.1. */
    public static String version() {
        return SharedConstants.getCurrentVersion().name();
    }

    public static int protocol() {
        return SharedConstants.getCurrentVersion().protocolVersion();
    }

    /** Part of the current tick that has passed, 0..1. */
    public static float partialTick(Minecraft client) {
        return client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
    }

    /** True for a game started without a sign-in token (the launcher could not reach Microsoft): a short stand-in is in its place. */
    public static boolean offline(Minecraft client) {
        return client.getUser().getAccessToken().length() < SHORTEST_TOKEN;
    }

    /** Shows another text in a field than the one typed into it; the text itself stays. */
    public static void showAs(EditBox field, UnaryOperator<String> shown) {
        field.addFormatter((text, first) -> FormattedCharSequence.forward(shown.apply(text), Style.EMPTY));
    }

    public static void setModelPart(Options o, PlayerModelPart part, boolean on) {
        o.setModelPart(part, on);
    }

    public static boolean shiftDown() {
        return Minecraft.getInstance().hasShiftDown();
    }

    /** Whether the player has hidden the HUD (F1). */
    public static boolean hudHidden(Minecraft client) {
        //? if >=26.2 {
        return client.gui.hud.isHidden();
        //?} else
        /*return client.options.hideGui;*/
    }

    public static void hideHud(Minecraft client, boolean hidden) {
        //? if >=26.2 {
        if (client.gui.hud.isHidden() != hidden) {
            client.gui.hud.toggle();
        }
        //?} else
        /*client.options.hideGui = hidden;*/
    }

    /** Opens a folder in the file manager of the system. */
    public static void openFolder(Path folder) {
        //? if >=26.3 {
        /*Blaze3D.openPath(folder);
        *///?} else {
        Util.getPlatform().openPath(folder);
        //?}
    }

    /** Leaves the world or the server; a local world is saved behind the game's own message. */
    public static void leaveWorld(Minecraft client) {
        boolean singleplayer = client.isLocalServer();
        if (client.level != null) {
            client.level.disconnect(ClientLevel.DEFAULT_QUIT_MESSAGE);
        }
        if (singleplayer) {
            client.disconnectWithSavingScreen();
        } else {
            client.disconnectWithProgressScreen();
        }
    }

    public static void ping(ServerStatusPinger pinger, ServerData server, Runnable save, Runnable done) throws UnknownHostException {
        pinger.pingServer(server, save, done, EventLoopGroupHolder.remote(Minecraft.getInstance().options.useNativeTransport()));
    }

    // ---- camera ---------------------------------------------------------------------------------

    public static Camera camera(Minecraft client) {
        //? if >=26.2 {
        return client.gameRenderer.mainCamera();
        //?} else
        /*return client.gameRenderer.getMainCamera();*/
    }

    /** What the camera is in. */
    public static FogType fluid(Camera camera) {
        //? if >=26.4 {
        /*return camera.getFogType();
        *///?} else {
        return camera.getFluidInCamera();
        //?}
    }

    public static Vec3 position(Camera camera) {
        return camera.position();
    }

    public static Entity entity(Camera camera) {
        return camera.entity();
    }

    public static float yRot(Camera camera) {
        return camera.yRot();
    }

    // ---- world ----------------------------------------------------------------------------------

    /** Time of the day as this world shows it, in ticks since its first day. */
    public static long dayTime(Level level) {
        return level.getDefaultClockTime();
    }

    /** The same time as the server tells it, also while the Atmosphere module shows another one. */
    public static long serverDayTime(Level level) {
        serverClock = true;
        try {
            return level.getDefaultClockTime();
        } finally {
            serverClock = false;
        }
    }

    /** True while the time of the server is asked for. */
    public static boolean serverClock() {
        return serverClock;
    }

    /** Builds every visible part of the world anew. */
    public static void rebuildWorld(Minecraft client) {
        //? if >=26.2 {
        client.levelExtractor.allChanged();
        //?} else
        /*client.levelRenderer.allChanged();*/
    }

    /** True when the world around the player is drawn and nothing is still being built. */
    public static boolean worldDrawn(Minecraft client) {
        //? if >=26.2 {
        return client.levelExtractor.countRenderedSections() > 10 && client.levelRenderer.hasRenderedAllSections();
        //?} else
        /*return client.levelRenderer.countRenderedSections() > 10 && client.levelRenderer.hasRenderedAllSections();*/
    }

    /** Phase of the moon in the sky of this world, 0 (full) to 7. */
    public static int moonPhase(Level level) {
        return moonPhase(level, dayTime(level));
    }

    /** Phase of the moon at a time of the world, 0 (full) to 7. */
    public static int moonPhase(Level level, long time) {
        return (int) Math.floorMod(Math.floorDiv(time, 24000L), 8L);
    }

    public static boolean isClientSide(Level level) {
        return level.isClientSide();
    }

    public static Identifier id(ResourceKey<?> key) {
        return key.identifier();
    }

    public static Identifier id(SoundInstance sound) {
        return sound.getIdentifier();
    }

    /** Day time of a saved world from the {@code Data} of its level.dat, or -1 when it has none. */
    public static long dayTime(CompoundTag root) {
        return root.getCompoundOrEmpty("Data").getLongOr("DayTime", -1L);
    }

    // ---- players --------------------------------------------------------------------------------

    public static String name(GameProfile profile) {
        return profile.name();
    }

    public static UUID uuid(GameProfile profile) {
        return profile.id();
    }

    public static Identifier skin(AbstractClientPlayer player) {
        return player.getSkin().body().texturePath();
    }

    public static int selectedSlot(Inventory inventory) {
        return inventory.getSelectedSlot();
    }

    /** Share of the item's cooldown that is still left, 0..1. */
    public static float cooldown(Player player, ItemStack stack, float delta) {
        return player.getCooldowns().getCooldownPercent(stack, delta);
    }

    // ---- images ---------------------------------------------------------------------------------

    /** A texture of an image; {@code smooth} blurs it when it is drawn larger or smaller. */
    public static DynamicTexture texture(String name, NativeImage image, boolean smooth) {
        return DynamicTexture.of(name, image, smooth);
    }

    public static void register(Identifier id, DynamicTexture texture) {
        //? if >=26.4 {
        /*DynamicTexture old = TEXTURES.put(id, texture);
        Minecraft.getInstance().getTextureManager().registerProvider(id, texture);
        if (old != null) {
            old.close();
        }
        *///?} else {
        Minecraft.getInstance().getTextureManager().register(id, texture);
        //?}
    }

    /** Forgets a texture registered here and frees it. */
    public static void release(Identifier id) {
        Minecraft.getInstance().getTextureManager().release(id);
        //? if >=26.4 {
        /*DynamicTexture texture = TEXTURES.remove(id);
        if (texture != null) {
            texture.close();
        }
        *///?}
    }

    /** A pixel as 0xAABBGGRR. */
    public static int pixelAbgr(NativeImage image, int x, int y) {
        return ARGB.toABGR(image.getPixel(x, y));
    }

    /** The picture the game is drawn into. */
    public static RenderTarget frame(Minecraft client) {
        //? if >=26.2 {
        return client.gameRenderer.mainRenderTarget();
        //?} else
        /*return client.getMainRenderTarget();*/
    }

    /** Hands the picture of {@code target} to {@code ready}, which owns it from then on. */
    public static void screenshot(RenderTarget target, Consumer<NativeImage> ready) {
        Screenshot.takeScreenshot(target, ready);
    }

    /** What a chat line does to open a file on a click. */
    public static ClickEvent openFile(Path file) {
        return new ClickEvent.OpenFile(file.toString());
    }

    /** The file a chat line opens on a click, or null. */
    public static Path openedFile(ClickEvent click) {
        return click instanceof ClickEvent.OpenFile open ? Path.of(open.path()) : null;
    }
}
