package dev.phasecore.ui.screen;

import com.mojang.blaze3d.platform.NativeImage;
import dev.phasecore.PhaseCoreClient;
import dev.phasecore.compat.GameCompat;
import dev.phasecore.compat.ServerState;
import dev.phasecore.config.PhaseConfig;
import dev.phasecore.ui.render.Txt;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.FaviconTexture;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;
import net.minecraft.client.multiplayer.ServerStatusPinger;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.LevelSummary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Data behind the lobby: the worlds (newest first) and the servers of servers.dat, what «Continue» offers
 * ({@link LobbyRules#choose}), its icon, the day of the world and the live ping of the server.
 */
public final class QuickPlay {
    private static final Logger LOGGER = LoggerFactory.getLogger("phase-core");
    private static final ExecutorService PINGER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Phase Core server ping");
        t.setDaemon(true);
        return t;
    });

    public enum State { LOADING, READY, ERROR }

    private final Minecraft client = Minecraft.getInstance();
    private State worldsState = State.LOADING;
    /** The newest world, kept while a reload runs so the card does not blink. */
    private LevelSummary newest;
    private FaviconTexture newestIcon;
    /** The sharp cover of the offered world (phase-cover.png, cropped to a square), when the world has one. */
    private DynamicTexture coverTexture;
    /** Modified time of the cover file as last read; -1 when the file was absent. */
    private long coverStamp = -1L;
    private static final ResourceLocation COVER_ID = ResourceLocation.fromNamespaceAndPath("phase-core", "lobby/world_cover");
    /** Side of the square the cover is cut to, in texels. */
    public static final int COVER_SIDE = 256;
    private long newestDay = -1;
    private int totalWorlds = -1;
    private ServerList servers;
    private final List<String> addresses = new ArrayList<>();
    private ServerData pinged;
    private FaviconTexture serverIcon;
    private byte[] serverFavicon;
    private ServerStatusPinger pinger = new ServerStatusPinger();
    private LobbyRules.Pick pick = LobbyRules.Pick.NONE;
    private boolean closed;
    /** Bumped on every load, so a late answer of an earlier load is ignored. */
    private int generation;

    public void load() {
        // the screen may come back after close(): start over with a live pinger and fresh state
        closed = false;
        generation++;
        pinger = new ServerStatusPinger();
        pinged = null;
        serverFavicon = null;
        loadServers();
        loadWorlds();
    }

    private void loadWorlds() {
        worldsState = State.LOADING;
        int gen = generation;
        try {
            LevelStorageSource storage = client.getLevelSource();
            LevelStorageSource.LevelCandidates list = storage.findLevelCandidates();
            if (list.isEmpty()) {
                setNewest(null);
                totalWorlds = 0;
                worldsState = State.READY;
                choose();
                return;
            }
            storage.loadLevelSummaries(list).whenComplete((summaries, error) -> client.execute(() -> {
                if (closed || gen != generation) {
                    return;
                }
                if (error != null || summaries == null) {
                    LOGGER.warn("Phase Core: could not read worlds", error);
                    worldsState = State.ERROR;
                    choose();
                    return;
                }
                List<LevelSummary> sorted = new ArrayList<>(summaries);
                sorted.removeIf(s -> !opens(s));
                // newest first: LevelSummary sorts by last played, latest first
                sorted.sort(null);
                totalWorlds = sorted.size();
                setNewest(sorted.isEmpty() ? null : sorted.get(0));
                worldsState = State.READY;
                choose();
            }));
        } catch (Exception e) {
            LOGGER.warn("Phase Core: could not list worlds", e);
            worldsState = State.ERROR;
            choose();
        }
    }

    private void setNewest(LevelSummary summary) {
        boolean same = newest != null && summary != null && newest.getLevelId().equals(summary.getLevelId());
        newest = summary;
        if (!same) {
            newestDay = -1;
            if (newestIcon != null) {
                newestIcon.close();
                newestIcon = null;
            }
            closeCover();
            coverStamp = -1L;
        }
        if (summary != null) {
            if (newestIcon == null) {
                loadWorldIcon(summary);
            } else if (summary.getIcon() != null) {
                // same world played again in this session: pick up a fresher cover
                loadCover(summary.getIcon());
            }
            readDay(summary);
        }
    }

    private void closeCover() {
        if (coverTexture != null) {
            GameCompat.release(COVER_ID);
            coverTexture = null;
        }
    }

    /** phase-cover.png of the world: a plain file up to 1 MiB with the PNG signature, cut to a centred square. */
    private void loadCover(Path icon) {
        Path cover = icon.resolveSibling("phase-cover.png");
        try {
            long stamp = -1L;
            if (Files.isRegularFile(cover, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                stamp = Files.getLastModifiedTime(cover, java.nio.file.LinkOption.NOFOLLOW_LINKS).toMillis();
            }
            if (stamp == coverStamp) {
                return;
            }
            coverStamp = stamp;
            if (stamp < 0L) {
                closeCover();
                return;
            }
            if (Files.size(cover) > 1024L * 1024L) {
                closeCover();
                return;
            }
            byte[] bytes = Files.readAllBytes(cover);
            if (bytes.length < 8 || (bytes[0] & 0xFF) != 0x89 || bytes[1] != 'P' || bytes[2] != 'N' || bytes[3] != 'G') {
                closeCover();
                return;
            }
            try (NativeImage source = NativeImage.read(new java.io.ByteArrayInputStream(bytes))) {
                int side = Math.min(source.getWidth(), source.getHeight());
                if (side < 16) {
                    closeCover();
                    return;
                }
                NativeImage square = new NativeImage(COVER_SIDE, COVER_SIDE, false);
                try {
                    source.resizeSubRectTo((source.getWidth() - side) / 2, (source.getHeight() - side) / 2, side, side, square);
                } catch (RuntimeException e) {
                    square.close();
                    throw e;
                }
                closeCover();
                coverTexture = GameCompat.texture("Phase Core world cover", square, true);
                GameCompat.register(COVER_ID, coverTexture);
            }
        } catch (Exception e) {
            closeCover();
            coverStamp = -1L;
        }
    }

    private void loadWorldIcon(LevelSummary summary) {
        Path icon = summary.getIcon();
        if (icon != null) {
            loadCover(icon);
        }
        if (icon == null || !Files.isRegularFile(icon)) {
            return;
        }
        try (InputStream in = Files.newInputStream(icon)) {
            NativeImage image = NativeImage.read(in);
            FaviconTexture wi = FaviconTexture.forWorld(client.getTextureManager(), summary.getLevelId());
            wi.upload(image);
            newestIcon = wi;
        } catch (Exception e) {
            // a broken icon is shown as the moon
        }
    }

    /** Day of the world from its level.dat, off the render thread. */
    private void readDay(LevelSummary summary) {
        int gen = generation;
        String name = summary.getLevelId();
        Path file;
        try {
            file = client.getLevelSource().getBaseDir().resolve(name).resolve("level.dat");
        } catch (RuntimeException e) {
            return;
        }
        CompletableFuture.supplyAsync(() -> {
            try {
                //? if >=1.21 {
                CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
                //?} else {
                /*CompoundTag root = NbtIo.readCompressed(file.toFile());
                *///?}
                long time = GameCompat.dayTime(root);
                return time < 0L ? -1L : PauseInfo.day(time);
            } catch (Exception e) {
                return -1L;
            }
        }, Util.ioPool()).thenAccept(day -> client.execute(() -> {
            if (!closed && gen == generation && newest != null && newest.getLevelId().equals(name)) {
                newestDay = day;
            }
        }));
    }

    private void loadServers() {
        servers = new ServerList(client);
        servers.load();
        addresses.clear();
        for (int i = 0; i < servers.size(); i++) {
            addresses.add(servers.get(i).ip);
        }
    }

    /** Works out «Continue» once the worlds are known; pings the server it offers. */
    private void choose() {
        PhaseConfig.Lobby prefs = PhaseCoreClient.get().config().data().lobby;
        boolean hasWorld = newest != null;
        pick = LobbyRules.choose(hasWorld, hasWorld ? newest.getLastPlayed() : 0L, addresses, prefs.lastServer, prefs.lastServerAt);
        ServerData info = server();
        if (info != null && info != pinged) {
            pinged = info;
            serverFavicon = null;
            ping(info);
        }
    }

    private void ping(ServerData info) {
        if (ServerState.of(info) == ServerState.PINGING) {
            return;
        }
        ServerState.PINGING.set(info);
        info.ping = -1L;
        ServerStatusPinger current = pinger;
        PINGER.submit(() -> {
            try {
                GameCompat.ping(current, info, () -> client.execute(() -> {
                    if (!closed && servers != null) {
                        servers.save();
                    }
                }), () -> (info.protocol == GameCompat.protocol()
                        ? ServerState.ONLINE : ServerState.INCOMPATIBLE).set(info));
            } catch (Exception e) {
                ServerState.UNREACHABLE.set(info);
            }
        });
    }

    /** Called every tick: drives the pinger and picks up the favicon of the server. */
    public void tick() {
        pinger.tick();
        ServerData info = pinged;
        if (info == null) {
            return;
        }
        byte[] favicon = info.getIconBytes();
        if (favicon != null && !Arrays.equals(favicon, serverFavicon)) {
            serverFavicon = favicon;
            try {
                NativeImage image = NativeImage.read(favicon);
                if (serverIcon == null) {
                    serverIcon = FaviconTexture.forServer(client.getTextureManager(), info.ip);
                }
                serverIcon.upload(image);
            } catch (Exception e) {
                serverFavicon = null;
            }
        }
    }

    public void close() {
        closed = true;
        pinger.removeAll();
        if (newestIcon != null) {
            newestIcon.close();
            newestIcon = null;
        }
        closeCover();
        if (serverIcon != null) {
            serverIcon.close();
            serverIcon = null;
        }
        serverFavicon = null;
    }

    // ---- what the lobby reads -------------------------------------------------------------------

    public State worldsState() {
        return worldsState;
    }

    public LobbyRules.Pick pick() {
        return pick;
    }

    /** The world «Continue» offers (the newest one), or null. */
    public LevelSummary world() {
        return pick.kind() == LobbyRules.Kind.WORLD ? newest : null;
    }

    /** The server «Continue» offers, or null. */
    public ServerData server() {
        if (pick.kind() != LobbyRules.Kind.SERVER || servers == null || pick.server() >= servers.size()) {
            return null;
        }
        return servers.get(pick.server());
    }

    /** Day of the offered world, or -1 while unknown. */
    public long worldDay() {
        return newestDay;
    }

    /** Selectable worlds; -1 while they load. */
    public int totalWorlds() {
        return totalWorlds;
    }

    public int totalServers() {
        return addresses.size();
    }

    public ResourceLocation worldIcon() {
        if (coverTexture != null) {
            return COVER_ID;
        }
        return newestIcon == null ? null : newestIcon.textureLocation();
    }

    /** Side in texels of the texture {@link #worldIcon()} returns: the cover's, or the game's 64. */
    public int worldIconSide() {
        return coverTexture != null ? COVER_SIDE : 64;
    }

    public ResourceLocation serverIcon() {
        return serverIcon == null || serverFavicon == null ? null : serverIcon.textureLocation();
    }

    /** «2 hours ago», or the date once it is more than a month ago. */
    public static String ago(long then) {
        LobbyRules.Ago ago = LobbyRules.ago(System.currentTimeMillis(), then);
        boolean ru = russian();
        return switch (ago.unit()) {
            case NOW -> Txt.tr("phase-core.ago.now");
            case MINUTES -> Txt.tr("phase-core.ago.minutes." + LobbyRules.plural(ru, ago.count()), ago.count());
            case HOURS -> Txt.tr("phase-core.ago.hours." + LobbyRules.plural(ru, ago.count()), ago.count());
            case DAYS -> Txt.tr("phase-core.ago.days." + LobbyRules.plural(ru, ago.count()), ago.count());
            case DATE -> DateFormat.getDateInstance(DateFormat.MEDIUM, ru ? Locale.forLanguageTag("ru") : Locale.ENGLISH)
                    .format(new Date(then));
        };
    }

    public static boolean russian() {
        return Txt.tr("phase-core.locale").equals("ru");
    }

    public void play(Screen parent, LevelSummary summary) {
        if (summary instanceof LevelSummary.SymlinkLevelSummary || !opens(summary) || asksFirst(summary)) {
            client.setScreen(new SelectWorldScreen(parent));
            return;
        }
        //? if >=1.21 {
        client.createWorldOpenFlows().openWorld(summary.getLevelId(), () -> client.setScreen(parent));
        //?} else {
        /*client.createWorldOpenFlows().loadLevel(parent, summary.getLevelId());
        *///?}
    }

    private static boolean opens(LevelSummary summary) {
        //? if >=1.21 {
        return summary.primaryActionActive();
        //?} else {
        /*return !summary.isDisabled();
        *///?}
    }

    /** Before 1.21 only the list of worlds offers a backup and warns about a world of a newer game. */
    private static boolean asksFirst(LevelSummary summary) {
        //? if >=1.21 {
        return false;
        //?} else {
        /*return summary.backupStatus().shouldBackup() || summary.askToOpenWorld();
        *///?}
    }

    public void connect(Screen parent, ServerData info) {
        //? if >=1.21 {
        ConnectScreen.startConnecting(parent, client, ServerAddress.parseString(info.ip), info, false, null);
        //?} else {
        /*ConnectScreen.startConnecting(parent, client, ServerAddress.parseString(info.ip), info, false);
        *///?}
    }

    /** Remembers a server the player has just joined, for «Continue»; worlds and LAN games are not servers here. */
    public static void remember(Minecraft client) {
        ServerData info = client.getCurrentServer();
        PhaseCoreClient core = PhaseCoreClient.get();
        if (info == null || core == null || client.hasSingleplayerServer() || info.isLan() || info.ip == null) {
            return;
        }
        PhaseConfig.Lobby lobby = core.config().data().lobby;
        lobby.lastServer = info.ip;
        lobby.lastServerAt = System.currentTimeMillis();
        core.config().markDirty();
    }
}
