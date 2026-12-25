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
}
