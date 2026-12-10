package dev.phasecore.combat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Totem counts, the player's sound files and the choice of the target. */
class CombatRulesTest {
    private static final UUID A = UUID.fromString("0f6d2b7e-1c1e-4c6b-9a1a-1f2e3d4c5b6a");
    private static final UUID B = UUID.fromString("5a4b3c2d-1e0f-4a1b-8c2d-3e4f5a6b7c8d");

    // ---- totems ---------------------------------------------------------------------------------

    @Test
    void totemsAreCountedPerPlayer() {
        TotemCounter totems = new TotemCounter();
        Object world = new Object();
        totems.world(world);
        assertEquals(1, totems.pop(A));
        assertEquals(2, totems.pop(A));
        assertEquals(1, totems.pop(B));
        assertEquals(2, totems.count(A));
        assertEquals(0, totems.count(UUID.randomUUID()));
        assertEquals(0, totems.pop(null));
    }

    @Test
    void aDeathStartsThatPlayersCountAgain() {
        TotemCounter totems = new TotemCounter();
        totems.world("overworld");
        totems.pop(A);
        totems.pop(A);
        totems.pop(B);
        totems.died(A);
        assertEquals(0, totems.count(A));
        assertEquals(1, totems.count(B), "others keep their count");
        assertEquals(1, totems.pop(A));
    }

    @Test
    void anotherWorldStartsEveryCountAgain() {
        TotemCounter totems = new TotemCounter();
        Object first = new Object();
        totems.world(first);
        totems.pop(A);
        totems.world(first);
        assertEquals(1, totems.count(A), "the same world keeps counting");
        totems.world(new Object());
        assertEquals(0, totems.count(A));
        totems.pop(B);
        totems.world(null);
        assertEquals(0, totems.players(), "leaving the world forgets everything");
    }

    // ---- sound files ----------------------------------------------------------------------------

    @Test
    void onlyPlainOggNamesAreSoundFiles() {
        assertTrue(SoundFiles.validName("hit.ogg"));
        assertTrue(SoundFiles.validName("My Hit 2.ogg"));
        assertTrue(SoundFiles.validName("a.b-c_d.ogg"));
        assertTrue(SoundFiles.validName("combo.ogg"));
        assertFalse(SoundFiles.validName("My Hit (2).ogg"), "only the contract's characters");
        assertFalse(SoundFiles.validName("hit.OGG"), "the launcher writes .ogg in lower case");
        assertFalse(SoundFiles.validName("звук.ogg"), "the launcher spells Russian names in Latin");
        assertFalse(SoundFiles.validName("hit+.ogg"));
        assertFalse(SoundFiles.validName("hit .ogg"));
        assertFalse(SoundFiles.validName("con.ogg"));
        assertFalse(SoundFiles.validName("COM1.ogg"));
        assertFalse(SoundFiles.validName(null));
        assertFalse(SoundFiles.validName(".ogg"));
        assertFalse(SoundFiles.validName(".hidden.ogg"));
        assertFalse(SoundFiles.validName("hit.mp3"));
        assertFalse(SoundFiles.validName("hit.ogg.exe"));
        assertFalse(SoundFiles.validName("../hit.ogg"));
        assertFalse(SoundFiles.validName("..\\hit.ogg"));
        assertFalse(SoundFiles.validName("sub/hit.ogg"));
        assertFalse(SoundFiles.validName("C:hit.ogg"));
        assertFalse(SoundFiles.validName("a..b.ogg"));
        assertFalse(SoundFiles.validName(" hit.ogg"));
        assertFalse(SoundFiles.validName("hit\u0000.ogg"));
        assertFalse(SoundFiles.validName("x".repeat(65) + ".ogg"));
        assertTrue(SoundFiles.validName("x".repeat(64) + ".ogg"));
    }

    @Test
    void aNameNeverLeavesItsFolder(@TempDir Path dir) {
        assertEquals(dir.toAbsolutePath().normalize().resolve("a.ogg"), SoundFiles.resolve(dir, "a.ogg"));
        assertNull(SoundFiles.resolve(dir, "../a.ogg"));
        assertNull(SoundFiles.resolve(dir, "a.wav"));
    }

    @Test
    void theFolderListsUsableFilesOnly(@TempDir Path dir) throws Exception {
        Files.write(dir.resolve("b.ogg"), new byte[]{1, 2, 3});
        Files.write(dir.resolve("A.ogg"), new byte[]{1});
        Files.write(dir.resolve("empty.ogg"), new byte[0]);
        Files.write(dir.resolve("big.ogg"), new byte[(int) SoundFiles.MAX_BYTES + 1]);
        Files.write(dir.resolve("note.txt"), new byte[]{1});
        Files.createDirectories(dir.resolve("inner.ogg"));
        Files.write(dir.resolve(".secret.ogg"), new byte[]{1});
        assertEquals(List.of("A.ogg", "b.ogg"), SoundFiles.list(dir));
        assertTrue(SoundFiles.usable(dir, "b.ogg"));
        assertFalse(SoundFiles.usable(dir, "big.ogg"), "over 1 MB");
        assertFalse(SoundFiles.usable(dir, "missing.ogg"));
        assertEquals(List.of(), SoundFiles.list(dir.resolve("none")), "a missing folder lists nothing");
    }

    @Test
    void soundKeysAreValidAndFollowChanges() {
        String key = SoundFiles.key("hit", "My Hit (2).OGG", 42L);
        assertTrue(key.matches("user/hit/[0-9a-f]+"), key);
        assertEquals(key, SoundFiles.key("hit", "My Hit (2).OGG", 42L));
        assertNotEquals(key, SoundFiles.key("hit", "My Hit (2).OGG", 43L), "a changed file is a new sound");
        assertNotEquals(key, SoundFiles.key("kill", "My Hit (2).OGG", 42L));
    }

    // ---- target ---------------------------------------------------------------------------------

    @Test
    void whoMayBeATarget() {
        TargetRules.Kind p = TargetRules.Kind.PLAYER;
        TargetRules.Kind mob = TargetRules.Kind.HOSTILE;
        assertTrue(TargetRules.eligible(p, false, true, false, false, false, false));
        assertTrue(TargetRules.eligible(mob, false, true, false, false, false, false));
        assertFalse(TargetRules.eligible(mob, false, true, false, false, true, false), "players only");
        assertTrue(TargetRules.eligible(p, false, true, false, false, true, false));
        assertFalse(TargetRules.eligible(p, true, true, false, false, false, true), "friends are skipped");
        assertTrue(TargetRules.eligible(p, true, true, false, false, false, false), "unless the player wants them");
        assertFalse(TargetRules.eligible(p, false, false, false, false, false, false), "dead");
        assertFalse(TargetRules.eligible(p, false, true, true, false, false, false), "invisible");
        assertFalse(TargetRules.eligible(p, false, true, false, true, false, false), "spectator");
    }

    @Test
    void theCrosshairWinsInAimModeOnly() {
        String aimed = "aimed";
        String hit = "hit";
        assertSame(aimed, TargetRules.choose(true, aimed, hit));
        assertSame(hit, TargetRules.choose(true, null, hit), "nothing aimed: the last hit stays");
        assertSame(hit, TargetRules.choose(false, aimed, hit), "after-hit mode ignores the crosshair");
        assertNull(TargetRules.choose(false, aimed, null));
        assertNull(TargetRules.choose(true, null, null));
    }
}
