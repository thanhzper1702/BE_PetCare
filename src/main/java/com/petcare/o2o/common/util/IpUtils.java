package com.petcare.o2o.common.util;

import jakarta.servlet.http.HttpServletRequest;

public final class IpUtils {

    private IpUtils() {}

    /**
     * Extracts client IP safely behind reverse proxies (Render / Cloudflare / Nginx).
     * Only trusts X-Forwarded-For / X-Real-IP when the immediate peer (remoteAddr) is a trusted
     * loopback or private proxy address, and takes the rightmost non-private hop appended by the
     * proxy rather than the client-spoofable leftmost value.
     */
    public static String extractClientIp(HttpServletRequest request) {
        if (request == null) {
            return "127.0.0.1";
        }
        String remote = request.getRemoteAddr();
        if (remote == null || remote.isBlank()) {
            remote = "127.0.0.1";
        }

        if (!isTrustedProxyAddress(remote)) {
            return remote;
        }

        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            String[] parts = forwarded.split(",");
            for (int i = parts.length - 1; i >= 0; i--) {
                String candidate = parts[i].trim();
                if (!candidate.isEmpty() && !isPrivateNetworkAddress(candidate)) {
                    return candidate;
                }
            }
            for (int i = parts.length - 1; i >= 0; i--) {
                String candidate = parts[i].trim();
                if (!candidate.isEmpty()) {
                    return candidate;
                }
            }
        }

        String realIp = request.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isBlank()) {
            return realIp.trim();
        }
        return remote;
    }

    private static boolean isTrustedProxyAddress(String ip) {
        return isLoopbackAddress(ip) || isPrivateNetworkAddress(ip);
    }

    private static boolean isLoopbackAddress(String ip) {
        return "127.0.0.1".equals(ip) || "::1".equals(ip) || "0:0:0:0:0:0:0:1".equals(ip);
    }

    private static boolean isPrivateNetworkAddress(String ip) {
        if (ip.startsWith("10.") || ip.startsWith("192.168.") || ip.startsWith("fc") || ip.startsWith("fd")) {
            return true;
        }
        if (ip.startsWith("172.")) {
            String[] octets = ip.split("\\.");
            if (octets.length == 4) {
                try {
                    int second = Integer.parseInt(octets[1]);
                    return second >= 16 && second <= 31;
                } catch (NumberFormatException ignored) {
                    return false;
                }
            }
        }
        return false;
    }

    public static String extractUserAgent(HttpServletRequest request) {
        if (request == null) {
            return "";
        }
        String ua = request.getHeader("User-Agent");
        return ua != null ? ua : "";
    }
}
