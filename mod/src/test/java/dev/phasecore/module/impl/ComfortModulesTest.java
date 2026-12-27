package dev.phasecore.module.impl;

import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.module.setting.Setting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ComfortModulesTest {
    @Test
    void soundsOnlyGetQuieter() {
        SoundsModule sounds = new SoundsModule();
        for (Setting<?> s : sounds.settings()) {
            FloatSetting volume = (FloatSetting) s;
            assertEquals(0f, volume.min());
            assertEquals(1f, volume.max(), volume.id());
        }
        assertEquals(0.4f, sounds.factor(ResourceLocation.withDefaultNamespace("weather.rain.above")));
        assertEquals(0.5f, sounds.factor(ResourceLocation.withDefaultNamespace("entity.villager.ambient")));
        assertEquals(0.5f, sounds.factor(ResourceLocation.withDefaultNamespace("entity.wandering_trader.yes")));
        assertEquals(1f, sounds.factor(ResourceLocation.withDefaultNamespace("entity.creeper.primed")), "warnings of danger stay as they are");
        assertEquals(1f, sounds.factor(ResourceLocation.withDefaultNamespace("entity.player.attack.strong")));
        assertEquals(1f, sounds.factor(ResourceLocation.fromNamespaceAndPath("other", "weather.rain")));
    }

    @Test
    void lockedSlotsAreBits() {
        assertTrue(LockSlotModule.has(0b100000001, 0));
        assertTrue(LockSlotModule.has(0b100000001, 8));
        assertFalse(LockSlotModule.has(0b100000001, 4));
        // the off hand (40) and slots outside the hotbar are never locked, also when the shift would wrap around
        assertFalse(LockSlotModule.has(0b111111111, 9));
        assertFalse(LockSlotModule.has(0b111111111, 40));
        assertFalse(LockSlotModule.has(0b111111111, -1));
    }

    @Test
    void debugScreenLosesOnlyThePlace() {
        assertEquals(List.of("60 fps", "XYZ: hidden", "Block: hidden", "Chunk: hidden", "§nTargeted Block: hidden", "Facing: north", ""),
                StreamerModule.hide(List.of("60 fps", "XYZ: 1.000 / 64.00000 / -3.000", "Block: 1 64 -3 [1 0 13]",
                        "Chunk: 0 4 -1 [0 31 in r.0.-1.mca]", "§nTargeted Block: 1, 63, -3", "Facing: north", ""), "hidden"));
    }

    @Test
    void debugScreenMasksAreReusedAndFollowTheLanguage() {
        List<String> frame = new ArrayList<>(List.of("XYZ: 1 / 2 / 3", "60 fps"));
        assertSame(frame, StreamerModule.hide(frame, "hidden"), "the game's own list is kept");
        String first = frame.get(0);
        frame.set(0, "XYZ: 9 / 9 / 9");
        assertSame(first, StreamerModule.hide(frame, "hidden").get(0));
        frame.set(0, "XYZ: 9 / 9 / 9");
        assertEquals("XYZ: скрыто", StreamerModule.hide(frame, "скрыто").get(0));
    }

    @Test
    void shulkerGridAlwaysHasThreeRows() {
        assertEquals(3, ContainerPreviewModule.rows(1, true));
        assertEquals(3, ContainerPreviewModule.rows(27, false));
        assertEquals(1, ContainerPreviewModule.rows(0, false));
        assertEquals(1, ContainerPreviewModule.rows(5, false));
        assertEquals(6, ContainerPreviewModule.rows(256, false));
    }

    @Test
    void foodPreviewFollowsTheGame() {
        assertEquals(20, SaturationModule.foodAfter(17, 8));
        assertEquals(14, SaturationModule.foodAfter(6, 8));
        assertEquals(14f, SaturationModule.saturationAfter(3f, 12.8f, 14), "never above the hunger bar");
        assertEquals(15.8f, SaturationModule.saturationAfter(3f, 12.8f, 20), 1e-4f);
    }

    @Test
    void onlyAWrittenScreenshotIsTakenOver() {
        //? if >=1.21.11 {
        /*Component name = Component.literal("shot.png").withStyle(s -> s.withClickEvent(new ClickEvent.OpenFile("shots/shot.png")));
        *///?} else {
        Component name = Component.literal("shot.png").withStyle(s -> s.withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_FILE, "shots/shot.png")));
        //?}
        assertEquals(Path.of("shots/shot.png"), ScreenshotsModule.file(Component.translatable("screenshot.success", name)));
        assertNull(ScreenshotsModule.file(Component.translatable("screenshot.failure", "disk full")));
        assertNull(ScreenshotsModule.file(Component.literal("hello")));
    }
}
