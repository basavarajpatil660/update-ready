package dev.basavarajpatil660.updateready;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

public final class UpdateReadyPlugin extends JavaPlugin {
    private static final String MODRINTH_VERSION_FILES = "https://api.modrinth.com/v2/version_files";
    private static final String MODRINTH_VERSION_FILES_UPDATE = "https://api.modrinth.com/v2/version_files/update";
    private static final String MODRINTH_PROJECTS = "https://api.modrinth.com/v2/projects?ids=";
    private static final String MODRINTH_PROJECT_VERSIONS = "https://api.modrinth.com/v2/project/";
    private static final String MODRINTH_GAME_VERSIONS = "https://api.modrinth.com/v2/tag/game_version";
    private static final TextColor COLOR_READY = TextColor.color(0x6FCF7C);
    private static final TextColor COLOR_WAITING = TextColor.color(0xE3B35A);
    private static final TextColor COLOR_UNKNOWN = TextColor.color(0xAAAAAA);
    private static final TextColor COLOR_LINK = TextColor.color(0x6CC8D6);
    private static final TextColor COLOR_ERROR = TextColor.color(0xE57373);
    private static final int BAR_WIDTH = 10;
    private static final List<String> LOADERS = List.of("paper", "purpur", "spigot", "bukkit");
    private static final Gson GSON = new Gson();
    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final long GAME_VERSION_CACHE_MS = Duration.ofHours(6).toMillis();
    private static final DateTimeFormatter EXPORT_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean fetchingGameVersions = new AtomicBoolean(false);
    private volatile List<String> cachedGameVersions = List.of();
    private volatile long gameVersionsFetchedAt = 0L;
    private volatile Path selfJar;

    @Override
    public void onEnable() {
        selfJar = getFile().toPath().toAbsolutePath().normalize();
        refreshGameVersionsAsync();
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.isOp()) {
            return List.of();
        }
        if (args.length == 1) {
            refreshGameVersionsIfStale();
            String prefix = args[0].toLowerCase();
            List<String> matches = new ArrayList<>();
            for (String version : cachedGameVersions) {
                if (version.toLowerCase().startsWith(prefix)) {
                    matches.add(version);
                }
            }
            return matches;
        }
        if (args.length == 2) {
            String prefix = args[1].toLowerCase();
            List<String> matches = new ArrayList<>();
            for (String sub : List.of("missing", "export")) {
                if (sub.startsWith(prefix)) {
                    matches.add(sub);
                }
            }
            return matches;
        }
        return List.of();
    }

    private void refreshGameVersionsIfStale() {
        if (cachedGameVersions.isEmpty() || System.currentTimeMillis() - gameVersionsFetchedAt > GAME_VERSION_CACHE_MS) {
            refreshGameVersionsAsync();
        }
    }

    private String userAgent() {
        return "basavarajpatil660/update-ready/" + getDescription().getVersion()
                + " (https://github.com/basavarajpatil660/update-ready)";
    }

    private void refreshGameVersionsAsync() {
        if (!fetchingGameVersions.compareAndSet(false, true)) {
            return;
        }
        String userAgent = userAgent();
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            try {
                List<String> versions = fetchGameVersions(userAgent);
                if (!versions.isEmpty()) {
                    cachedGameVersions = List.copyOf(versions);
                    gameVersionsFetchedAt = System.currentTimeMillis();
                }
            } catch (Exception e) {
                getLogger().warning("Failed to refresh Modrinth game versions: " + e.getMessage());
            } finally {
                fetchingGameVersions.set(false);
            }
        });
    }

    private List<String> fetchGameVersions(String userAgent) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(MODRINTH_GAME_VERSIONS))
                .timeout(TIMEOUT)
                .header("User-Agent", userAgent)
                .GET()
                .build();
        String responseBody = sendRequest(request, MODRINTH_GAME_VERSIONS);
        JsonArray array = JsonParser.parseString(responseBody).getAsJsonArray();
        List<String> releases = new ArrayList<>();
        for (JsonElement element : array) {
            JsonObject obj = element.getAsJsonObject();
            String type = getString(obj, "version_type");
            String version = getString(obj, "version");
            if ("release".equals(type) && version != null && !version.isEmpty()) {
                releases.add(version);
            }
        }
        return releases;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.isOp()) {
            sender.sendMessage("Only ops can run /updateready.");
            return true;
        }
        Classifier.CommandArgs parsed = Classifier.parseArgs(args);
        if (parsed == null) {
            sender.sendMessage("Usage: /updateready <version> [missing|export] (for example: 1.21.4 or 26.4)");
            return true;
        }
        if (!running.compareAndSet(false, true)) {
            sender.sendMessage("Check already running");
            return true;
        }

        String targetVersion = parsed.version();
        String userAgent = userAgent();
        Path pluginsDir = getDataFolder().toPath().toAbsolutePath().getParent();
        sender.sendMessage(Component.text("Checking plugins for " + targetVersion + "...", NamedTextColor.GRAY));

        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            try {
                List<Component> lines = runCheck(pluginsDir, parsed, userAgent);
                sendMessages(sender, lines);
            } catch (Exception e) {
                getLogger().warning("Update Ready check failed: " + e.getMessage());
                sendMessages(sender, List.of(Component.text("! Network/check error: " + e.getMessage(), COLOR_ERROR)));
            } finally {
                running.set(false);
            }
        });
        return true;
    }

    private record VersionInfo(String id, String projectId, String versionNumber, String versionType) {}
    private record ProjectInfo(String title, String slug) {}

    private List<Component> runCheck(Path pluginsDir, Classifier.CommandArgs parsed, String userAgent)
            throws IOException, InterruptedException {
        String targetVersion = parsed.version();
        Map<String, String> jarToHash = hashPluginJars(pluginsDir);
        if (jarToHash.isEmpty()) {
            return List.of(Component.text("No .jar files found in plugins/.", NamedTextColor.YELLOW));
        }

        Set<String> hashes = Set.copyOf(jarToHash.values());

        JsonObject knownBody = new JsonObject();
        knownBody.add("hashes", toJsonArray(hashes));
        knownBody.addProperty("algorithm", "sha512");
        Map<String, VersionInfo> knownVersions = postForVersions(MODRINTH_VERSION_FILES, knownBody, userAgent);

        Map<String, VersionInfo> readyVersions = Map.of();
        Map<String, ProjectInfo> projects = Map.of();
        if (!knownVersions.isEmpty()) {
            JsonObject updateBody = new JsonObject();
            updateBody.add("hashes", toJsonArray(knownVersions.keySet()));
            updateBody.addProperty("algorithm", "sha512");
            updateBody.add("loaders", toJsonArray(LOADERS));
            updateBody.add("game_versions", toJsonArray(List.of(targetVersion)));
            readyVersions = postForVersions(MODRINTH_VERSION_FILES_UPDATE, updateBody, userAgent);

            Set<String> projectIds = new LinkedHashSet<>();
            for (VersionInfo info : knownVersions.values()) {
                if (info.projectId() != null && !info.projectId().isEmpty()) {
                    projectIds.add(info.projectId());
                }
            }
            if (!projectIds.isEmpty()) {
                projects = fetchProjects(projectIds, userAgent);
            }
        }

        Classifier.Result result = Classifier.classify(jarToHash, knownVersions.keySet(), readyVersions.keySet());
        Map<String, String> newestMcByProject = new HashMap<>();
        for (String jar : result.noBuild()) {
            VersionInfo installed = knownVersions.get(jarToHash.get(jar));
            if (installed != null && installed.projectId() != null && !newestMcByProject.containsKey(installed.projectId())) {
                String newest = fetchNewestGameVersion(installed.projectId(), userAgent);
                if (newest != null) {
                    newestMcByProject.put(installed.projectId(), newest);
                }
            }
        }
        List<Component> lines = formatReport(parsed, result, jarToHash, knownVersions, readyVersions, projects, newestMcByProject);
        if (parsed.export()) {
            Path exported = exportReport(lines);
            lines.add(Component.text("Saved report to plugins/" + getDataFolder().getName() + "/" + exported.getFileName(), NamedTextColor.GRAY));
        }
        return lines;
    }

    private Path exportReport(List<Component> lines) throws IOException {
        Path dataDir = getDataFolder().toPath();
        Files.createDirectories(dataDir);
        // Fixed timestamped filename — never build a path from raw command input.
        Path target = dataDir.resolve("report-" + EXPORT_TIME.format(LocalDateTime.now()) + ".txt");
        PlainTextComponentSerializer plain = PlainTextComponentSerializer.plainText();
        List<String> textLines = new ArrayList<>(lines.size());
        for (Component line : lines) {
            textLines.add(plain.serialize(line));
        }
        Files.write(target, textLines, StandardCharsets.UTF_8);
        return target;
    }

    private Map<String, String> hashPluginJars(Path pluginsDir) throws IOException {
        if (pluginsDir == null || !Files.isDirectory(pluginsDir)) {
            throw new IOException("plugins/ folder not found.");
        }
        Map<String, String> jarToHash = new LinkedHashMap<>();
        try (Stream<Path> files = Files.list(pluginsDir)) {
            List<Path> jars = files
                    .filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().toLowerCase().endsWith(".jar"))
                    .sorted()
                    .toList();
            for (Path jar : jars) {
                if (selfJar != null && jar.toAbsolutePath().normalize().equals(selfJar)) {
                    continue;
                }
                jarToHash.put(jar.getFileName().toString(), sha512(jar));
            }
        }
        return jarToHash;
    }

    private String sha512(Path file) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-512");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-512 unavailable", e);
        }
        try (InputStream in = new DigestInputStream(Files.newInputStream(file), digest)) {
            in.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private Map<String, VersionInfo> postForVersions(String url, JsonObject body, String userAgent)
            throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(TIMEOUT)
                .header("Content-Type", "application/json")
                .header("User-Agent", userAgent)
                .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(body)))
                .build();
        String responseBody = sendRequest(request, url);
        JsonObject map = JsonParser.parseString(responseBody).getAsJsonObject();
        Map<String, VersionInfo> result = new HashMap<>();
        for (Map.Entry<String, JsonElement> entry : map.entrySet()) {
            JsonObject obj = entry.getValue().getAsJsonObject();
            result.put(entry.getKey(), new VersionInfo(
                    getString(obj, "id"),
                    getString(obj, "project_id"),
                    getString(obj, "version_number"),
                    getString(obj, "version_type")));
        }
        return result;
    }

    private Map<String, ProjectInfo> fetchProjects(Set<String> projectIds, String userAgent)
            throws IOException, InterruptedException {
        String encodedIds = URLEncoder.encode(GSON.toJson(toJsonArray(projectIds)), StandardCharsets.UTF_8);
        String url = MODRINTH_PROJECTS + encodedIds;
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(TIMEOUT)
                .header("User-Agent", userAgent)
                .GET()
                .build();
        String responseBody = sendRequest(request, url);
        JsonArray array = JsonParser.parseString(responseBody).getAsJsonArray();
        Map<String, ProjectInfo> result = new HashMap<>();
        for (JsonElement element : array) {
            JsonObject obj = element.getAsJsonObject();
            String id = getString(obj, "id");
            if (id != null) {
                result.put(id, new ProjectInfo(getString(obj, "title"), getString(obj, "slug")));
            }
        }
        return result;
    }

    private String fetchNewestGameVersion(String projectId, String userAgent)
            throws IOException, InterruptedException {
        String encodedLoaders = URLEncoder.encode(GSON.toJson(toJsonArray(LOADERS)), StandardCharsets.UTF_8);
        String url = MODRINTH_PROJECT_VERSIONS + URLEncoder.encode(projectId, StandardCharsets.UTF_8)
                + "/version?loaders=" + encodedLoaders + "&include_changelog=false";
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(TIMEOUT)
                .header("User-Agent", userAgent)
                .GET()
                .build();
        String responseBody = sendRequest(request, url);
        JsonArray versions = JsonParser.parseString(responseBody).getAsJsonArray();
        List<String> gameVersions = new ArrayList<>();
        for (JsonElement element : versions) {
            JsonElement gv = element.getAsJsonObject().get("game_versions");
            if (gv != null && gv.isJsonArray()) {
                for (JsonElement v : gv.getAsJsonArray()) {
                    if (v != null && !v.isJsonNull()) {
                        gameVersions.add(v.getAsString());
                    }
                }
            }
        }
        return Classifier.newestGameVersion(gameVersions);
    }

    private String sendRequest(HttpRequest request, String url) throws IOException, InterruptedException {
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        int status = response.statusCode();
        if (status == 429) {
            String retry = response.headers().firstValue("Retry-After").orElse(null);
            String waitNote = retry != null ? " Retry in " + retry + "s." : " Try again shortly.";
            throw new IOException("Modrinth rate limit hit (HTTP 429)." + waitNote);
        }
        if (status < 200 || status >= 300) {
            throw new IOException("Modrinth returned HTTP " + status + " for " + url);
        }
        long remaining = response.headers().firstValueAsLong("X-Ratelimit-Remaining").orElse(-1L);
        if (remaining == 0L) {
            long resetSec = Math.min(5L, response.headers().firstValueAsLong("X-Ratelimit-Reset").orElse(1L));
            if (resetSec > 0L) {
                Thread.sleep(resetSec * 1000L);
            }
        }
        return response.body();
    }

    private static String getString(JsonObject obj, String key) {
        JsonElement el = obj.get(key);
        return (el == null || el.isJsonNull()) ? null : el.getAsString();
    }

    private static JsonArray toJsonArray(Iterable<String> items) {
        JsonArray array = new JsonArray();
        for (String item : items) {
            array.add(item);
        }
        return array;
    }

    private static List<Component> formatReport(
            Classifier.CommandArgs parsed,
            Classifier.Result result,
            Map<String, String> jarToHash,
            Map<String, VersionInfo> knownVersions,
            Map<String, VersionInfo> readyVersions,
            Map<String, ProjectInfo> projects,
            Map<String, String> newestMcByProject) {
        String targetVersion = parsed.version();
        int readyCount = result.ready().size();
        int waitingCount = result.noBuild().size();
        int unknownCount = result.unidentified().size();
        int total = readyCount + waitingCount + unknownCount;

        List<Component> lines = new ArrayList<>();
        lines.add(Component.text("Update Ready", COLOR_LINK, TextDecoration.BOLD)
                .append(Component.text(" · MC " + targetVersion
                        + (parsed.missingOnly() ? " (missing only)" : ""), NamedTextColor.GRAY)));

        String bar = Classifier.progressBar(readyCount, total, BAR_WIDTH);
        int emptyStart = bar.indexOf('░');
        Component barComponent = emptyStart < 0
                ? Component.text(bar, COLOR_READY)
                : Component.text(bar.substring(0, emptyStart), COLOR_READY)
                        .append(Component.text(bar.substring(emptyStart), NamedTextColor.DARK_GRAY));
        lines.add(Component.text("[", NamedTextColor.GRAY)
                .append(barComponent)
                .append(Component.text("] ", NamedTextColor.GRAY))
                .append(Component.text(Classifier.verdict(result), NamedTextColor.WHITE))
                .append(Component.text(" · ", NamedTextColor.GRAY))
                .append(Component.text("✓ " + readyCount + " ready", COLOR_READY))
                .append(Component.text(" · ", NamedTextColor.GRAY))
                .append(Component.text("• " + waitingCount + " waiting", COLOR_WAITING))
                .append(Component.text(" · ", NamedTextColor.GRAY))
                .append(Component.text("? " + unknownCount + " unknown", COLOR_UNKNOWN)));

        if (!parsed.missingOnly()) {
            appendHeader(lines, "✓ Ready", readyCount, COLOR_READY);
            for (String jar : result.ready()) {
                String hash = jarToHash.get(jar);
                VersionInfo installed = knownVersions.get(hash);
                VersionInfo target = readyVersions.get(hash);
                ProjectInfo project = installed != null ? projects.get(installed.projectId()) : null;
                lines.add(formatPluginLine(jar, installed, target, project, null, "✓", COLOR_READY));
            }
        }

        appendHeader(lines, "• Waiting", waitingCount, COLOR_WAITING);
        for (String jar : result.noBuild()) {
            String hash = jarToHash.get(jar);
            VersionInfo installed = knownVersions.get(hash);
            ProjectInfo project = installed != null ? projects.get(installed.projectId()) : null;
            String newestMc = installed != null ? newestMcByProject.get(installed.projectId()) : null;
            lines.add(formatPluginLine(jar, installed, null, project, newestMc, "•", COLOR_WAITING));
        }

        appendHeader(lines, "? Unknown", unknownCount, COLOR_UNKNOWN);
        for (String jar : result.unidentified()) {
            lines.add(Component.text("  ? " + jar, COLOR_UNKNOWN)
                    .append(Component.text(" (not on Modrinth)", NamedTextColor.GRAY)));
        }

        if (readyCount == 0 && total > 0) {
            lines.add(Component.text("Check that the version number is correct.", NamedTextColor.GRAY));
        }
        lines.add(Component.text("Ready means a build is listed, not that it is bug free.", NamedTextColor.GRAY));
        return lines;
    }

    private static void appendHeader(List<Component> lines, String title, int count, TextColor color) {
        Component header = Component.text(title + " (" + count + ")", color, TextDecoration.BOLD);
        if (count == 0) {
            header = header.append(Component.text(": none", NamedTextColor.GRAY));
        }
        lines.add(header);
    }

    private static Component formatPluginLine(
            String jar,
            VersionInfo installed,
            VersionInfo target,
            ProjectInfo project,
            String newestMc,
            String symbol,
            TextColor color) {
        String name = (project != null && project.title() != null && !project.title().isEmpty())
                ? project.title()
                : jar;
        Component line = Component.text("  " + symbol + " " + name, color);
        if (installed != null && installed.versionNumber() != null) {
            line = line.append(Component.text(" " + installed.versionNumber(), NamedTextColor.GRAY));
        }
        if (target != null && target.versionNumber() != null) {
            line = line.append(Component.text(" -> " + target.versionNumber(), color));
            if ("beta".equalsIgnoreCase(target.versionType()) || "alpha".equalsIgnoreCase(target.versionType())) {
                line = line.append(Component.text(" [" + target.versionType().toLowerCase() + "]", COLOR_WAITING));
            }
        } else if (newestMc != null) {
            line = line.append(Component.text(" (newest MC: " + newestMc + ")", NamedTextColor.GRAY));
        }
        String linkTarget = (project != null && project.slug() != null && !project.slug().isEmpty())
                ? project.slug()
                : (installed != null ? installed.projectId() : null);
        String url = Classifier.versionUrl(linkTarget, target != null ? target.id() : null);
        if (url != null) {
            line = line.append(Component.text(" "))
                    .append(openLink("[open]", url, "Open on Modrinth: " + url));
        }
        return line;
    }

    private static Component openLink(String label, String url, String hover) {
        return Component.text(label, COLOR_LINK)
                .clickEvent(ClickEvent.openUrl(url))
                .hoverEvent(HoverEvent.showText(Component.text(hover)));
    }

    private void sendMessages(CommandSender sender, List<Component> lines) {
        if (!isEnabled()) {
            return;
        }
        Bukkit.getScheduler().runTask(this, () -> {
            for (Component line : lines) {
                sender.sendMessage(line);
            }
        });
    }
}
