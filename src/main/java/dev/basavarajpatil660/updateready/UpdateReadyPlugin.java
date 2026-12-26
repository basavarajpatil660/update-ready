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
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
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
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

public final class UpdateReadyPlugin extends JavaPlugin {
    private static final String MODRINTH_VERSION_FILES = "https://api.modrinth.com/v2/version_files";
    private static final String MODRINTH_VERSION_FILES_UPDATE = "https://api.modrinth.com/v2/version_files/update";
    private static final String MODRINTH_PROJECTS = "https://api.modrinth.com/v2/projects?ids=";
    private static final String MODRINTH_PROJECT_VERSIONS = "https://api.modrinth.com/v2/project/";
    private static final String MODRINTH_GAME_VERSIONS = "https://api.modrinth.com/v2/tag/game_version";
    private static final String MODRINTH_SEARCH = "https://api.modrinth.com/v2/search?query=";
    private static final String GITHUB_URL = "https://github.com/basavarajpatil660";
    // No Modrinth slug exists in this repo (API returned 404); fallback URL as requested.
    private static final String MODRINTH_SELF_URL = "https://modrinth.com/plugin/update-ready";
    private static final List<String> SUBCOMMANDS = List.of(
            "help", "check", "missing", "info", "changelog", "find", "ignore", "unignore", "export");
    private static final TextColor COLOR_READY = TextColor.color(0x6FCF7C);
    private static final TextColor COLOR_WAITING = TextColor.color(0xE3B35A);
    private static final TextColor COLOR_UNKNOWN = TextColor.color(0xAAAAAA);
    private static final TextColor COLOR_LINK = TextColor.color(0x6CC8D6);
    private static final TextColor COLOR_ERROR = TextColor.color(0xE57373);
    private static final int BAR_WIDTH = 10;
    private static final List<String> LOADERS = List.of("paper", "purpur", "spigot", "bukkit");
    private static final int PROJECT_BATCH_SIZE = 50;
    private static final Gson GSON = new Gson();
    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final long GAME_VERSION_CACHE_MS = Duration.ofHours(6).toMillis();
    private static final DateTimeFormatter EXPORT_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean fetchingGameVersions = new AtomicBoolean(false);
    private volatile GameVersionCache gameVersionCache;
    private volatile Path selfJar;

    private record GameVersionCache(Set<String> versions, String latestRelease, long fetchedAt, boolean fresh) {}
    private record VersionCheck(boolean abort, Component message) {}

    @Override
    public void onEnable() {
        selfJar = getFile().toPath().toAbsolutePath().normalize();
        warmGameVersionsAsync();
    }

    private void warmGameVersionsAsync() {
        if (!fetchingGameVersions.compareAndSet(false, true)) {
            return;
        }
        String ua = userAgent();
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            try {
                fetchAndCacheGameVersions(ua);
            } catch (Exception e) {
                getLogger().warning("Failed to fetch Modrinth game versions: " + e.getMessage());
            } finally {
                fetchingGameVersions.set(false);
            }
        });
    }

    private GameVersionCache getOrFetchGameVersions(String userAgent) {
        GameVersionCache cache = gameVersionCache;
        if (cache != null && System.currentTimeMillis() - cache.fetchedAt() <= GAME_VERSION_CACHE_MS) {
            return cache;
        }
        try {
            return fetchAndCacheGameVersions(userAgent);
        } catch (Exception e) {
            getLogger().warning("Failed to fetch Modrinth game versions: " + e.getMessage());
            return cache != null ? new GameVersionCache(cache.versions(), cache.latestRelease(), cache.fetchedAt(), false) : null;
        }
    }

    private GameVersionCache fetchAndCacheGameVersions(String userAgent) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(MODRINTH_GAME_VERSIONS))
                .timeout(TIMEOUT)
                .header("User-Agent", userAgent)
                .GET()
                .build();
        String responseBody = sendRequest(request, MODRINTH_GAME_VERSIONS);
        JsonArray array = JsonParser.parseString(responseBody).getAsJsonArray();
        Set<String> releases = new LinkedHashSet<>();
        for (JsonElement element : array) {
            JsonObject obj = element.getAsJsonObject();
            String type = getString(obj, "version_type");
            String version = getString(obj, "version");
            if ("release".equals(type) && version != null && !version.isEmpty()) {
                releases.add(version);
            }
        }
        if (releases.isEmpty()) {
            throw new IOException("Modrinth returned an empty game version list");
        }
        String latest = Classifier.newestGameVersion(releases);
        GameVersionCache fresh = new GameVersionCache(Set.copyOf(releases), latest, System.currentTimeMillis(), true);
        gameVersionCache = fresh;
        return fresh;
    }

    private VersionCheck validateGameVersion(String version, String userAgent) {
        GameVersionCache cache = getOrFetchGameVersions(userAgent);
        Boolean known = cache == null ? null : Classifier.isKnownGameVersion(cache.versions(), cache.fresh(), version);
        if (known == null) {
            return new VersionCheck(false, Component.text(
                    "! Could not verify MC " + version + " (Modrinth version list unavailable).", COLOR_WAITING));
        }
        if (!known) {
            return new VersionCheck(true, Component.text(
                    "Minecraft " + version + " doesn't exist. Latest release: " + cache.latestRelease(), COLOR_WAITING));
        }
        return null;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.isOp()) {
            return List.of();
        }
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> matches = new ArrayList<>();
            for (String sub : SUBCOMMANDS) {
                if (sub.startsWith(prefix)) {
                    matches.add(sub);
                }
            }
            return matches;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2) {
            if ("check".equals(sub) || "info".equals(sub) || "changelog".equals(sub) || "ignore".equals(sub)) {
                return completePluginNames(args[1]);
            }
            if ("unignore".equals(sub)) {
                return completeIgnoredNames(args[1]);
            }
            if (Classifier.isVersion(args[0])) {
                String prefix = args[1].toLowerCase(Locale.ROOT);
                List<String> matches = new ArrayList<>();
                for (String opt : List.of("missing", "export")) {
                    if (opt.startsWith(prefix)) {
                        matches.add(opt);
                    }
                }
                return matches;
            }
        }
        return List.of();
    }

    private List<String> completePluginNames(String rawPrefix) {
        String prefix = rawPrefix.toLowerCase(Locale.ROOT);
        List<String> matches = new ArrayList<>();
        try {
            for (InstalledPlugin plugin : listInstalledPlugins(pluginsDir())) {
                if (plugin.pluginName().toLowerCase(Locale.ROOT).startsWith(prefix)) {
                    matches.add(plugin.pluginName());
                }
            }
        } catch (IOException ignored) {
            return List.of();
        }
        return matches;
    }

    private List<String> completeIgnoredNames(String rawPrefix) {
        String prefix = rawPrefix.toLowerCase(Locale.ROOT);
        List<String> matches = new ArrayList<>();
        for (String name : getConfig().getStringList("ignored")) {
            if (name != null && name.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                matches.add(name);
            }
        }
        return matches;
    }

    private Set<String> ignoredLowerSet() {
        Set<String> set = new LinkedHashSet<>();
        for (String name : getConfig().getStringList("ignored")) {
            if (name != null && !name.isBlank()) {
                set.add(name.trim().toLowerCase(Locale.ROOT));
            }
        }
        return set;
    }

    private String userAgent() {
        return "basavarajpatil660/update-ready/" + getDescription().getVersion()
                + " (https://github.com/basavarajpatil660/update-ready)";
    }

    private Path pluginsDir() {
        return getDataFolder().toPath().toAbsolutePath().getParent();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.isOp()) {
            sender.sendMessage(Component.text("Only ops can run /ur.", COLOR_ERROR));
            return true;
        }
        if (args.length == 0 || "help".equalsIgnoreCase(args[0])) {
            sendHelp(sender);
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        String[] rest = Arrays.copyOfRange(args, 1, args.length);
        switch (sub) {
            case "missing" -> {
                if (rest.length != 1 || !Classifier.isVersion(rest[0])) {
                    sender.sendMessage(Component.text("Usage: /ur missing <version>", COLOR_WAITING));
                    return true;
                }
                startReportTask(sender, new Classifier.CommandArgs(rest[0], true, false));
                return true;
            }
            case "export" -> {
                if (rest.length != 1 || !Classifier.isVersion(rest[0])) {
                    sender.sendMessage(Component.text("Usage: /ur export <version>", COLOR_WAITING));
                    return true;
                }
                startReportTask(sender, new Classifier.CommandArgs(rest[0], false, true));
                return true;
            }
            case "updates" -> {
                if (rest.length != 0) {
                    sender.sendMessage(Component.text("Usage: /ur updates", COLOR_WAITING));
                    return true;
                }
                startUpdatesTask(sender);
                return true;
            }
            case "check" -> {
                if (rest.length == 0) {
                    startUpdatesTask(sender);
                    return true;
                }
                String currentMc = Bukkit.getMinecraftVersion();
                if (rest.length == 1 && Classifier.isVersion(rest[0])) {
                    String arg = rest[0];
                    Set<String> ignored = ignoredLowerSet();
                    runAsyncTask(sender, "Checking " + arg + "...", (pluginsDir, ua) -> {
                        if (findInstalledPlugin(listInstalledPlugins(pluginsDir), arg) != null) {
                            return runSingleCheck(pluginsDir, new Classifier.CheckArgs(arg, null), currentMc, ua);
                        }
                        return runCheck(pluginsDir, new Classifier.CommandArgs(arg, false, false), ignored, ua);
                    });
                    return true;
                }
                Classifier.CheckArgs checkArgs = Classifier.parseCheckArgs(rest);
                if (checkArgs == null) {
                    sender.sendMessage(Component.text("Usage: /ur check [plugin|version] [version]", COLOR_WAITING));
                    return true;
                }
                String status = "Checking " + checkArgs.pluginQuery()
                        + (checkArgs.targetVersion() != null ? " for " + checkArgs.targetVersion() : "") + "...";
                runAsyncTask(sender, status,
                        (pluginsDir, ua) -> runSingleCheck(pluginsDir, checkArgs, currentMc, ua));
                return true;
            }
            case "info" -> {
                String query = String.join(" ", rest).trim();
                if (query.isEmpty()) {
                    sender.sendMessage(Component.text("Usage: /ur info <plugin>", COLOR_WAITING));
                    return true;
                }
                runAsyncTask(sender, "Fetching info for " + query + "...",
                        (pluginsDir, ua) -> runInfo(pluginsDir, query, ua));
                return true;
            }
            case "changelog" -> {
                String query = String.join(" ", rest).trim();
                if (query.isEmpty()) {
                    sender.sendMessage(Component.text("Usage: /ur changelog <plugin>", COLOR_WAITING));
                    return true;
                }
                runAsyncTask(sender, "Fetching changelog for " + query + "...",
                        (pluginsDir, ua) -> runChangelog(pluginsDir, query, ua));
                return true;
            }
            case "find" -> {
                String query = String.join(" ", rest).trim();
                if (query.isEmpty()) {
                    sender.sendMessage(Component.text("Usage: /ur find <name>", COLOR_WAITING));
                    return true;
                }
                runAsyncTask(sender, "Searching Modrinth for " + query + "...",
                        (pluginsDir, ua) -> runFind(query, ua));
                return true;
            }
            case "ignore" -> {
                String query = String.join(" ", rest).trim();
                if (query.isEmpty()) {
                    sender.sendMessage(Component.text("Usage: /ur ignore <plugin>", COLOR_WAITING));
                    return true;
                }
                handleIgnore(sender, query);
                return true;
            }
            case "unignore" -> {
                String query = String.join(" ", rest).trim();
                if (query.isEmpty()) {
                    sender.sendMessage(Component.text("Usage: /ur unignore <plugin>", COLOR_WAITING));
                    return true;
                }
                handleUnignore(sender, query);
                return true;
            }
            default -> {
                Classifier.CommandArgs parsed = Classifier.parseArgs(args);
                if (parsed == null) {
                    sender.sendMessage(Component.text("Unknown command or invalid version. Try /ur help", COLOR_WAITING));
                    return true;
                }
                startReportTask(sender, parsed);
                return true;
            }
        }
    }

    private void startUpdatesTask(CommandSender sender) {
        String currentMc = Bukkit.getMinecraftVersion();
        Set<String> ignored = ignoredLowerSet();
        runAsyncTask(sender, "Checking for updates on MC " + currentMc + "...",
                (pluginsDir, ua) -> runUpdates(pluginsDir, currentMc, ignored, ua));
    }

    private void startReportTask(CommandSender sender, Classifier.CommandArgs parsed) {
        Set<String> ignored = ignoredLowerSet();
        runAsyncTask(sender, "Checking plugins for " + parsed.version() + "...",
                (pluginsDir, ua) -> runCheck(pluginsDir, parsed, ignored, ua));
    }

    @FunctionalInterface
    private interface AsyncJob {
        List<Component> run(Path pluginsDir, String userAgent) throws IOException, InterruptedException;
    }

    private void runAsyncTask(CommandSender sender, String startMessage, AsyncJob job) {
        if (!running.compareAndSet(false, true)) {
            sender.sendMessage(Component.text("Check already running", COLOR_WAITING));
            return;
        }
        String ua = userAgent();
        Path dir = pluginsDir();
        sender.sendMessage(Component.text(startMessage, NamedTextColor.GRAY));
        try {
            Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
                try {
                    sendMessages(sender, job.run(dir, ua));
                } catch (Exception e) {
                    getLogger().warning("Update Ready check failed: " + e.getMessage());
                    sendMessages(sender, List.of(Component.text("! Network/check error: " + e.getMessage(), COLOR_ERROR)));
                } finally {
                    running.set(false);
                }
            });
        } catch (RuntimeException e) {
            running.set(false);
            throw e;
        }
    }

    private void sendHelp(CommandSender sender) {
        List<Component> lines = new ArrayList<>();
        lines.add(Component.text("Update Ready " + getDescription().getVersion(), COLOR_LINK, TextDecoration.BOLD)
                .append(Component.text(" · /ur", NamedTextColor.GRAY)));
        lines.add(helpLine("check", "/ur check", "Updates for the current MC version"));
        lines.add(helpLine("check <version>", "/ur check ", "Full report for a target MC version"));
        lines.add(helpLine("check <plugin> [ver]", "/ur check ", "Check one plugin and optional MC version"));
        lines.add(helpLine("missing <version>", "/ur missing ", "Only plugins blocking an upgrade"));
        lines.add(helpLine("info <plugin>", "/ur info ", "Description, author, MC versions, links"));
        lines.add(helpLine("changelog <plugin>", "/ur changelog ", "Short latest changelog and link"));
        lines.add(helpLine("find <name>", "/ur find ", "Search Modrinth for top 5 plugins"));
        lines.add(helpLine("ignore <plugin>", "/ur ignore ", "Hide a plugin from reports"));
        lines.add(helpLine("unignore <plugin>", "/ur unignore ", "Show a hidden plugin again"));
        lines.add(helpLine("export <version>", "/ur export ", "Save a report to plugins/UpdateReady/"));
        lines.add(helpLine("help", "/ur help", "Show this help message"));
        lines.add(Component.text("Links: ", NamedTextColor.GRAY)
                .append(openLink("[Modrinth]", MODRINTH_SELF_URL, "Open on Modrinth: " + MODRINTH_SELF_URL))
                .append(Component.text("  "))
                .append(openLink("[GitHub]", GITHUB_URL, "Open GitHub: " + GITHUB_URL)));
        for (Component line : lines) {
            sender.sendMessage(forSender(sender, line));
        }
    }

    private static Component helpLine(String label, String suggest, String desc) {
        return Component.text("  " + label, COLOR_LINK)
                .clickEvent(ClickEvent.suggestCommand(suggest))
                .hoverEvent(HoverEvent.showText(Component.text(desc)));
    }

    private record InstalledPlugin(String jarName, String pluginName, String version, String description,
                                   List<String> authors, Path path) {}
    private record VersionInfo(String id, String projectId, String versionNumber, String versionType,
                               String datePublished) {}
    private record ProjectInfo(String title, String slug) {}
    private record ProjectVersion(String id, String versionNumber, String versionType, String datePublished,
                                  List<String> gameVersions, String changelog, String changelogUrl) {}

    private void handleIgnore(CommandSender sender, String query) {
        List<InstalledPlugin> installed;
        try {
            installed = listInstalledPlugins(pluginsDir());
        } catch (IOException e) {
            sender.sendMessage(Component.text("! Failed to read plugins/: " + e.getMessage(), COLOR_ERROR));
            return;
        }
        InstalledPlugin plugin = findInstalledPlugin(installed, query);
        if (plugin == null) {
            sender.sendMessage(Component.text("? Plugin not found: " + query, COLOR_WAITING));
            return;
        }
        List<String> ignored = new ArrayList<>(getConfig().getStringList("ignored"));
        if (Classifier.matchesIgnore(ignoredLowerSet(), plugin.jarName(), plugin.pluginName())) {
            sender.sendMessage(Component.text(plugin.pluginName() + " is already ignored.", NamedTextColor.GRAY));
            return;
        }
        ignored.add(plugin.pluginName());
        getConfig().set("ignored", ignored);
        saveConfig();
        sender.sendMessage(forSender(sender,
                Component.text("✓ Ignored " + plugin.pluginName() + " (saved across restarts).", COLOR_READY)));
    }

    private void handleUnignore(CommandSender sender, String query) {
        List<String> ignored = new ArrayList<>(getConfig().getStringList("ignored"));
        String lowerQuery = query.trim().toLowerCase(Locale.ROOT);
        String removed = null;
        for (int i = 0; i < ignored.size(); i++) {
            String entry = ignored.get(i);
            if (entry != null && entry.trim().toLowerCase(Locale.ROOT).equals(lowerQuery)) {
                removed = ignored.remove(i);
                break;
            }
        }
        if (removed == null) {
            try {
                InstalledPlugin plugin = findInstalledPlugin(listInstalledPlugins(pluginsDir()), query);
                if (plugin != null) {
                    for (int i = 0; i < ignored.size(); i++) {
                        String raw = ignored.get(i);
                        if (raw == null) {
                            continue;
                        }
                        String entry = raw.trim().toLowerCase(Locale.ROOT);
                        if (Classifier.matchesIgnore(Set.of(entry), plugin.jarName(), plugin.pluginName())) {
                            removed = ignored.remove(i);
                            break;
                        }
                    }
                }
            } catch (IOException ignoredEx) {
                // Match strictly against saved list if plugins/ cannot be read.
            }
        }
        if (removed == null) {
            sender.sendMessage(Component.text("? Not in ignore list: " + query, COLOR_WAITING));
            return;
        }
        getConfig().set("ignored", ignored);
        saveConfig();
        sender.sendMessage(forSender(sender, Component.text("✓ Unignored " + removed + ".", COLOR_READY)));
    }

    private record HashResult(Map<String, String> jarToHash, int ignoredCount) {}

    private HashResult hashPluginJarsFiltered(Path pluginsDir, Set<String> ignoredLower) throws IOException {
        Map<String, String> jarToHash = new LinkedHashMap<>();
        int ignoredCount = 0;
        for (InstalledPlugin plugin : listInstalledPlugins(pluginsDir)) {
            if (Classifier.matchesIgnore(ignoredLower, plugin.jarName(), plugin.pluginName())) {
                ignoredCount++;
                continue;
            }
            jarToHash.put(plugin.jarName(), sha512(plugin.path()));
        }
        return new HashResult(jarToHash, ignoredCount);
    }

    private VersionInfo lookupInstalledVersion(InstalledPlugin plugin, String userAgent)
            throws IOException, InterruptedException {
        String hash = sha512(plugin.path());
        JsonObject knownBody = new JsonObject();
        knownBody.add("hashes", toJsonArray(List.of(hash)));
        knownBody.addProperty("algorithm", "sha512");
        return postForVersions(MODRINTH_VERSION_FILES, knownBody, userAgent).get(hash);
    }

    private List<Component> runInfo(Path pluginsDir, String query, String userAgent)
            throws IOException, InterruptedException {
        InstalledPlugin plugin = findInstalledPlugin(listInstalledPlugins(pluginsDir), query);
        if (plugin == null) {
            return List.of(Component.text("? Plugin not found: " + query, COLOR_WAITING));
        }
        VersionInfo installed = lookupInstalledVersion(plugin, userAgent);
        List<Component> lines = new ArrayList<>();
        if (installed == null || installed.projectId() == null) {
            lines.add(Component.text("Update Ready · " + plugin.pluginName(), COLOR_LINK, TextDecoration.BOLD));
            if (plugin.version() != null) {
                lines.add(Component.text("  Installed: ", NamedTextColor.GRAY)
                        .append(Component.text(plugin.version(), NamedTextColor.WHITE)));
            }
            if (!plugin.authors().isEmpty()) {
                lines.add(Component.text("  Author: ", NamedTextColor.GRAY)
                        .append(Component.text(String.join(", ", plugin.authors()), NamedTextColor.WHITE)));
            }
            if (plugin.description() != null && !plugin.description().isBlank()) {
                lines.add(Component.text("  " + plugin.description().trim(), NamedTextColor.GRAY));
            }
            lines.add(Component.text("  ? Unknown (not on Modrinth)", COLOR_UNKNOWN));
            return lines;
        }

        String projectUrl = MODRINTH_PROJECT_VERSIONS + URLEncoder.encode(installed.projectId(), StandardCharsets.UTF_8);
        String projectBody = sendRequest(HttpRequest.newBuilder(URI.create(projectUrl))
                .timeout(TIMEOUT).header("User-Agent", userAgent).GET().build(), projectUrl);
        JsonObject obj = JsonParser.parseString(projectBody).getAsJsonObject();

        String membersUrl = projectUrl + "/members";
        String membersBody = sendRequest(HttpRequest.newBuilder(URI.create(membersUrl))
                .timeout(TIMEOUT).header("User-Agent", userAgent).GET().build(), membersUrl);
        List<String> authors = parseMemberNames(membersBody);

        String title = sanitizeOrNull(getString(obj, "title"));
        String slug = getString(obj, "slug");
        String desc = sanitizeOrNull(getString(obj, "description"));
        List<ProjectVersion> versions = fetchProjectVersions(installed.projectId(), false, userAgent);
        Set<String> gameVersions = new LinkedHashSet<>();
        for (ProjectVersion v : versions) {
            gameVersions.addAll(v.gameVersions());
        }

        lines.add(Component.text("Update Ready · " + (title != null ? title : plugin.pluginName()),
                COLOR_LINK, TextDecoration.BOLD));
        if (desc != null && !desc.isBlank()) {
            lines.add(Component.text("  " + desc, NamedTextColor.WHITE));
        }
        if (!authors.isEmpty()) {
            lines.add(Component.text("  Author: ", NamedTextColor.GRAY)
                    .append(Component.text(String.join(", ", authors), NamedTextColor.WHITE)));
        }
        lines.add(Component.text("  Installed: ", NamedTextColor.GRAY)
                .append(Component.text(installed.versionNumber() != null ? sanitizeOrNull(installed.versionNumber()) : plugin.version(),
                        NamedTextColor.WHITE)));
        lines.add(Component.text("  MC versions: ", NamedTextColor.GRAY)
                .append(Component.text(Classifier.formatMcRange(List.copyOf(gameVersions)), NamedTextColor.WHITE)));

        Component links = Component.text("  Links: ", NamedTextColor.GRAY);
        boolean anyLink = false;
        String modrinthPage = Classifier.versionUrl(slug != null ? slug : installed.projectId(), null);
        if (modrinthPage != null) {
            links = links.append(openLink("[Modrinth]", modrinthPage, modrinthPage));
            anyLink = true;
        }
        for (String[] pair : new String[][]{
                {"Source", "source_url"}, {"Issues", "issues_url"}, {"Wiki", "wiki_url"}, {"Discord", "discord_url"}}) {
            String safe = Classifier.safeHttpUrl(getString(obj, pair[1]));
            if (safe != null) {
                if (anyLink) links = links.append(Component.text(" "));
                links = links.append(openLink("[" + pair[0] + "]", safe, safe));
                anyLink = true;
            }
        }
        if (anyLink) {
            lines.add(links);
        }
        return lines;
    }

    private List<Component> runChangelog(Path pluginsDir, String query, String userAgent)
            throws IOException, InterruptedException {
        InstalledPlugin plugin = findInstalledPlugin(listInstalledPlugins(pluginsDir), query);
        if (plugin == null) {
            return List.of(Component.text("? Plugin not found: " + query, COLOR_WAITING));
        }
        VersionInfo installed = lookupInstalledVersion(plugin, userAgent);
        if (installed == null || installed.projectId() == null) {
            return List.of(Component.text("? " + plugin.pluginName() + " not found on Modrinth.", COLOR_UNKNOWN));
        }
        ProjectInfo project = fetchProjects(Set.of(installed.projectId()), userAgent).get(installed.projectId());
        String title = (project != null && project.title() != null) ? sanitizeOrNull(project.title()) : plugin.pluginName();
        String slugOrId = (project != null && project.slug() != null) ? project.slug() : installed.projectId();

        List<ProjectVersion> versions = fetchProjectVersions(installed.projectId(), true, userAgent);
        if (versions.isEmpty()) {
            return List.of(Component.text("? No compatible versions found for " + title + ".", COLOR_WAITING));
        }
        ProjectVersion latest = versions.get(0);
        Classifier.ChangelogPreview preview = Classifier.formatChangelogLines(latest.changelog(), 8);

        List<Component> lines = new ArrayList<>();
        Component header = Component.text("Update Ready · " + title + " " + Classifier.sanitizeText(latest.versionNumber()),
                COLOR_LINK, TextDecoration.BOLD);
        String latestTag = Classifier.channelTag(latest.versionType());
        if (latestTag != null) {
            header = header.append(Component.text(" " + latestTag, COLOR_WAITING));
        }
        lines.add(header.append(Component.text(" (latest)", NamedTextColor.GRAY)));
        if (preview.lines().isEmpty()) {
            lines.add(Component.text("  No changelog text provided on Modrinth.", NamedTextColor.GRAY));
        } else {
            for (String line : preview.lines()) {
                lines.add(Component.text("  " + line, NamedTextColor.WHITE));
            }
            if (preview.truncated()) {
                lines.add(Component.text("  …", NamedTextColor.GRAY));
            }
        }
        String link = Classifier.safeHttpUrl(latest.changelogUrl());
        if (link == null) {
            link = Classifier.versionUrl(slugOrId, latest.id());
        }
        if (link != null) {
            lines.add(Component.text("  ", NamedTextColor.GRAY)
                    .append(openLink("[Full changelog]", link, "Open changelog: " + link)));
        }
        return lines;
    }

    private List<Component> runFind(String query, String userAgent) throws IOException, InterruptedException {
        String encodedQuery = URLEncoder.encode(query, StandardCharsets.UTF_8);
        String encodedFacets = URLEncoder.encode(
                "[[\"categories:paper\",\"categories:purpur\",\"categories:spigot\",\"categories:bukkit\"]]",
                StandardCharsets.UTF_8);
        String url = MODRINTH_SEARCH + encodedQuery + "&facets=" + encodedFacets + "&limit=5";
        String body = sendRequest(HttpRequest.newBuilder(URI.create(url))
                .timeout(TIMEOUT).header("User-Agent", userAgent).GET().build(), url);
        JsonArray hits = JsonParser.parseString(body).getAsJsonObject().getAsJsonArray("hits");
        if (hits == null || hits.isEmpty()) {
            return List.of(Component.text("? No Modrinth plugins found for \"" + query + "\".", COLOR_UNKNOWN));
        }
        List<Component> lines = new ArrayList<>();
        lines.add(Component.text("Update Ready · Search \"" + query + "\"", COLOR_LINK, TextDecoration.BOLD));
        for (int i = 0; i < hits.size(); i++) {
            JsonObject hit = hits.get(i).getAsJsonObject();
            String title = sanitizeOrNull(getString(hit, "title"));
            String slug = getString(hit, "slug");
            String projectId = getString(hit, "project_id");
            String author = sanitizeOrNull(getString(hit, "author"));
            String desc = sanitizeOrNull(getString(hit, "description"));
            long downloads = hit.has("downloads") && !hit.get("downloads").isJsonNull()
                    ? hit.get("downloads").getAsLong() : 0L;
            String link = Classifier.versionUrl(slug != null ? slug : projectId, null);

            Component row = Component.text("  " + (i + 1) + ". ", NamedTextColor.GRAY);
            row = link != null
                    ? row.append(openLink(title != null ? title : slug, link, "Open on Modrinth: " + link))
                    : row.append(Component.text(title != null ? title : "?", COLOR_LINK));
            if (author != null && !author.isBlank()) {
                row = row.append(Component.text(" by " + author, NamedTextColor.GRAY));
            }
            row = row.append(Component.text(" · " + Classifier.formatDownloads(downloads) + " dl", NamedTextColor.GRAY));
            lines.add(row);
            if (desc != null && !desc.isBlank()) {
                String shortDesc = desc.trim().replaceAll("\\s+", " ");
                if (shortDesc.length() > 90) {
                    shortDesc = shortDesc.substring(0, 89).trim() + "…";
                }
                lines.add(Component.text("     " + shortDesc, NamedTextColor.GRAY));
            }
        }
        return lines;
    }

    private static List<String> parseMemberNames(String membersJson) {
        JsonArray members = JsonParser.parseString(membersJson).getAsJsonArray();
        List<String> owners = new ArrayList<>();
        List<String> others = new ArrayList<>();
        for (JsonElement el : members) {
            JsonObject obj = el.getAsJsonObject();
            JsonObject user = obj.has("user") && obj.get("user").isJsonObject() ? obj.getAsJsonObject("user") : null;
            String name = user != null ? sanitizeOrNull(getString(user, "username")) : null;
            if (name == null || name.isBlank()) {
                continue;
            }
            if ("owner".equalsIgnoreCase(getString(obj, "role"))) {
                owners.add(name);
            } else {
                others.add(name);
            }
        }
        owners.addAll(others);
        return owners.size() > 5 ? owners.subList(0, 5) : owners;
    }

    private static List<String> getStringList(JsonObject obj, String key) {
        JsonElement el = obj.get(key);
        if (el == null || !el.isJsonArray()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (JsonElement item : el.getAsJsonArray()) {
            if (item != null && !item.isJsonNull()) {
                out.add(item.getAsString());
            }
        }
        return out;
    }

    private List<Component> runUpdates(Path pluginsDir, String currentMc, Set<String> ignored, String userAgent)
            throws IOException, InterruptedException {
        HashResult hashed = hashPluginJarsFiltered(pluginsDir, ignored);
        Map<String, String> jarToHash = hashed.jarToHash();
        if (jarToHash.isEmpty()) {
            String msg = hashed.ignoredCount() > 0
                    ? "All installed plugins are ignored (" + hashed.ignoredCount() + " ignored)."
                    : "No .jar files found in plugins/.";
            return List.of(Component.text(msg, COLOR_WAITING));
        }

        JsonObject knownBody = new JsonObject();
        knownBody.add("hashes", toJsonArray(Set.copyOf(jarToHash.values())));
        knownBody.addProperty("algorithm", "sha512");
        Map<String, VersionInfo> knownVersions = postForVersions(MODRINTH_VERSION_FILES, knownBody, userAgent);

        Map<String, VersionInfo> latestVersions = Map.of();
        Map<String, ProjectInfo> projects = Map.of();
        if (!knownVersions.isEmpty()) {
            JsonObject updateBody = new JsonObject();
            updateBody.add("hashes", toJsonArray(knownVersions.keySet()));
            updateBody.addProperty("algorithm", "sha512");
            updateBody.add("loaders", toJsonArray(LOADERS));
            updateBody.add("game_versions", toJsonArray(List.of(currentMc)));
            latestVersions = postForVersions(MODRINTH_VERSION_FILES_UPDATE, updateBody, userAgent);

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

        List<String> updates = new ArrayList<>();
        List<String> upToDate = new ArrayList<>();
        List<String> unknown = new ArrayList<>();
        for (Map.Entry<String, String> entry : jarToHash.entrySet()) {
            String jar = entry.getKey();
            String hash = entry.getValue();
            VersionInfo installed = knownVersions.get(hash);
            if (installed == null) {
                unknown.add(jar);
                continue;
            }
            VersionInfo latest = latestVersions.get(hash);
            if (latest != null && Classifier.isNewerVersion(
                    installed.id(), installed.datePublished(), latest.id(), latest.datePublished())) {
                updates.add(jar);
            } else {
                upToDate.add(jar);
            }
        }
        updates.sort(String.CASE_INSENSITIVE_ORDER);
        upToDate.sort(String.CASE_INSENSITIVE_ORDER);
        unknown.sort(String.CASE_INSENSITIVE_ORDER);

        int total = updates.size() + upToDate.size() + unknown.size();
        List<Component> lines = new ArrayList<>();
        lines.add(Component.text("Update Ready", COLOR_LINK, TextDecoration.BOLD)
                .append(Component.text(" · Updates for MC " + currentMc, NamedTextColor.GRAY)));
        lines.add(progressLine(upToDate.size(), total, "up to date")
                .append(Component.text(" · ", NamedTextColor.GRAY))
                .append(Component.text("• " + updates.size() + " updates", COLOR_WAITING))
                .append(Component.text(" · ", NamedTextColor.GRAY))
                .append(Component.text("? " + unknown.size() + " unknown", COLOR_UNKNOWN)));

        appendHeader(lines, "• Update available", updates.size(), COLOR_WAITING);
        for (String jar : updates) {
            String hash = jarToHash.get(jar);
            VersionInfo installed = knownVersions.get(hash);
            VersionInfo latest = latestVersions.get(hash);
            ProjectInfo project = installed != null ? projects.get(installed.projectId()) : null;
            lines.add(formatPluginLine(jar, installed, latest, project, null, "•", COLOR_WAITING));
        }
        appendHeader(lines, "✓ Up to date", upToDate.size(), COLOR_READY);
        for (String jar : upToDate) {
            String hash = jarToHash.get(jar);
            VersionInfo installed = knownVersions.get(hash);
            ProjectInfo project = installed != null ? projects.get(installed.projectId()) : null;
            lines.add(formatPluginLine(jar, installed, null, project, null, "✓", COLOR_READY));
        }
        if (!unknown.isEmpty()) {
            appendHeader(lines, "? Unknown", unknown.size(), COLOR_UNKNOWN);
            for (String jar : unknown) {
                lines.add(Component.text("  ? " + jar, COLOR_UNKNOWN)
                        .append(Component.text(" (not on Modrinth)", NamedTextColor.GRAY)));
            }
        }
        if (hashed.ignoredCount() > 0) {
            lines.add(Component.text("(" + hashed.ignoredCount() + " ignored)", NamedTextColor.GRAY));
        }
        return lines;
    }

    private List<Component> runSingleCheck(Path pluginsDir, Classifier.CheckArgs checkArgs, String currentMc,
                                           String userAgent) throws IOException, InterruptedException {
        VersionCheck versionCheck = checkArgs.targetVersion() != null
                ? validateGameVersion(checkArgs.targetVersion(), userAgent)
                : null;
        if (versionCheck != null && versionCheck.abort()) {
            return List.of(versionCheck.message());
        }

        List<InstalledPlugin> installedPlugins = listInstalledPlugins(pluginsDir);
        InstalledPlugin plugin = findInstalledPlugin(installedPlugins, checkArgs.pluginQuery());
        if (plugin == null) {
            return List.of(Component.text("? Plugin not found: " + checkArgs.pluginQuery(), COLOR_WAITING)
                    .append(Component.text(" (use tab-complete for installed plugins)", NamedTextColor.GRAY)));
        }

        VersionInfo installed = lookupInstalledVersion(plugin, userAgent);

        List<Component> lines = new ArrayList<>();
        if (versionCheck != null) {
            lines.add(versionCheck.message());
        }
        if (installed == null || installed.projectId() == null) {
            lines.add(Component.text("Update Ready · " + plugin.pluginName(), COLOR_LINK, TextDecoration.BOLD));
            lines.add(Component.text("  Installed: " + (plugin.version() != null ? plugin.version() : plugin.jarName()),
                    NamedTextColor.GRAY));
            lines.add(Component.text("  ? Unknown (not on Modrinth)", COLOR_UNKNOWN));
            return lines;
        }

        Map<String, ProjectInfo> projects = fetchProjects(Set.of(installed.projectId()), userAgent);
        ProjectInfo project = projects.get(installed.projectId());
        String displayName = (project != null && project.title() != null) ? project.title() : plugin.pluginName();
        String slugOrId = (project != null && project.slug() != null) ? project.slug() : installed.projectId();

        List<ProjectVersion> versions = fetchProjectVersions(installed.projectId(), false, userAgent);
        ProjectVersion newestForCurrent = newestMatchingVersion(versions, currentMc);
        ProjectVersion newestOverall = versions.isEmpty() ? null : versions.get(0);
        ProjectVersion newestShown = newestForCurrent != null ? newestForCurrent : newestOverall;

        Set<String> allMcVersions = new LinkedHashSet<>();
        for (ProjectVersion v : versions) {
            allMcVersions.addAll(v.gameVersions());
        }
        String newestMc = Classifier.newestGameVersion(allMcVersions);

        lines.add(Component.text("Update Ready · " + displayName, COLOR_LINK, TextDecoration.BOLD));
        lines.add(Component.text("  Installed: ", NamedTextColor.GRAY)
                .append(Component.text(installed.versionNumber() != null ? installed.versionNumber() : plugin.version(),
                        NamedTextColor.WHITE)));

        if (newestShown != null) {
            boolean hasUpdate = Classifier.isNewerVersion(
                    installed.id(), installed.datePublished(), newestShown.id(), newestShown.datePublished());
            String scopeLabel = newestForCurrent != null ? " (for MC " + currentMc + ")" : " (latest overall)";
            String url = Classifier.versionUrl(slugOrId, newestShown.id());
            Component newestLine = Component.text("  Newest: ", NamedTextColor.GRAY)
                    .append(Component.text(Classifier.sanitizeText(newestShown.versionNumber()) + scopeLabel,
                            hasUpdate ? COLOR_WAITING : COLOR_READY));
            String newestTag = Classifier.channelTag(newestShown.versionType());
            if (newestTag != null) {
                newestLine = newestLine.append(Component.text(" " + newestTag, COLOR_WAITING));
            }
            if (hasUpdate) {
                newestLine = newestLine.append(Component.text(" · update available", COLOR_WAITING));
            } else {
                newestLine = newestLine.append(Component.text(" · up to date", COLOR_READY));
            }
            if (url != null) {
                newestLine = newestLine.append(Component.text(" "))
                        .append(openLink("[download]", url, "Open version page: " + url));
            }
            lines.add(newestLine);
        }

        if (checkArgs.targetVersion() != null) {
            String target = checkArgs.targetVersion();
            ProjectVersion match = newestMatchingVersion(versions, target);
            if (match != null) {
                String url = Classifier.versionUrl(slugOrId, match.id());
                Component supportLine = Component.text("  ✓ Supports MC " + target + ": " + Classifier.sanitizeText(match.versionNumber()),
                        COLOR_READY);
                String matchTag = Classifier.channelTag(match.versionType());
                if (matchTag != null) {
                    supportLine = supportLine.append(Component.text(" " + matchTag, COLOR_WAITING));
                }
                if (url != null) {
                    supportLine = supportLine.append(Component.text(" "))
                            .append(openLink("[open]", url, "Open version page: " + url));
                }
                lines.add(supportLine);
            } else {
                String projectUrl = Classifier.versionUrl(slugOrId, null);
                Component waitLine = Component.text("  • Waiting for MC " + target, COLOR_WAITING);
                if (newestMc != null) {
                    waitLine = waitLine.append(Component.text(" (newest MC: " + newestMc + ")", NamedTextColor.GRAY));
                }
                if (projectUrl != null) {
                    waitLine = waitLine.append(Component.text(" "))
                            .append(openLink("[open]", projectUrl, "Open project page: " + projectUrl));
                }
                lines.add(waitLine);
            }
        }
        return lines;
    }

    private List<InstalledPlugin> listInstalledPlugins(Path pluginsDir) throws IOException {
        if (pluginsDir == null || !Files.isDirectory(pluginsDir)) {
            throw new IOException("plugins/ folder not found.");
        }
        List<InstalledPlugin> result = new ArrayList<>();
        try (Stream<Path> files = Files.list(pluginsDir)) {
            List<Path> jars = files
                    .filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar"))
                    .sorted()
                    .toList();
            for (Path jar : jars) {
                if (selfJar != null && (jar.toAbsolutePath().normalize().equals(selfJar)
                        || jar.getFileName().toString().equalsIgnoreCase(selfJar.getFileName().toString()))) {
                    continue;
                }
                InstalledPlugin meta = readPluginMeta(jar);
                if (meta.pluginName().equalsIgnoreCase(getName())) {
                    continue;
                }
                result.add(meta);
            }
        }
        result.sort(Comparator.comparing(InstalledPlugin::pluginName, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    private static InstalledPlugin readPluginMeta(Path jarPath) {
        String jarName = jarPath.getFileName().toString();
        String fallbackName = jarName.substring(0, jarName.length() - 4);
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            JarEntry entry = jar.getJarEntry("paper-plugin.yml");
            if (entry == null) {
                entry = jar.getJarEntry("plugin.yml");
            }
            if (entry != null) {
                try (InputStream in = jar.getInputStream(entry);
                     InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                    YamlConfiguration yaml = YamlConfiguration.loadConfiguration(reader);
                    String name = yaml.getString("name");
                    if (name == null || name.isBlank()) {
                        name = fallbackName;
                    }
                    String version = yaml.getString("version");
                    String description = yaml.getString("description");
                    List<String> authors = new ArrayList<>(yaml.getStringList("authors"));
                    String singleAuthor = yaml.getString("author");
                    if (singleAuthor != null && !singleAuthor.isBlank() && !authors.contains(singleAuthor)) {
                        authors.add(0, singleAuthor);
                    }
                    return new InstalledPlugin(jarName, name.trim(), version, description, authors, jarPath);
                }
            }
        } catch (IOException ignored) {
            // Fall back to jar filename if metadata cannot be read.
        }
        return new InstalledPlugin(jarName, fallbackName, null, null, List.of(), jarPath);
    }

    private static InstalledPlugin findInstalledPlugin(List<InstalledPlugin> plugins, String rawQuery) {
        String query = rawQuery.trim().toLowerCase(Locale.ROOT);
        String compactQuery = query.replaceAll("[\\s_-]+", "");
        for (InstalledPlugin p : plugins) {
            String baseJar = p.jarName().toLowerCase(Locale.ROOT);
            String noExt = baseJar.endsWith(".jar") ? baseJar.substring(0, baseJar.length() - 4) : baseJar;
            if (p.pluginName().toLowerCase(Locale.ROOT).equals(query)
                    || baseJar.equals(query)
                    || noExt.equals(query)) {
                return p;
            }
        }
        for (InstalledPlugin p : plugins) {
            if (p.pluginName().toLowerCase(Locale.ROOT).replaceAll("[\\s_-]+", "").equals(compactQuery)) {
                return p;
            }
        }
        InstalledPlugin prefixMatch = null;
        for (InstalledPlugin p : plugins) {
            if (p.pluginName().toLowerCase(Locale.ROOT).startsWith(query)) {
                if (prefixMatch != null) {
                    return null;
                }
                prefixMatch = p;
            }
        }
        return prefixMatch;
    }

    private static ProjectVersion newestMatchingVersion(List<ProjectVersion> versions, String mcVersion) {
        for (ProjectVersion v : versions) {
            if (v.gameVersions().contains(mcVersion)) {
                return v;
            }
        }
        return null;
    }

    private List<ProjectVersion> fetchProjectVersions(String projectId, boolean includeChangelog, String userAgent)
            throws IOException, InterruptedException {
        String encodedLoaders = URLEncoder.encode(GSON.toJson(toJsonArray(LOADERS)), StandardCharsets.UTF_8);
        String url = MODRINTH_PROJECT_VERSIONS + URLEncoder.encode(projectId, StandardCharsets.UTF_8)
                + "/version?loaders=" + encodedLoaders + "&include_changelog=" + includeChangelog;
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(TIMEOUT)
                .header("User-Agent", userAgent)
                .GET()
                .build();
        String responseBody = sendRequest(request, url);
        JsonArray array = JsonParser.parseString(responseBody).getAsJsonArray();
        List<ProjectVersion> result = new ArrayList<>(array.size());
        for (JsonElement element : array) {
            JsonObject obj = element.getAsJsonObject();
            result.add(new ProjectVersion(
                    getString(obj, "id"),
                    getString(obj, "version_number"),
                    getString(obj, "version_type"),
                    getString(obj, "date_published"),
                    getStringList(obj, "game_versions"),
                    getString(obj, "changelog"),
                    getString(obj, "changelog_url")));
        }
        result.sort((a, b) -> comparePublishedDatesDesc(a.datePublished(), b.datePublished()));
        return result;
    }

    private static int comparePublishedDatesDesc(String a, String b) {
        if (a == null && b == null) return 0;
        if (a == null) return 1;
        if (b == null) return -1;
        try {
            return Instant.parse(b).compareTo(Instant.parse(a));
        } catch (Exception ignored) {
            return b.compareTo(a);
        }
    }

    private List<Component> runCheck(Path pluginsDir, Classifier.CommandArgs parsed, Set<String> ignored, String userAgent)
            throws IOException, InterruptedException {
        String targetVersion = parsed.version();
        VersionCheck versionCheck = validateGameVersion(targetVersion, userAgent);
        if (versionCheck != null && versionCheck.abort()) {
            return List.of(versionCheck.message());
        }
        HashResult hashed = hashPluginJarsFiltered(pluginsDir, ignored);
        Map<String, String> jarToHash = hashed.jarToHash();
        if (jarToHash.isEmpty()) {
            String msg = hashed.ignoredCount() > 0
                    ? "All installed plugins are ignored (" + hashed.ignoredCount() + " ignored)."
                    : "No .jar files found in plugins/.";
            return List.of(Component.text(msg, COLOR_WAITING));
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
        if (versionCheck != null) {
            lines.add(0, versionCheck.message());
        }
        if (hashed.ignoredCount() > 0) {
            lines.add(Component.text("(" + hashed.ignoredCount() + " ignored)", NamedTextColor.GRAY));
        }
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
                    getString(obj, "version_type"),
                    getString(obj, "date_published")));
        }
        return result;
    }

    private Map<String, ProjectInfo> fetchProjects(Set<String> projectIds, String userAgent)
            throws IOException, InterruptedException {
        Map<String, ProjectInfo> result = new HashMap<>();
        List<String> allIds = new ArrayList<>(projectIds);
        for (int start = 0; start < allIds.size(); start += PROJECT_BATCH_SIZE) {
            List<String> batch = allIds.subList(start, Math.min(allIds.size(), start + PROJECT_BATCH_SIZE));
            String encodedIds = URLEncoder.encode(GSON.toJson(toJsonArray(batch)), StandardCharsets.UTF_8);
            String url = MODRINTH_PROJECTS + encodedIds;
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(TIMEOUT)
                    .header("User-Agent", userAgent)
                    .GET()
                    .build();
            String responseBody = sendRequest(request, url);
            JsonArray array = JsonParser.parseString(responseBody).getAsJsonArray();
            for (JsonElement element : array) {
                JsonObject obj = element.getAsJsonObject();
                String id = getString(obj, "id");
                if (id != null) {
                    result.put(id, new ProjectInfo(sanitizeOrNull(getString(obj, "title")), getString(obj, "slug")));
                }
            }
        }
        return result;
    }

    private String fetchNewestGameVersion(String projectId, String userAgent)
            throws IOException, InterruptedException {
        List<ProjectVersion> versions = fetchProjectVersions(projectId, false, userAgent);
        List<String> gameVersions = new ArrayList<>();
        for (ProjectVersion v : versions) {
            gameVersions.addAll(v.gameVersions());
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
        long remaining = parseHeaderLong(response, "X-Ratelimit-Remaining", -1L);
        if (remaining == 0L) {
            long resetSec = Math.min(5L, parseHeaderLong(response, "X-Ratelimit-Reset", 1L));
            if (resetSec > 0L) {
                Thread.sleep(resetSec * 1000L);
            }
        }
        return response.body();
    }

    private static long parseHeaderLong(HttpResponse<?> response, String name, long fallback) {
        try {
            return response.headers().firstValueAsLong(name).orElse(fallback);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static String sanitizeOrNull(String value) {
        return value == null ? null : Classifier.sanitizeText(value);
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

        lines.add(progressLine(readyCount, total, "ready")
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
            line = line.append(Component.text(" " + Classifier.sanitizeText(installed.versionNumber()), NamedTextColor.GRAY));
        }
        if (target != null && target.versionNumber() != null) {
            line = line.append(Component.text(" -> " + Classifier.sanitizeText(target.versionNumber()), color));
            String tag = Classifier.channelTag(target.versionType());
            if (tag != null) {
                line = line.append(Component.text(" " + tag, COLOR_WAITING));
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

    private static Component progressLine(int count, int total, String label) {
        String bar = Classifier.progressBar(count, total, BAR_WIDTH);
        int emptyStart = bar.indexOf('░');
        Component barComponent = emptyStart < 0
                ? Component.text(bar, COLOR_READY)
                : Component.text(bar.substring(0, emptyStart), COLOR_READY)
                        .append(Component.text(bar.substring(emptyStart), NamedTextColor.DARK_GRAY));
        return Component.text("[", NamedTextColor.GRAY)
                .append(barComponent)
                .append(Component.text("] ", NamedTextColor.GRAY))
                .append(Component.text(count + " of " + total + " " + label, NamedTextColor.WHITE));
    }

    private static Component openLink(String label, String url, String hover) {
        return Component.text(label, COLOR_LINK)
                .clickEvent(ClickEvent.openUrl(url))
                .hoverEvent(HoverEvent.showText(Component.text(hover)));
    }

    private static Component forSender(CommandSender sender, Component component) {
        if (!(sender instanceof ConsoleCommandSender)) {
            return component;
        }
        return component.replaceText(b -> b.match("[✓•·█░…]")
                .replacement((match, builder) -> Component.text(Classifier.toAsciiSymbols(match.group()))));
    }

    private void sendMessages(CommandSender sender, List<Component> lines) {
        if (!isEnabled()) {
            return;
        }
        try {
            Bukkit.getScheduler().runTask(this, () -> {
                for (Component line : lines) {
                    sender.sendMessage(forSender(sender, line));
                }
            });
        } catch (RuntimeException ignored) {
            // Plugin may disable concurrently during server shutdown.
        }
    }
}
