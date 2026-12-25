package dev.basavarajpatil660.updateready;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class Classifier {
    record Result(List<String> ready, List<String> noBuild, List<String> unidentified) {}

    private Classifier() {}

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
