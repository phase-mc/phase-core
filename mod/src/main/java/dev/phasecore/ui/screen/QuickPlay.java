package dev.phasecore.ui.screen;

import dev.phasecore.PhaseCoreClient;
import dev.phasecore.config.PhaseConfig;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.multiplayer.ConnectScreen;
import net.minecraft.client.gui.screen.world.SelectWorldScreen;
import net.minecraft.client.gui.screen.world.WorldIcon;
import net.minecraft.client.network.MultiplayerServerListPinger;
import net.minecraft.client.network.ServerAddress;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.option.ServerList;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtSizeTracker;
import net.minecraft.util.Identifier;
import net.minecraft.util.Util;
import net.minecraft.world.level.storage.LevelStorage;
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

    private final MinecraftClient client = MinecraftClient.getInstance();
    private State worldsState = State.LOADING;
    /** The newest world, kept while a reload runs so the card does not blink. */
    private LevelSummary newest;
    private WorldIcon newestIcon;
    /** The sharp cover of the offered world (phase-cover.png, cropped to a square), when the world has one. */
    private NativeImageBackedTexture coverTexture;
    /** Modified time of the cover file as last read; -1 when the file was absent. */
    private long coverStamp = -1L;
    private static final Identifier COVER_ID = Identifier.of("phase-core", "lobby/world_cover");
    /** Side of the square the cover is cut to, in texels. */
    public static final int COVER_SIDE = 256;
    private long newestDay = -1;
    private int totalWorlds = -1;
    private ServerList servers;
    private final List<String> addresses = new ArrayList<>();
    private ServerInfo pinged;
    private WorldIcon serverIcon;
    private byte[] serverFavicon;
    private MultiplayerServerListPinger pinger = new MultiplayerServerListPinger();
    private LobbyRules.Pick pick = LobbyRules.Pick.NONE;
    private boolean closed;
    /** Bumped on every load, so a late answer of an earlier load is ignored. */
    private int generation;

    public void load() {
        // the screen may come back after close(): start over with a live pinger and fresh state
        closed = false;
        generation++;
        pinger = new MultiplayerServerListPinger();
        pinged = null;
        serverFavicon = null;
        loadServers();
        loadWorlds();
    }

    private void loadWorlds() {
        worldsState = State.LOADING;
        int gen = generation;
        try {
            LevelStorage storage = client.getLevelStorage();
            LevelStorage.LevelList list = storage.getLevelList();
            if (list.isEmpty()) {
                setNewest(null);
                totalWorlds = 0;
                worldsState = State.READY;
                choose();
                return;
            }
            storage.loadSummaries(list).whenComplete((summaries, error) -> client.execute(() -> {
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
                sorted.removeIf(s -> !s.isSelectable());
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
        boolean same = newest != null && summary != null && newest.getName().equals(summary.getName());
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
            } else if (summary.getIconPath() != null) {
                // same world played again in this session: pick up a fresher cover
                loadCover(summary.getIconPath());
            }
            readDay(summary);
        }
    }

    private void closeCover() {
        if (coverTexture != null) {
            client.getTextureManager().destroyTexture(COVER_ID);
            coverTexture.close();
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
                coverTexture = new NativeImageBackedTexture(square);
                coverTexture.setFilter(true, false);
                client.getTextureManager().registerTexture(COVER_ID, coverTexture);
            }
        } catch (Exception e) {
            closeCover();
            coverStamp = -1L;
        }
    }

    private void loadWorldIcon(LevelSummary summary) {
        Path icon = summary.getIconPath();
        if (icon != null) {
            loadCover(icon);
        }
        if (icon == null || !Files.isRegularFile(icon)) {
            return;
        }
        try (InputStream in = Files.newInputStream(icon)) {
            NativeImage image = NativeImage.read(in);
            WorldIcon wi = WorldIcon.forWorld(client.getTextureManager(), summary.getName());
            wi.load(image);
            newestIcon = wi;
        } catch (Exception e) {
            // a broken icon is shown as the moon
        }
    }

    /** Day of the world from its level.dat, off the render thread. */
    private void readDay(LevelSummary summary) {
        int gen = generation;
        String name = summary.getName();
        Path file;
        try {
            file = client.getLevelStorage().getSavesDirectory().resolve(name).resolve("level.dat");
        } catch (RuntimeException e) {
            return;
        }
        CompletableFuture.supplyAsync(() -> {
            try {
                NbtCompound root = NbtIo.readCompressed(file, NbtSizeTracker.ofUnlimitedBytes());
                NbtCompound data = root.getCompound("Data");
                return data.contains("DayTime") ? PauseInfo.day(data.getLong("DayTime")) : -1L;
            } catch (Exception e) {
                return -1L;
            }
        }, Util.getIoWorkerExecutor()).thenAccept(day -> client.execute(() -> {
            if (!closed && gen == generation && newest != null && newest.getName().equals(name)) {
                newestDay = day;
            }
        }));
    }

    private void loadServers() {
        servers = new ServerList(client);
        servers.loadFile();
        addresses.clear();
        for (int i = 0; i < servers.size(); i++) {
            addresses.add(servers.get(i).address);
        }
    }

    /** Works out «Continue» once the worlds are known; pings the server it offers. */
    private void choose() {
        PhaseConfig.Lobby prefs = PhaseCoreClient.get().config().data().lobby;
        boolean hasWorld = newest != null;
        pick = LobbyRules.choose(hasWorld, hasWorld ? newest.getLastPlayed() : 0L, addresses, prefs.lastServer, prefs.lastServerAt);
        ServerInfo info = server();
        if (info != null && info != pinged) {
            pinged = info;
            serverFavicon = null;
            ping(info);
        }
    }

    private void ping(ServerInfo info) {
        if (info.getStatus() == ServerInfo.Status.PINGING) {
            return;
        }
        info.setStatus(ServerInfo.Status.PINGING);
        info.ping = -1L;
        MultiplayerServerListPinger current = pinger;
        PINGER.submit(() -> {
            try {
                current.add(info, () -> client.execute(() -> {
                    if (!closed && servers != null) {
                        servers.saveFile();
                    }
                }), () -> info.setStatus(info.protocolVersion == net.minecraft.SharedConstants.getGameVersion().getProtocolVersion()
                        ? ServerInfo.Status.SUCCESSFUL : ServerInfo.Status.INCOMPATIBLE));
            } catch (Exception e) {
                info.setStatus(ServerInfo.Status.UNREACHABLE);
            }
        });
    }

    /** Called every tick: drives the pinger and picks up the favicon of the server. */
    public void tick() {
        pinger.tick();
        ServerInfo info = pinged;
        if (info == null) {
            return;
        }
        byte[] favicon = info.getFavicon();
        if (favicon != null && !Arrays.equals(favicon, serverFavicon)) {
            serverFavicon = favicon;
            try {
                NativeImage image = NativeImage.read(favicon);
                if (serverIcon == null) {
                    serverIcon = WorldIcon.forServer(client.getTextureManager(), info.address);
                }
                serverIcon.load(image);
            } catch (Exception e) {
                serverFavicon = null;
            }
        }
    }

    public void close() {
        closed = true;
        pinger.cancel();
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
    public ServerInfo server() {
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

    public Identifier worldIcon() {
        if (coverTexture != null) {
            return COVER_ID;
        }
        return newestIcon == null ? null : newestIcon.getTextureId();
    }

    /** Side in texels of the texture {@link #worldIcon()} returns: the cover's, or the game's 64. */
    public int worldIconSide() {
        return coverTexture != null ? COVER_SIDE : 64;
    }

    public Identifier serverIcon() {
        return serverIcon == null || serverFavicon == null ? null : serverIcon.getTextureId();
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
        if (summary instanceof LevelSummary.SymlinkLevelSummary || !summary.isSelectable()) {
            client.setScreen(new SelectWorldScreen(parent));
            return;
        }
        client.createIntegratedServerLoader().start(summary.getName(), () -> client.setScreen(parent));
    }

    public void connect(Screen parent, ServerInfo info) {
        ConnectScreen.connect(parent, client, ServerAddress.parse(info.address), info, false, null);
    }

    /** Remembers a server the player has just joined, for «Continue»; worlds and LAN games are not servers here. */
    public static void remember(MinecraftClient client) {
        ServerInfo info = client.getCurrentServerEntry();
        PhaseCoreClient core = PhaseCoreClient.get();
        if (info == null || core == null || client.isIntegratedServerRunning() || info.isLocal() || info.address == null) {
            return;
        }
        PhaseConfig.Lobby lobby = core.config().data().lobby;
        lobby.lastServer = info.address;
        lobby.lastServerAt = System.currentTimeMillis();
        core.config().markDirty();
    }
}
