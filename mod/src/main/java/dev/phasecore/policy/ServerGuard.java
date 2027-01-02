package dev.phasecore.policy;

import dev.phasecore.compat.ServerState;
import dev.phasecore.hud.Notices;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.ModuleManager;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.Setting;
import dev.phasecore.ui.render.Txt;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ServerData;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

/**
 * Applies the {@link ServerPolicy} to live modules. The decision is made when a world is joined (a proxy
 * switch and a transfer join again), never per frame; the player's own switches stay as they are.
 */
public final class ServerGuard {
    private static final Logger LOGGER = LoggerFactory.getLogger("phase-core");
    private static final String RULES = "/assets/phase-core/policy/servers.json";
    /** Modules that show what reduced debug info hides. */
    private static final List<String> DEBUG_INFO = List.of(ModuleIds.COORDINATES, ModuleIds.HITBOX, ModuleIds.WAYPOINTS,
            ModuleIds.CHEST_MEMORY);
    private static final double NOTICE_MS = 4000;

    private static final ServerSession SESSION = new ServerSession();

    private final ModuleManager modules;
    private final ServerPolicy policy;
    private Set<String> blocked = Set.of();
    private boolean hiddenInfo;
    private boolean noticeDue;

    public ServerGuard(ModuleManager modules) {
        this(modules, bundled());
    }

    ServerGuard(ModuleManager modules, ServerPolicy policy) {
        this.modules = modules;
        this.policy = policy;
    }

    private static ServerPolicy bundled() {
        try (InputStream in = ServerGuard.class.getResourceAsStream(RULES)) {
            if (in != null) {
                return ServerPolicy.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        } catch (IOException | IllegalArgumentException e) {
            LOGGER.error("Server rules are not readable", e);
        }
        return ServerPolicy.EMPTY;
    }

    /** Called by the connect screen with the address it is about to open. */
    public static void connecting(String address) {
        SESSION.connecting(address);
    }

    public void register() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> join(handler, client));
    }

    private void join(ClientPacketListener handler, Minecraft client) {
        ServerData info = handler.getServerData();
        boolean own = client.hasSingleplayerServer();
        boolean fresh = SESSION.joined(handler.getConnection(), !own && (info == null || !ServerState.realm(info)));
        InetAddress remote = handler.getConnection().getRemoteAddress() instanceof InetSocketAddress a ? a.getAddress() : null;
        apply(own ? Where.OWN_WORLD : new Where(false, info != null && info.isLan(), SESSION.host(),
                info == null ? null : info.ip, remote));
        noticeDue |= fresh && !blocked.isEmpty();
    }

    /** Sets or lifts the server block of every module the policy knows. */
    void apply(Where where) {
        blocked = policy.blocked(where);
        for (String feature : policy.features()) {
            modules.find(feature).ifPresent(m -> m.setBlocked(reason(feature)));
            Setting<?> part = part(feature);
            if (part != null) {
                part.setBlocked(blocked.contains(feature) ? BlockReason.SERVER : null);
            }
        }
    }

    /** A module may be held back by the rules and by hidden debug info at once; lifting one leaves the other. */
    private BlockReason reason(String id) {
        return blocked.contains(id) ? BlockReason.SERVER : hiddenInfo && DEBUG_INFO.contains(id) ? BlockReason.HIDDEN_INFO : null;
    }

    /** A rule may name one setting of a module, as in {@code target_hud.ring}. */
    private Setting<?> part(String feature) {
        int dot = feature.indexOf('.');
        Module module = dot < 0 ? null : modules.find(feature.substring(0, dot)).orElse(null);
        if (module != null) {
            for (Setting<?> s : module.settings()) {
                if (s.id().equals(feature.substring(dot + 1))) {
                    return s;
                }
            }
        }
        return null;
    }

    void setHiddenInfo(boolean hidden) {
        if (hidden == hiddenInfo) {
            return;
        }
        hiddenInfo = hidden;
        for (String id : DEBUG_INFO) {
            modules.find(id).ifPresent(m -> m.setBlocked(reason(id)));
        }
    }

    /** Whether a feature of the rules has to stay off here. */
    boolean isBlocked(String feature) {
        return blocked.contains(feature);
    }

    public void tick(Minecraft client) {
        if (client.level == null) {
            // between worlds nothing is blocked; joining decides again
            if (!blocked.isEmpty()) {
                apply(Where.OWN_WORLD);
            }
            setHiddenInfo(false);
            return;
        }
        if (client.player == null) {
            return;
        }
        setHiddenInfo(client.player.isReducedDebugInfo());
        if (noticeDue && client.screen == null) {
            noticeDue = false;
            notice();
        }
    }

    /** One short notice per join, and only about modules the player actually uses. */
    private void notice() {
        StringBuilder names = new StringBuilder();
        for (String feature : blocked) {
            int dot = feature.indexOf('.');
            Module module = modules.find(dot < 0 ? feature : feature.substring(0, dot)).orElse(null);
            if (module == null || !module.isEnabled()) {
                continue;
            }
            if (dot < 0) {
                names.append(names.isEmpty() ? "" : ", ").append(Txt.tr(module.nameKey()));
            } else if (part(feature) instanceof BoolSetting option && option.on()) {
                names.append(names.isEmpty() ? "" : ", ").append(Txt.tr(module.nameKey())).append(": ").append(Txt.tr(option.nameKey()));
            }
        }
        if (!names.isEmpty()) {
            Notices.show(Notices.Kind.BLOCKED, Txt.tr("phase-core.blocked.notice", names.toString()), NOTICE_MS);
        }
    }
}
