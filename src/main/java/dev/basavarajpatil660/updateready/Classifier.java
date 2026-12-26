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
    private static final Pattern SAFE_URL_SEGMENT = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]*$");
    static final String MODRINTH_PROJECT_URL = "https://modrinth.com/project/";

    record Result(List<String> ready, List<String> noBuild, List<String> unidentified) {}
    record CommandArgs(String version, boolean missingOnly, boolean export) {}
    record CheckArgs(String pluginQuery, String targetVersion) {}
    record ChangelogPreview(List<String> lines, boolean truncated) {}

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

    static String versionUrl(String projectSlugOrId, String versionId) {
        if (!isSafeUrlSegment(projectSlugOrId)) {
            return null;
        }
        String base = MODRINTH_PROJECT_URL + projectSlugOrId;
        if (versionId == null || versionId.isEmpty()) {
            return base;
        }
        if (!isSafeUrlSegment(versionId)) {
            return null;
        }
        return base + "/version/" + versionId;
    }

    private static boolean isSafeUrlSegment(String segment) {
        return segment != null
                && !segment.isEmpty()
                && !segment.contains("..")
                && SAFE_URL_SEGMENT.matcher(segment).matches();
    }

    static String safeHttpUrl(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        String trimmed = url.trim();
        if (!trimmed.startsWith("https://")) {
            return null;
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c <= 0x20 || c == 0x7F) {
                return null;
            }
        }
        return trimmed;
    }

    static String sanitizeText(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '\r' || c == '\n' || c == '\t') {
                out.append(' ');
            } else if (c >= 0x20 && c != 0x7F) {
                out.append(c);
            }
        }
        return out.toString().trim();
    }

    static String channelTag(String versionType) {
        if (versionType == null) {
            return null;
        }
        if ("beta".equalsIgnoreCase(versionType) || "alpha".equalsIgnoreCase(versionType)) {
            return "[" + versionType.toLowerCase(java.util.Locale.ROOT) + "]";
        }
        return null;
    }

    static Boolean isKnownGameVersion(Set<String> versions, boolean fresh, String target) {
        if (versions == null || versions.isEmpty()) {
            return null;
        }
        if (versions.contains(target)) {
            return Boolean.TRUE;
        }
        return fresh ? Boolean.FALSE : null;
    }

    static String formatDownloads(long count) {
        if (count >= 1_000_000) {
            return String.format(java.util.Locale.ROOT, "%.1fM", count / 1_000_000.0);
        }
        if (count >= 1_000) {
            return String.format(java.util.Locale.ROOT, "%.1fK", count / 1_000.0);
        }
        return Long.toString(count);
    }

    static String formatMcRange(List<String> versions) {
        if (versions == null || versions.isEmpty()) {
            return "unknown";
        }
        String oldest = null;
        String newest = null;
        int[] oldestParts = null;
        int[] newestParts = null;
        for (String version : versions) {
            int[] parts = parseVersionParts(version);
            if (parts == null) {
                continue;
            }
            if (oldestParts == null || compareParts(parts, oldestParts) < 0) {
                oldest = version;
                oldestParts = parts;
            }
            if (newestParts == null || compareParts(parts, newestParts) > 0) {
                newest = version;
                newestParts = parts;
            }
        }
        if (oldest == null) {
            return versions.get(0);
        }
        return oldest.equals(newest) ? oldest : oldest + " - " + newest + " (" + versions.size() + ")";
    }

    static ChangelogPreview formatChangelogLines(String raw, int maxLines) {
        if (raw == null || raw.isBlank()) {
            return new ChangelogPreview(List.of(), false);
        }
        List<String> cleaned = new ArrayList<>();
        String[] rawLines = raw.split("\\r?\\n");
        boolean truncated = false;
        for (String rawLine : rawLines) {
            String line = sanitizeText(rawLine);
            if (line.isEmpty()) {
                continue;
            }
            line = line.replaceAll("^#{1,6}\\s+", "");
            line = line.replaceAll("^[*+]\\s+", "- ");
            line = line.replaceAll("\\[([^\\]]+)]\\([^)]+\\)", "$1");
            line = line.replace("**", "").replace("__", "").replace("`", "");
            if (line.length() > 100) {
                line = line.substring(0, 99).trim() + "…";
            }
            if (cleaned.size() >= maxLines) {
                truncated = true;
                break;
            }
            cleaned.add(line);
        }
        return new ChangelogPreview(cleaned, truncated);
    }

    static boolean matchesIgnore(Set<String> ignoredLower, String jarName, String pluginName) {
        if (ignoredLower == null || ignoredLower.isEmpty()) {
            return false;
        }
        if (pluginName != null && ignoredLower.contains(pluginName.trim().toLowerCase(java.util.Locale.ROOT))) {
            return true;
        }
        if (jarName != null) {
            String lower = jarName.trim().toLowerCase(java.util.Locale.ROOT);
            if (ignoredLower.contains(lower)) {
                return true;
            }
            if (lower.endsWith(".jar") && ignoredLower.contains(lower.substring(0, lower.length() - 4))) {
                return true;
            }
        }
        return false;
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

    static String progressBar(int ready, int total, int width) {
        int filled = total <= 0 ? 0 : Math.min(width, Math.max(0, (int) Math.round((ready * (double) width) / total)));
        return "█".repeat(filled) + "░".repeat(Math.max(0, width - filled));
    }

    static String toAsciiSymbols(String text) {
        return text
                .replace("✓", "+")
                .replace("•", "*")
                .replace("·", "|")
                .replace("█", "#")
                .replace("░", "-")
                .replace("…", "...");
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
