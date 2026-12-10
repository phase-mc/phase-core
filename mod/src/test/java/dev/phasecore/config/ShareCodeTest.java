package dev.phasecore.config;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.zip.Deflater;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The share code PHASE1: of the contract: its test vector, the round trip and every refusal. */
class ShareCodeTest {
    /** The test vector of docs/contract.md, section 1. */
    static final String VECTOR = "PHASE1:eNodTUEKwkAM_IrkvIqCp31FwQfIuk27i9tsaVKxlII37_7Ff9QfmW0gGTIzzMzAPmDnwJ4M3CPVYKEPjnHvMzWxBQPkOlR2_"
            + "azf31v3taselfLOeyRRJXrUN4z1RaZUrG1yzEp1uR4TMtgZmn4DJHdLqCUyjGiAUSRSW6RlSyieJ9izgWm77F1JPB2O2kc-5EHjJffXhI3AovMHlJdCAw";

    private static String code(byte[] json, int level) {
        Deflater d = new Deflater(level);
        d.setInput(json);
        d.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        while (!d.finished()) {
            out.write(buf, 0, d.deflate(buf));
        }
        d.end();
        return ShareCode.PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray());
    }

    private static ShareCode.Problem problem(String code) {
        return assertThrows(ShareCode.Invalid.class, () -> ShareCode.decode(code)).problem;
    }

    @Test
    void theContractVectorReads() throws Exception {
        NamedConfig c = ShareCode.decode(VECTOR);
        assertEquals("Вечер PvP", c.name);
        assertEquals("ice", c.accent);
        assertEquals("glass", c.hudStyle);
        assertEquals(1, c.modules.size());
        NamedConfig.Entry fps = c.modules.get("fps");
        assertEquals(Boolean.TRUE, fps.enabled);
        assertEquals(new NamedConfig.Hud(4, 4, 1f, "top_left"), fps.hud);
        assertEquals(0L, c.createdAt);
        // the derived file name of the contract's example
        assertEquals("vecher-pvp", ConfigStore.deriveId(c.name, id -> false));
    }

    @Test
    void aCodeRoundTripsWithoutTimes() throws Exception {
        NamedConfig c = ShareCode.decode(VECTOR);
        c.createdAt = 1764790000000L;
        c.updatedAt = 1764790000000L;
        String code = ShareCode.encode(c);
        assertTrue(code.startsWith("PHASE1:"));
        assertFalse(code.contains("="), "base64url without padding");
        assertFalse(code.substring(7).contains("+") || code.contains("/"));
        NamedConfig back = ShareCode.decode(code);
        assertEquals(c.toCodeJson(), back.toCodeJson());
        assertFalse(c.toCodeJson().contains("createdAt"));
        // spaces and line breaks from a chat do not break it
        assertEquals("Вечер PvP", ShareCode.decode("  " + code.substring(0, 20) + "\n" + code.substring(20) + " \r\n").name);
    }

    @Test
    void garbageIsRefusedHonestly() {
        assertEquals(ShareCode.Problem.EMPTY, problem(null));
        assertEquals(ShareCode.Problem.EMPTY, problem("   "));
        assertEquals(ShareCode.Problem.NOT_A_CODE, problem("hello"));
        assertEquals(ShareCode.Problem.NOT_A_CODE, problem("phase1:abc"));
        assertEquals(ShareCode.Problem.BROKEN, problem("PHASE1:"));
        assertEquals(ShareCode.Problem.BROKEN, problem("PHASE1:abc+/def=="));
        assertEquals(ShareCode.Problem.BROKEN, problem("PHASE1:" + Base64.getUrlEncoder().withoutPadding()
                .encodeToString("not zlib at all".getBytes(StandardCharsets.UTF_8))));
        assertEquals(ShareCode.Problem.BROKEN, problem(VECTOR.substring(0, VECTOR.length() - 12)), "a cut code");
        assertEquals(ShareCode.Problem.BROKEN, problem(code(new byte[]{(byte) 0xC3, (byte) 0x28}, 6)), "not UTF-8");
        assertEquals(ShareCode.Problem.NOT_A_CONFIG, problem(code("[1,2,3]".getBytes(StandardCharsets.UTF_8), 6)));
        assertEquals(ShareCode.Problem.NOT_A_CONFIG, problem(code("{\"kind\":\"skin\",\"name\":\"x\"}"
                .getBytes(StandardCharsets.UTF_8), 6)));
        assertEquals(ShareCode.Problem.NOT_A_CONFIG, problem(code("{\"kind\":\"phase-config\",\"name\":\"\"}"
                .getBytes(StandardCharsets.UTF_8), 6)), "a config needs a name");
    }

    @Test
    void sizesAreCapped() {
        assertEquals(ShareCode.Problem.TOO_LONG, problem("PHASE1:" + "A".repeat(ShareCode.MAX_CODE)));
        assertEquals(ShareCode.Problem.TOO_LONG, problem("x".repeat(ShareCode.MAX_CODE * 5)));
        // a zip bomb: a few hundred bytes of code that would unpack into a megabyte
        byte[] bomb = ("{\"kind\":\"phase-config\",\"name\":\"" + " ".repeat(1024 * 1024) + "\"}").getBytes(StandardCharsets.UTF_8);
        String small = code(bomb, Deflater.BEST_COMPRESSION);
        assertTrue(small.length() < ShareCode.MAX_CODE, "the bomb fits the code limit");
        assertEquals(ShareCode.Problem.TOO_BIG, problem(small));
        // just under the cap is fine
        byte[] fits = ("{\"kind\":\"phase-config\",\"name\":\"ok\",\"pad\":\"" + " ".repeat(200 * 1024) + "\"}")
                .getBytes(StandardCharsets.UTF_8);
        assertEquals(ShareCode.Problem.NOT_A_CODE, problem("PHASE2:" + small.substring(7)));
        assertTrue(fits.length < ShareCode.MAX_JSON);
        assertEquals("ok", assertDoesNotThrowName(code(fits, Deflater.BEST_COMPRESSION)));
    }

    private static String assertDoesNotThrowName(String code) {
        try {
            return ShareCode.decode(code).name;
        } catch (ShareCode.Invalid e) {
            throw new AssertionError(e.problem);
        }
    }
}
