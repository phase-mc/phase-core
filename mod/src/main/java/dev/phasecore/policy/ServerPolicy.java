package dev.phasecore.policy;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which features are off on which servers. The list is a bundled file, nothing is downloaded.
 *
 * <p>Order of the decision: a world of this client allows everything; a listed domain switches its features
 * off; this computer, the home network and the LAN list allow everything; a remote server nobody can name
 * switches every listed feature off; any other server allows everything.
 */
public final class ServerPolicy {
    public static final ServerPolicy EMPTY = new ServerPolicy(Map.of());

    private final Map<String, List<String>> domains;

    private ServerPolicy(Map<String, List<String>> domains) {
        this.domains = domains;
    }

    /** Reads {@code {"features": {"<feature id>": ["domain", ...]}}}. */
    public static ServerPolicy parse(String json) {
        try {
            JsonObject features = JsonParser.parseString(json).getAsJsonObject().getAsJsonObject("features");
            Map<String, List<String>> map = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> e : features.entrySet()) {
                JsonArray array = e.getValue().getAsJsonArray();
                Set<String> hosts = new LinkedHashSet<>();
                for (JsonElement d : array) {
                    String host = Hosts.normalize(d.getAsString());
                    if (!host.isEmpty()) {
                        hosts.add(host);
                    }
                }
                map.put(e.getKey(), List.copyOf(hosts));
            }
            return new ServerPolicy(Collections.unmodifiableMap(map));
        } catch (JsonParseException | IllegalStateException | ClassCastException | NullPointerException
                 | UnsupportedOperationException e) {
            throw new IllegalArgumentException("Broken server policy", e);
        }
    }

    /** Features that are restricted on at least one server. */
    public Set<String> features() {
        return domains.keySet();
    }

    public List<String> domains(String feature) {
        return domains.getOrDefault(feature, List.of());
    }

    /** Features that must be off in the given place. */
    public Set<String> blocked(Where where) {
        if (where.integrated()) {
            return Set.of();
        }
        String host = Hosts.normalize(where.host());
        String listed = Hosts.normalize(where.listed());
        Set<String> result = new LinkedHashSet<>();
        for (Map.Entry<String, List<String>> rule : domains.entrySet()) {
            for (String domain : rule.getValue()) {
                if (Hosts.matches(host, domain) || Hosts.matches(listed, domain)) {
                    result.add(rule.getKey());
                    break;
                }
            }
        }
        if (!result.isEmpty()) {
            return result;
        }
        if (where.lan() || Hosts.isLocal(where.remote()) || Hosts.isLocal(host)) {
            return Set.of();
        }
        boolean unknown = host.isEmpty() && listed.isEmpty() && where.remote() == null;
        return unknown ? domains.keySet() : Set.of();
    }
}
