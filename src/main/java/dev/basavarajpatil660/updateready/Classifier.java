package dev.basavarajpatil660.updateready;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

final class Classifier {
    private static final Pattern VERSION_PATTERN = Pattern.compile("^\\d+\\.\\d+(?:\\.\\d+)?$");
    static final String MODRINTH_PROJECT_URL = "https://modrinth.com/project/";

    record Result(List<String> ready, List<String> noBuild, List<String> unidentified) {}
    record CommandArgs(String version, boolean missingOnly, boolean export) {}
    record CheckArgs(String pluginQuery, String targetVersion) {}

    private Classifier() {}

    static boolean isVersion(String value) {
        return value != null && VERSION_PATTERN.matcher(value).matches();
    }

    static CommandArgs parseArgs(String[] args) {
        if (args == null || args.length == 0 || args.length > 2) {
            return null;
        }
        String version = args[0];
        if (!isVersion(version)) {
            return null;
        }
        boolean missingOnly = false;
        boolean export = false;
        if (args.length == 2) {
            if ("missing".equalsIgnoreCase(args[1])) {
                missingOnly = true;
            } else if ("export".equalsIgnoreCase(args[1])) {
                export = true;
            } else {
                return null;
            }
        }
        return new CommandArgs(version, missingOnly, export);
    }

    static CheckArgs parseCheckArgs(String[] argsAfterSubcommand) {
        if (argsAfterSubcommand == null || argsAfterSubcommand.length == 0) {
            return null;
        }
        String targetVersion = null;
        int end = argsAfterSubcommand.length;
        if (end >= 2 && isVersion(argsAfterSubcommand[end - 1])) {
            targetVersion = argsAfterSubcommand[end - 1];
            end--;
        }
        String query = String.join(" ", Arrays.copyOfRange(argsAfterSubcommand, 0, end)).trim();
        if (query.isEmpty()) {
            return null;
        }
        return new CheckArgs(query, targetVersion);
    }

    static boolean isNewerVersion(String installedId, String installedDate, String latestId, String latestDate) {
        if (latestId == null || latestId.isEmpty() || latestId.equals(installedId)) {
            return false;
        }
        if (installedDate != null && latestDate != null) {
            try {
                return Instant.parse(latestDate).isAfter(Instant.parse(installedDate));
            } catch (Exception ignored) {
                // Fall through to ID comparison if Modrinth changes timestamp format.
            }
        }
        return true;
    }

    static Result classify(Map<String, String> jarToHash, Set<String> knownHashes, Set<String> readyHashes) {
        List<String> ready = new ArrayList<>();
        List<String> noBuild = new ArrayList<>();
        List<String> unidentified = new ArrayList<>();

        for (Map.Entry<String, String> entry : jarToHash.entrySet()) {
            String jar = entry.getKey();
            String hash = entry.getValue();
            if (readyHashes.contains(hash)) {
                ready.add(jar);
            } else if (knownHashes.contains(hash)) {
                noBuild.add(jar);
            } else {
                unidentified.add(jar);
            }
        }

        Collections.sort(ready, String.CASE_INSENSITIVE_ORDER);
        Collections.sort(noBuild, String.CASE_INSENSITIVE_ORDER);
        Collections.sort(unidentified, String.CASE_INSENSITIVE_ORDER);
        return new Result(ready, noBuild, unidentified);
    }

    static String verdict(Result result) {
        int total = result.ready().size() + result.noBuild().size() + result.unidentified().size();
        return result.ready().size() + " of " + total + " ready";
    }

    static String progressBar(int ready, int total, int width) {
        int filled = total <= 0 ? 0 : Math.min(width, Math.max(0, (int) Math.round((ready * (double) width) / total)));
        return "█".repeat(filled) + "░".repeat(Math.max(0, width - filled));
    }

    static String versionUrl(String projectSlugOrId, String versionId) {
        if (projectSlugOrId == null || projectSlugOrId.isEmpty()) {
            return null;
        }
        String base = MODRINTH_PROJECT_URL + projectSlugOrId;
        if (versionId == null || versionId.isEmpty()) {
            return base;
        }
        return base + "/version/" + versionId;
    }

    static String newestGameVersion(Iterable<String> versions) {
        String best = null;
        int[] bestParts = null;
        for (String version : versions) {
            int[] parts = parseVersionParts(version);
            if (parts == null) {
                continue;
            }
            if (bestParts == null || compareParts(parts, bestParts) > 0) {
                best = version;
                bestParts = parts;
            }
        }
        return best;
    }

    private static int[] parseVersionParts(String version) {
        if (version == null || version.isEmpty()) {
            return null;
        }
        String[] raw = version.split("\\.");
        if (raw.length < 2 || raw.length > 3) {
            return null;
        }
        int[] parts = new int[raw.length];
        for (int i = 0; i < raw.length; i++) {
            try {
                parts[i] = Integer.parseInt(raw[i]);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return parts;
    }

    private static int compareParts(int[] a, int[] b) {
        int len = Math.max(a.length, b.length);
        for (int i = 0; i < len; i++) {
            int av = i < a.length ? a[i] : 0;
            int bv = i < b.length ? b[i] : 0;
            if (av != bv) {
                return Integer.compare(av, bv);
            }
        }
        return 0;
    }
}
