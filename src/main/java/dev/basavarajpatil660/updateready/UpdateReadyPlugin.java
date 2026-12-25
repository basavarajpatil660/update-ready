package dev.basavarajpatil660.updateready;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public final class UpdateReadyPlugin extends JavaPlugin {
    private static final String MODRINTH_VERSION_FILES = "https://api.modrinth.com/v2/version_files";
    private static final String MODRINTH_VERSION_FILES_UPDATE = "https://api.modrinth.com/v2/version_files/update";
    private static final List<String> LOADERS = List.of("paper", "purpur", "spigot", "bukkit");
    private static final Pattern VERSION_PATTERN = Pattern.compile("^\\d+\\.\\d+(?:\\.\\d+)?$");
    private static final Gson GSON = new Gson();
    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
    private final AtomicBoolean running = new AtomicBoolean(false);

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.isOp()) {
            sender.sendMessage("Only ops can run /updateready.");
            return true;
        }
        if (args.length != 1 || !VERSION_PATTERN.matcher(args[0]).matches()) {
            sender.sendMessage("Usage: /updateready <version> (for example: 1.21.4 or 26.4)");
            return true;
        }
        if (!running.compareAndSet(false, true)) {
            sender.sendMessage("Check already running");
            return true;
        }

        String targetVersion = args[0];
        String userAgent = "basavarajpatil660/update-ready/" + getDescription().getVersion();
        Path pluginsDir = getDataFolder().toPath().toAbsolutePath().getParent();
        sender.sendMessage("Checking plugins for " + targetVersion + "...");

        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            try {
                List<String> lines = runCheck(pluginsDir, targetVersion, userAgent);
                sendLines(sender, lines);
            } catch (Exception e) {
                getLogger().warning("Update Ready check failed: " + e.getMessage());
                sendLines(sender, List.of("Update Ready failed: " + e.getMessage()));
            } finally {
                running.set(false);
            }
        });
        return true;
    }

    private List<String> runCheck(Path pluginsDir, String targetVersion, String userAgent)
            throws IOException, InterruptedException {
        Map<String, String> jarToHash = hashPluginJars(pluginsDir);
        if (jarToHash.isEmpty()) {
            return List.of("No .jar files found in plugins/.");
        }

        Set<String> hashes = Set.copyOf(jarToHash.values());

        JsonObject knownBody = new JsonObject();
        knownBody.add("hashes", toJsonArray(hashes));
        knownBody.addProperty("algorithm", "sha512");
        Set<String> knownHashes = postForHashKeys(MODRINTH_VERSION_FILES, knownBody, userAgent);
        Set<String> readyHashes = Set.of();
        if (!knownHashes.isEmpty()) {
            JsonObject updateBody = new JsonObject();
            updateBody.add("hashes", toJsonArray(knownHashes));
            updateBody.addProperty("algorithm", "sha512");
            updateBody.add("loaders", toJsonArray(LOADERS));
            updateBody.add("game_versions", toJsonArray(List.of(targetVersion)));
            readyHashes = postForHashKeys(MODRINTH_VERSION_FILES_UPDATE, updateBody, userAgent);
        }

        Classifier.Result result = Classifier.classify(jarToHash, knownHashes, readyHashes);
        return formatReport(targetVersion, result);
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

    private Set<String> postForHashKeys(String url, JsonObject body, String userAgent)
            throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(TIMEOUT)
                .header("Content-Type", "application/json")
                .header("User-Agent", userAgent)
                .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(body)))
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        int status = response.statusCode();
        if (status == 429) {
            throw new IOException("Modrinth rate limit hit (HTTP 429). Try again shortly.");
        }
        if (status < 200 || status >= 300) {
            throw new IOException("Modrinth returned HTTP " + status + " for " + url);
        }
        return JsonParser.parseString(response.body()).getAsJsonObject().keySet();
    }

    private static JsonArray toJsonArray(Iterable<String> items) {
        JsonArray array = new JsonArray();
        for (String item : items) {
            array.add(item);
        }
        return array;
    }

    private static List<String> formatReport(String targetVersion, Classifier.Result result) {
        List<String> lines = new ArrayList<>();
        lines.add("Update Ready report for " + targetVersion + ":");
        appendSection(lines, "Ready", result.ready());
        appendSection(lines, "No build listed", result.noBuild());
        appendSection(lines, "Unidentified", result.unidentified());
        if (result.ready().isEmpty()) {
            lines.add("Check that the version number is correct.");
        }
        lines.add("Ready means a build is listed, not that it is bug free.");
        return lines;
    }

    private static void appendSection(List<String> lines, String title, List<String> jars) {
        lines.add(title + " (" + jars.size() + "): " + (jars.isEmpty() ? "none" : String.join(", ", jars)));
    }

    private void sendLines(CommandSender sender, List<String> lines) {
        if (!isEnabled()) {
            return;
        }
        Bukkit.getScheduler().runTask(this, () -> {
            for (String line : lines) {
                sender.sendMessage(line);
            }
        });
    }
}
