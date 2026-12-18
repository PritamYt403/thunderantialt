package io.github.pritamgaming.thunderantialt;

import org.bukkit.plugin.java.JavaPlugin;

import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Performs VPN/proxy lookups off the server's main thread (AsyncPlayerPreLoginEvent). */
final class VpnChecker {
    record Result(boolean blocked, boolean checked, String type) {}
    private record Cached(Result result, long expiresAt) {}

    private static final Pattern PROXY_YES = Pattern.compile("\\\"proxy\\\"\\\\s*:\\\\s*\\\"yes\\\"", Pattern.CASE_INSENSITIVE);
    private static final Pattern TYPE = Pattern.compile("\\\"type\\\"\\\\s*:\\\\s*\\\"([^\\\"]+)\\\"", Pattern.CASE_INSENSITIVE);
    private static final Pattern STATUS_OK = Pattern.compile("\\\"status\\\"\\\\s*:\\\\s*\\\"ok\\\"", Pattern.CASE_INSENSITIVE);

    private final JavaPlugin plugin;
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    VpnChecker(JavaPlugin plugin) { this.plugin = plugin; }

    Result check(String ip) throws Exception {
        long now = Instant.now().toEpochMilli();
        Cached cached = cache.get(ip);
        if (cached != null && cached.expiresAt() > now) return cached.result();

        String endpoint = plugin.getConfig().getString("vpn-protection.endpoint", "https://proxycheck.io/v2/");
        String key = plugin.getConfig().getString("vpn-protection.api-key", "").trim();
        String url = endpoint + URLEncoder.encode(ip, StandardCharsets.UTF_8)
                + "?vpn=1&asn=1&risk=1" + (key.isEmpty() ? "" : "&key=" + URLEncoder.encode(key, StandardCharsets.UTF_8));

        HttpURLConnection connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
        connection.setRequestMethod("GET");
        connection.setConnectTimeout(plugin.getConfig().getInt("vpn-protection.connect-timeout-ms", 4000));
        connection.setReadTimeout(plugin.getConfig().getInt("vpn-protection.read-timeout-ms", 5000));
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("User-Agent", "ThunderAntiAlt/1.1");
        try {
            int code = connection.getResponseCode();
            if (code != 200) throw new IllegalStateException("VPN provider HTTP status " + code);
            String body;
            try (var in = connection.getInputStream()) {
                body = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            if (!STATUS_OK.matcher(body).find()) throw new IllegalStateException("VPN provider returned an invalid response");
            Matcher typeMatcher = TYPE.matcher(body);
            String type = typeMatcher.find() ? typeMatcher.group(1).toUpperCase() : "UNKNOWN";
            boolean proxy = PROXY_YES.matcher(body).find();
            boolean blocked = proxy || type.equals("VPN") || type.equals("TOR") || type.equals("WEB") || type.equals("PUB") || type.equals("DCH");
            Result result = new Result(blocked, true, type);
            int ttl = Math.max(1, plugin.getConfig().getInt("vpn-protection.cache-minutes", 30));
            if (cache.size() > 20000) cache.entrySet().removeIf(e -> e.getValue().expiresAt() <= now);
            cache.put(ip, new Cached(result, now + ttl * 60_000L));
            return result;
        } finally {
            connection.disconnect();
        }
    }
}
