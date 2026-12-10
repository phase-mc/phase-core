package dev.phasecore.config;

import java.util.LinkedHashMap;
import java.util.Map;

/** A custom module preset as stored in config.json. */
public final class PresetData {
    public String id;
    public Map<String, Boolean> modules = new LinkedHashMap<>();
}
