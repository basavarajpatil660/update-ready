package dev.basavarajpatil660.updateready;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ClassifierTest {
    public static void main(String[] args) {
        Map<String, String> jars = new LinkedHashMap<>();
        jars.put("zebra.jar", "h1");
        jars.put("alpha.jar", "h2");
        jars.put("mid.jar", "h3");
        jars.put("copy.jar", "h1");
        jars.put("local.jar", "h4");

        Set<String> known = Set.of("h1", "h2", "h3");
        Set<String> ready = Set.of("h1");

        Map<String, String> mixedCase = new LinkedHashMap<>();
        mixedCase.put("beta.jar", "m1");
        mixedCase.put("Alpha.jar", "m1");
        mixedCase.put("copy.jar", "m1");
        assert Classifier.classify(mixedCase, Set.of("m1"), Set.of("m1")).ready()
                .equals(List.of("Alpha.jar", "beta.jar", "copy.jar"));

        Classifier.Result result = Classifier.classify(jars, known, ready);

        assert result.ready().equals(List.of("copy.jar", "zebra.jar")) : result.ready();
        assert result.noBuild().equals(List.of("alpha.jar", "mid.jar")) : result.noBuild();
        assert result.unidentified().equals(List.of("local.jar")) : result.unidentified();
        assert Classifier.verdict(result).equals("2 of 5 ready") : Classifier.verdict(result);
        assert Classifier.verdict(new Classifier.Result(List.of(), List.of(), List.of())).equals("0 of 0 ready");
        assert Classifier.newestGameVersion(List.of("1.21.4", "26.3", "1.21.11", "26.2", "24w14a")).equals("26.3");
        assert Classifier.newestGameVersion(List.of("1.21.4", "1.21.11", "1.21.1")).equals("1.21.11");
        assert Classifier.newestGameVersion(List.of("24w14a", "1.21-pre1")) == null;

        assert Classifier.parseArgs(new String[]{"26.3"}).equals(new Classifier.CommandArgs("26.3", false, false));
        assert Classifier.parseArgs(new String[]{"26.4", "missing"}).equals(new Classifier.CommandArgs("26.4", true, false));
        assert Classifier.parseArgs(new String[]{"26.4", "MISSING"}).equals(new Classifier.CommandArgs("26.4", true, false));
        assert Classifier.parseArgs(new String[]{"26.3", "export"}).equals(new Classifier.CommandArgs("26.3", false, true));
        assert Classifier.parseArgs(new String[]{"26.3", "EXPORT"}).equals(new Classifier.CommandArgs("26.3", false, true));
        assert Classifier.parseArgs(new String[]{"abc"}) == null;
        assert Classifier.parseArgs(new String[]{"26.3", "unknown"}) == null;
        assert Classifier.parseArgs(new String[]{"26.3", "../evil"}) == null;
        assert Classifier.parseArgs(new String[]{}) == null;

        assert Classifier.isVersion("26.3");
        assert Classifier.isVersion("1.21.4");
        assert !Classifier.isVersion("abc");
        assert Classifier.progressBar(0, 4, 10).equals("░░░░░░░░░░");
        assert Classifier.progressBar(2, 4, 10).equals("█████░░░░░");
        assert Classifier.progressBar(4, 4, 10).equals("██████████");
        assert Classifier.progressBar(0, 0, 10).equals("░░░░░░░░░░");
        assert Classifier.versionUrl("chunky", "OHR5NWjD")
                .equals("https://modrinth.com/project/chunky/version/OHR5NWjD");
        assert Classifier.versionUrl("chunky", null)
                .equals("https://modrinth.com/project/chunky");
        assert Classifier.versionUrl(null, "OHR5NWjD") == null;

        assert Classifier.parseCheckArgs(new String[]{"Chunky"}).equals(new Classifier.CheckArgs("Chunky", null));
        assert Classifier.parseCheckArgs(new String[]{"My", "Plugin"}).equals(new Classifier.CheckArgs("My Plugin", null));
        assert Classifier.parseCheckArgs(new String[]{"My", "Plugin", "26.4"})
                .equals(new Classifier.CheckArgs("My Plugin", "26.4"));
        assert Classifier.parseCheckArgs(new String[]{"26.4"}).equals(new Classifier.CheckArgs("26.4", null));
        assert Classifier.parseCheckArgs(new String[]{}) == null;

        assert !Classifier.isNewerVersion("id1", "2026-12-18T00:00:00Z", "id1", "2026-12-18T00:00:00Z");
        assert Classifier.isNewerVersion("id1", "2026-12-18T00:00:00Z", "id2", "2026-12-19T00:00:00Z");
        assert !Classifier.isNewerVersion("id1", "2026-12-19T00:00:00Z", "id2", "2026-12-18T00:00:00Z");
        assert Classifier.isNewerVersion("id1", null, "id2", null);
    }
}
