package dev.phasecore.policy;

import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.ModuleManager;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.visual.TargetHud;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerPolicyTest {
    private static final ServerPolicy POLICY = ServerPolicy.parse(
            "{\"features\":{\"freelook\":[\"example.net\",\"Arena.Example.org.\"],\"target_hud.ring\":[\"example.net\"]}}");
    private static final Set<String> ALL = Set.of("freelook", "target_hud.ring");

    static final class Probe extends Module {
        int on;
        int off;

        Probe(String id, boolean enabled) {
            super(id, ModuleCategory.UTILITIES, enabled);
        }

        @Override
        protected void onEnable() {
            on++;
        }

        @Override
        protected void onDisable() {
            off++;
        }
    }

    private static InetAddress ip(String literal) throws Exception {
        return InetAddress.getByName(literal);
    }

    private static Where remote(String host, String listed, String ip) throws Exception {
        return new Where(false, false, host, listed, ip == null ? null : ip(ip));
    }

    @Test
    void ownWorldAllowsEverything() throws Exception {
        assertTrue(POLICY.blocked(Where.OWN_WORLD).isEmpty());
        // the host of a LAN world runs the integrated server, whatever the stale server entry says
        assertTrue(POLICY.blocked(new Where(true, false, "example.net", "example.net", ip("203.0.113.5"))).isEmpty());
    }

    @Test
    void lanGuestsAreNeverTreatedAsUnknown() throws Exception {
        assertTrue(POLICY.blocked(remote("127.0.0.1", "127.0.0.1:25565", "127.0.0.1")).isEmpty());
        assertTrue(POLICY.blocked(remote("localhost", "localhost", null)).isEmpty());
        assertTrue(POLICY.blocked(remote(null, null, "127.0.0.1")).isEmpty());
        assertTrue(POLICY.blocked(remote(null, null, "::1")).isEmpty());
        assertTrue(POLICY.blocked(remote("[::1]:25565", null, null)).isEmpty());
        assertTrue(POLICY.blocked(new Where(false, true, null, null, null)).isEmpty());
        for (String home : new String[]{"10.1.2.3", "172.16.0.9", "172.31.255.1", "192.168.1.40", "169.254.3.3", "fd12::7", "fe80::1"}) {
            assertTrue(POLICY.blocked(remote(null, null, home)).isEmpty(), home);
        }
    }

    @Test
    void listedDomainsAndSubdomainsAreBlocked() throws Exception {
        assertEquals(ALL, POLICY.blocked(remote("example.net", "example.net", "203.0.113.5")));
        assertEquals(ALL, POLICY.blocked(remote("MC.Example.NET.", null, "203.0.113.5")));
        assertEquals(ALL, POLICY.blocked(remote(null, "mc.example.net:25570", "203.0.113.5")));
        assertEquals(Set.of("freelook"), POLICY.blocked(remote("eu.arena.example.org", null, "203.0.113.5")));
    }

    @Test
    void lookalikeDomainsAreNotBlocked() throws Exception {
        for (String host : new String[]{"notexample.net", "example.net.evil.com", "example.com", "net", "xample.net"}) {
            assertTrue(POLICY.blocked(remote(host, host, "203.0.113.5")).isEmpty(), host);
        }
    }

    @Test
    void transferUsesTheRealAddress() throws Exception {
        // the old entry is allowed, the transfer leads to a listed server
        assertEquals(ALL, POLICY.blocked(remote("play.example.net", "friends.example.com", "203.0.113.5")));
        // a LAN entry left over from before the transfer does not open a listed server
        assertEquals(ALL, POLICY.blocked(new Where(false, true, "play.example.net", "192.168.1.5", ip("203.0.113.5"))));
    }

    @Test
    void unknownRemoteServerBlocksListedFeaturesOnly() throws Exception {
        assertEquals(ALL, POLICY.blocked(remote(null, null, null)));
        assertEquals(ALL, POLICY.blocked(remote("", "  ", null)));
        assertTrue(POLICY.blocked(remote(null, null, "203.0.113.5")).isEmpty());
        assertTrue(POLICY.blocked(remote("play.example.com", null, null)).isEmpty());
    }

    @Test
    void hostsAreNormalized() {
        assertEquals("mc.example.net", Hosts.normalize("  MC.Example.net.:25565 ".replace(".:", ":")));
        assertEquals("example.net", Hosts.normalize("example.net."));
        assertEquals("::1", Hosts.normalize("[::1]:25565"));
        assertEquals("fd00::2", Hosts.normalize("FD00::2"));
        assertEquals("xn--e1afmkfd.xn--p1ai", Hosts.normalize("Пример.рф"));
        assertEquals("", Hosts.normalize(null));
        assertFalse(Hosts.isLocal("172.32.0.1"));
        assertFalse(Hosts.isLocal("8.8.8.8"));
        assertFalse(Hosts.isLocal("localhost.example.net"));
        assertNull(Hosts.literal("example.net"));
    }

    @Test
    void sessionKeepsTheAddressOfItsConnection() {
        ServerSession session = new ServerSession();
        Object first = new Object();
        session.connecting("a.example.com");
        assertTrue(session.joined(first, true));
        assertEquals("a.example.com", session.host());
        // a proxy switch joins again over the same connection
        assertFalse(session.joined(first, true));
        assertEquals("a.example.com", session.host());
        // a transfer opens a new one
        session.connecting("b.example.net");
        Object second = new Object();
        assertTrue(session.joined(second, true));
        assertEquals("b.example.net", session.host());
        // a connection without the connect screen has no name, even after a cancelled attempt
        session.connecting("c.example.net");
        assertTrue(session.joined(new Object(), false));
        assertNull(session.host());
    }

    @Test
    void blockKeepsThePlayersChoice() throws Exception {
        ModuleManager modules = new ModuleManager();
        Probe freelook = modules.register(new Probe("freelook", true));
        Probe other = modules.register(new Probe("zoom", true));
        ServerGuard guard = new ServerGuard(modules, POLICY);

        guard.apply(remote("example.net", null, "203.0.113.5"));
        assertTrue(freelook.isEnabled());
        assertFalse(freelook.isActive());
        assertEquals(BlockReason.SERVER, freelook.blocked());
        assertEquals(1, freelook.off);
        assertTrue(guard.isBlocked("target_hud.ring"));
        assertTrue(other.isActive());

        // switching while blocked changes only the intent
        freelook.toggle();
        freelook.toggle();
        assertEquals(1, freelook.off);
        assertEquals(0, freelook.on);
        assertEquals(Boolean.TRUE, modules.states().get("freelook"));

        guard.apply(Where.OWN_WORLD);
        assertTrue(freelook.isActive());
        assertNull(freelook.blocked());
        assertEquals(1, freelook.on);
        assertFalse(guard.isBlocked("target_hud.ring"));
    }

    /** Hidden debug info and the rules of the server hold a module back on their own. */
    @Test
    void liftingOneBlockLeavesTheOther() throws Exception {
        ModuleManager modules = new ModuleManager();
        Probe marks = modules.register(new Probe(ModuleIds.WAYPOINTS, true));
        ServerGuard guard = new ServerGuard(modules, ServerPolicy.parse("{\"features\":{\"waypoints\":[\"example.net\"]}}"));
        guard.apply(remote("example.net", null, "203.0.113.5"));
        guard.setHiddenInfo(true);
        assertEquals(BlockReason.SERVER, marks.blocked());
        guard.setHiddenInfo(false);
        assertEquals(BlockReason.SERVER, marks.blocked());
        guard.setHiddenInfo(true);
        // a proxy leads to an allowed server that still hides the coordinates
        guard.apply(remote("example.com", null, "203.0.113.5"));
        assertEquals(BlockReason.HIDDEN_INFO, marks.blocked());
        guard.setHiddenInfo(false);
        assertNull(marks.blocked());
    }

    /** A rule with a dot holds back one option; the card itself keeps working. */
    @Test
    void ringIsHeldBackWithoutTheCard() throws Exception {
        ModuleManager modules = new ModuleManager();
        TargetHud card = modules.register(new TargetHud());
        card.setEnabled(true);
        BoolSetting ring = card.settings().stream().filter(s -> s.id().equals("ring")).map(s -> (BoolSetting) s).findFirst().orElseThrow();
        ring.set(true);
        ServerGuard guard = new ServerGuard(modules, POLICY);
        guard.apply(remote("example.net", null, "203.0.113.5"));
        assertTrue(card.isActive());
        assertTrue(ring.on(), "the player's choice stays");
        assertFalse(ring.active());
        guard.apply(Where.OWN_WORLD);
        assertTrue(ring.active());
    }

    @Test
    void reducedDebugInfoHidesCoordinates() {
        ModuleManager modules = new ModuleManager();
        Probe coordinates = modules.register(new Probe(ModuleIds.COORDINATES, true));
        ServerGuard guard = new ServerGuard(modules, POLICY);
        guard.setHiddenInfo(true);
        assertEquals(BlockReason.HIDDEN_INFO, coordinates.blocked());
        guard.apply(Where.OWN_WORLD);
        assertFalse(coordinates.isActive());
        guard.setHiddenInfo(false);
        assertTrue(coordinates.isActive());
    }

    @Test
    void bundledRulesAreValid() throws Exception {
        ServerPolicy bundled = ServerPolicy.parse(Files.readString(
                Path.of("src/main/resources/assets/phase-core/policy/servers.json"), StandardCharsets.UTF_8));
        assertEquals(Set.of(ModuleIds.FREELOOK, "target_hud.ring", ModuleIds.TARGET_RENDER, "target_render.tr_walls",
                "friends.friend_marks", ModuleIds.WAYPOINTS, ModuleIds.CHEST_MEMORY), bundled.features());
        for (String feature : bundled.features()) {
            assertTrue(ModuleIds.ALL.contains(feature.replaceAll("\\..*", "")), feature);
            assertFalse(bundled.domains(feature).isEmpty(), feature);
            for (String domain : bundled.domains(feature)) {
                assertTrue(domain.matches("[a-z0-9-]+(\\.[a-z0-9-]+)+"), domain);
                assertEquals(bundled.features(), bundled.blocked(new Where(false, false, "mc." + domain, null, null)));
            }
        }
        assertThrows(IllegalArgumentException.class, () -> ServerPolicy.parse("{\"features\":[]}"));
        assertThrows(IllegalArgumentException.class, () -> ServerPolicy.parse("nope"));
    }
}
