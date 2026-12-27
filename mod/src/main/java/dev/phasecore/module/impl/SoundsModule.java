package dev.phasecore.module.impl;

import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.FloatSetting;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/** Makes single noisy sounds of the game quieter. Nothing gets louder than the game itself plays it. */
public final class SoundsModule extends Module {
    /** One slider and the sounds it turns down, by the start of their ids. */
    private record Group(FloatSetting volume, String[] sounds) {
    }

    private final List<Group> groups = new ArrayList<>();

    public SoundsModule() {
        super(ModuleIds.SOUNDS, ModuleCategory.UTILITIES, false);
        group(new FloatSetting("sound_rain", 0.4f, 0f, 1f, 0.05f, FloatSetting.Format.PERCENT), "weather.rain");
        group(new FloatSetting("sound_thunder", 0.7f, 0f, 1f, 0.05f, FloatSetting.Format.PERCENT), "entity.lightning_bolt.");
        group(new FloatSetting("sound_portal", 0.3f, 0f, 1f, 0.05f, FloatSetting.Format.PERCENT), "block.portal.");
        group(new FloatSetting("sound_elytra", 0.5f, 0f, 1f, 0.05f, FloatSetting.Format.PERCENT), "item.elytra.");
        group(new FloatSetting("sound_firework", 0.6f, 0f, 1f, 0.05f, FloatSetting.Format.PERCENT), "entity.firework_rocket.");
        group(new FloatSetting("sound_villager", 0.5f, 0f, 1f, 0.05f, FloatSetting.Format.PERCENT), "entity.villager.",
                "entity.wandering_trader.");
        group(new FloatSetting("sound_anvil", 0.6f, 0f, 1f, 0.05f, FloatSetting.Format.PERCENT), "block.anvil.");
        group(new FloatSetting("sound_piston", 1f, 0f, 1f, 0.05f, FloatSetting.Format.PERCENT), "block.piston.");
        group(new FloatSetting("sound_note", 1f, 0f, 1f, 0.05f, FloatSetting.Format.PERCENT), "block.note_block.");
        group(new FloatSetting("sound_explosion", 0.8f, 0f, 1f, 0.05f, FloatSetting.Format.PERCENT), "entity.generic.explode");
        group(new FloatSetting("sound_totem", 1f, 0f, 1f, 0.05f, FloatSetting.Format.PERCENT), "item.totem.");
        group(new FloatSetting("sound_boss", 0.7f, 0f, 1f, 0.05f, FloatSetting.Format.PERCENT), "entity.wither.",
                "entity.ender_dragon.");
    }

    private void group(FloatSetting volume, String... sounds) {
        groups.add(new Group(add(volume), sounds));
    }

    /** Share of the game's own volume for a sound, never above 1. */
    public float factor(ResourceLocation sound) {
        if (!sound.getNamespace().equals(ResourceLocation.DEFAULT_NAMESPACE)) {
            return 1f;
        }
        String path = sound.getPath();
        for (int i = 0; i < groups.size(); i++) {
            Group group = groups.get(i);
            for (String start : group.sounds) {
                if (path.startsWith(start)) {
                    return group.volume.value();
                }
            }
        }
        return 1f;
    }
}
