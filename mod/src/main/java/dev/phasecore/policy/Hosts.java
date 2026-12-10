package dev.phasecore.policy;

import java.net.IDN;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Locale;

/** Host names and addresses for the server policy. Never asks DNS. */
public final class Hosts {
    private Hosts() {
    }

    /**
     * Bare lower-case ASCII host of a server address: no port, brackets, spaces or trailing dot.
     * Empty when there is nothing usable.
     */
    public static String normalize(String address) {
        if (address == null) {
            return "";
        }
        String s = address.trim();
        if (s.startsWith("[")) {
            int end = s.indexOf(']');
            s = end > 0 ? s.substring(1, end) : s.substring(1);
        } else {
            int colon = s.indexOf(':');
            if (colon >= 0 && colon == s.lastIndexOf(':')) {
                s = s.substring(0, colon);
            }
        }
        if (s.indexOf(':') < 0) {
            try {
                s = IDN.toASCII(s, IDN.ALLOW_UNASSIGNED);
            } catch (IllegalArgumentException e) {
                return "";
            }
        }
        while (s.endsWith(".")) {
            s = s.substring(0, s.length() - 1);
        }
        return s.toLowerCase(Locale.ROOT);
    }

    /** True for the domain itself and its subdomains, only on a label boundary. Both sides are normalized. */
    public static boolean matches(String host, String domain) {
        if (host.isEmpty() || domain.isEmpty()) {
            return false;
        }
        return host.equals(domain) || host.endsWith(domain) && host.charAt(host.length() - domain.length() - 1) == '.';
    }

    /** True when a normalized host names this computer or a private address, without resolving anything. */
    public static boolean isLocal(String host) {
        if (host.isEmpty()) {
            return false;
        }
        if (host.equals("localhost") || host.endsWith(".localhost")) {
            return true;
        }
        return isLocal(literal(host));
    }

    /** Loopback, home network (10/8, 172.16/12, 192.168/16), link-local and IPv6 unique local addresses. */
    public static boolean isLocal(InetAddress address) {
        if (address == null) {
            return false;
        }
        if (address.isLoopbackAddress() || address.isSiteLocalAddress() || address.isLinkLocalAddress()
                || address.isAnyLocalAddress()) {
            return true;
        }
        return address instanceof Inet6Address && (address.getAddress()[0] & 0xFE) == 0xFC;
    }

    /** Parses an IPv4 or IPv6 literal; null for names, so no lookup ever happens. */
    static InetAddress literal(String host) {
        boolean v6 = host.indexOf(':') >= 0;
        if (!v6 && !host.matches("\\d{1,3}(\\.\\d{1,3}){3}")) {
            return null;
        }
        if (v6 && !host.matches("[0-9a-f:.]+(%[0-9a-z]+)?")) {
            return null;
        }
        try {
            return InetAddress.getByName(v6 ? host.replaceAll("%.*", "") : host);
        } catch (UnknownHostException e) {
            return null;
        }
    }
}
