package com.premiumskinfix;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import com.mojang.logging.LogUtils;

import org.slf4j.Logger;

public final class SkinService {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String USER_AGENT = "PremiumSkinFix/1.0 (Minecraft Forge server mod)";
    private static final Pattern HEX_UUID = Pattern.compile("^[0-9a-fA-F]{32}$");
    private static final long ERROR_BACKOFF_MS = 60_000L;

    public static final class Entry {
        public boolean found;
        public String value;
        public String signature;
        public long fetchedAt;
    }

    private static final Map<String, Entry> CACHE = new ConcurrentHashMap<>();
    private static final Map<String, CompletableFuture<Entry>> INFLIGHT = new ConcurrentHashMap<>();
    private static final Map<String, Long> RETRY_AFTER = new ConcurrentHashMap<>();

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private static ExecutorService executor;
    private static Path cacheFile;

    private SkinService() {
    }

    public static synchronized void init(Path file) {
        cacheFile = file;
        CACHE.clear();
        if (Files.exists(file)) {
            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                Map<String, Entry> loaded = GSON.fromJson(reader, new TypeToken<Map<String, Entry>>() { }.getType());
                if (loaded != null) {
                    CACHE.putAll(loaded);
                }
                LOGGER.info("[PremiumSkinFix] Loaded {} cached skin entries.", CACHE.size());
            } catch (Exception e) {
                LOGGER.warn("[PremiumSkinFix] Could not read the skin cache, starting empty.", e);
            }
        } else {
            LOGGER.info("[PremiumSkinFix] Started. No skin cache yet.");
        }
    }

    public static synchronized void shutdown() {
        if (executor != null) {
            executor.shutdown();
            executor = null;
        }
        saveCache();
    }

    private static synchronized ExecutorService executor() {
        if (executor == null) {
            executor = Executors.newFixedThreadPool(2, runnable -> {
                Thread thread = new Thread(runnable, "PremiumSkinFix-Lookup");
                thread.setDaemon(true);
                return thread;
            });
        }
        return executor;
    }

    public static Entry lookup(String name, long waitMs) {
        String key = name.toLowerCase(Locale.ROOT);
        Entry cached = CACHE.get(key);
        if (cached != null && isFresh(cached)) {
            return cached;
        }

        Long retryAfter = RETRY_AFTER.get(key);
        if (retryAfter != null && retryAfter > System.currentTimeMillis()) {
            return cached;
        }

        CompletableFuture<Entry> future = INFLIGHT.computeIfAbsent(key, k ->
                CompletableFuture.supplyAsync(() -> {
                    try {
                        return fetchAndStore(k);
                    } finally {
                        INFLIGHT.remove(k);
                    }
                }, executor()));

        if (waitMs <= 0) {
            return cached;
        }

        try {
            Entry fresh = future.get(waitMs, TimeUnit.MILLISECONDS);
            return fresh != null ? fresh : cached;
        } catch (TimeoutException e) {
            LOGGER.info("[PremiumSkinFix] Lookup for '{}' is taking longer than {} ms; it will finish in the background.", name, waitMs);
            return cached;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return cached;
        } catch (ExecutionException e) {
            LOGGER.warn("[PremiumSkinFix] Lookup for '{}' failed.", name, e.getCause());
            return cached;
        }
    }

    private static boolean isFresh(Entry entry) {
        long ttl = entry.found
                ? SkinFixConfig.CACHE_HOURS.get() * 3_600_000L
                : SkinFixConfig.NEGATIVE_CACHE_MINUTES.get() * 60_000L;
        return System.currentTimeMillis() - entry.fetchedAt < ttl;
    }

    private static Entry fetchAndStore(String key) {
        Entry result = fetch(key);
        if (result == null) {
            RETRY_AFTER.put(key, System.currentTimeMillis() + ERROR_BACKOFF_MS);
            return null;
        }
        RETRY_AFTER.remove(key);
        CACHE.put(key, result);
        saveCache();
        return result;
    }

    private static Entry fetch(String name) {
        try {
            HttpResponse<String> profileResponse = get("https://api.mojang.com/users/profiles/minecraft/" + name);
            int status = profileResponse.statusCode();
            if (status == 204 || status == 404) {
                return notFound();
            }
            if (status != 200) {
                LOGGER.warn("[PremiumSkinFix] Mojang returned HTTP {} while looking up '{}'.", status, name);
                return null;
            }

            JsonObject profile = JsonParser.parseString(profileResponse.body()).getAsJsonObject();
            if (!profile.has("id")) {
                return notFound();
            }
            String id = profile.get("id").getAsString();
            if (!HEX_UUID.matcher(id).matches()) {
                return notFound();
            }

            HttpResponse<String> sessionResponse = get(
                    "https://sessionserver.mojang.com/session/minecraft/profile/" + id + "?unsigned=false");
            status = sessionResponse.statusCode();
            if (status == 204 || status == 404) {
                return notFound();
            }
            if (status != 200) {
                LOGGER.warn("[PremiumSkinFix] Mojang session server returned HTTP {} for '{}'.", status, name);
                return null;
            }

            JsonObject session = JsonParser.parseString(sessionResponse.body()).getAsJsonObject();
            JsonArray properties = session.has("properties") ? session.getAsJsonArray("properties") : new JsonArray();
            for (JsonElement element : properties) {
                JsonObject property = element.getAsJsonObject();
                if (property.has("name") && "textures".equals(property.get("name").getAsString())
                        && property.has("value") && property.has("signature")) {
                    Entry entry = new Entry();
                    entry.found = true;
                    entry.value = property.get("value").getAsString();
                    entry.signature = property.get("signature").getAsString();
                    entry.fetchedAt = System.currentTimeMillis();
                    return entry;
                }
            }
            return notFound();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            LOGGER.warn("[PremiumSkinFix] Could not look up '{}': {}", name, e.toString());
            return null;
        }
    }

    private static Entry notFound() {
        Entry entry = new Entry();
        entry.found = false;
        entry.fetchedAt = System.currentTimeMillis();
        return entry;
    }

    private static HttpResponse<String> get(String url) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(5))
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .GET()
                .build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static synchronized void saveCache() {
        if (cacheFile == null) {
            return;
        }
        Path tmp = cacheFile.resolveSibling(cacheFile.getFileName() + ".tmp");
        try {
            Files.createDirectories(cacheFile.getParent());
            try (Writer writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                GSON.toJson(new TreeMap<>(CACHE), writer);
            }
            Files.move(tmp, cacheFile, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LOGGER.warn("[PremiumSkinFix] Could not save the skin cache.", e);
        }
    }
}
