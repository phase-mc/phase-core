package dev.phasecore.lan;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LanStatusTest {
    @Test
    void resolvesRegistryQuotedLocationAndBothLocalAppDataLayouts(@TempDir Path dir) throws Exception {
        Path regDir = dir.resolve("CustomPhase");
        Path local = dir.resolve("AppDataLocal");
        Files.createDirectories(regDir);
        Files.createDirectories(local.resolve("Phase"));
        Files.createDirectories(local.resolve("Programs").resolve("Phase"));

        assertEquals(Optional.empty(), LanStatus.resolveExe(regDir.toString(), local));

        // Legacy fallback: %LOCALAPPDATA%\Programs\Phase\Phase.exe
        Path programsExe = local.resolve("Programs").resolve("Phase").resolve("Phase.exe");
        Files.writeString(programsExe, "exe");
        assertEquals(Optional.of(programsExe.toAbsolutePath().normalize()), LanStatus.resolveExe(null, local));

        // Current v1.0.2 installer location: %LOCALAPPDATA%\Phase\Phase.exe takes priority over Programs
        Path directExe = local.resolve("Phase").resolve("Phase.exe");
        Files.writeString(directExe, "exe");
        assertEquals(Optional.of(directExe.toAbsolutePath().normalize()), LanStatus.resolveExe(null, local));

        // Quoted registry InstallLocation wins over fallbacks, matching launcher/src-tauri/src/lan.rs
        Path regExe = regDir.resolve("Phase.exe");
        Files.writeString(regExe, "exe");
        String quoted = "\"" + regDir + "\"";
        assertEquals(Optional.of(regExe.toAbsolutePath().normalize()), LanStatus.resolveExe(quoted, local));
    }

    @Test
    void matchesExactPhaseProcessNameCaseInsensitively() {
        assertTrue(LanStatus.isLanProcessName("Phase.exe"));
        assertTrue(LanStatus.isLanProcessName("PHASE.EXE"));
        assertTrue(LanStatus.isLanProcessName("C:\\Users\\player\\AppData\\Local\\Phase\\Phase.exe"));
        assertFalse(LanStatus.isLanProcessName("phase-core.exe"));
        assertFalse(LanStatus.isLanProcessName("Phase.exe.bak"));
        assertFalse(LanStatus.isLanProcessName(""));
        assertFalse(LanStatus.isLanProcessName(null));
    }
}
