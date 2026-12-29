package io.jenkins.tools.pluginmodernizer.core.recipes;

import static java.util.Collections.emptyList;
import static java.util.Objects.requireNonNull;
import static java.util.stream.Collectors.toList;

import io.jenkins.tools.pluginmodernizer.core.extractor.ArchetypeCommonFile;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Scanner;
import org.jspecify.annotations.Nullable;
import org.openrewrite.Cursor;
import org.openrewrite.ExecutionContext;
import org.openrewrite.NlsRewrite;
import org.openrewrite.Option;
import org.openrewrite.Preconditions;
import org.openrewrite.ScanningRecipe;
import org.openrewrite.SourceFile;
import org.openrewrite.Tree;
import org.openrewrite.TreeVisitor;
import org.openrewrite.internal.StringUtils;
import org.openrewrite.text.PlainText;
import org.openrewrite.text.PlainTextParser;
import org.openrewrite.text.PlainTextVisitor;

/**
 * Adds a CODEOWNERS file using the update center plugin artifact ID.
 * <p>
 * Unlike {@link org.openrewrite.jenkins.github.AddTeamToCodeowners}, this recipe does not rely on scanning
 * pom.xml files (which may resolve to a parent module in multi-module projects) and does not skip plugins
 * listed in rewrite-jenkins {@code teams.properties}.
 */
public class AddCodeOwner extends ScanningRecipe<AddCodeOwner.Scanned> {

    @Option(
            displayName = "Plugin artifact ID",
            description = "Update center plugin artifact ID used to derive the developer team name.",
            example = "openstack-cloud")
    String artifactId;

    public AddCodeOwner() {}

    public AddCodeOwner(String artifactId) {
        this.artifactId = artifactId;
    }

    @Override
    public @NlsRewrite.DisplayName String getDisplayName() {
        return "Add plugin developer team to CODEOWNERS";
    }

    @Override
    public @NlsRewrite.Description String getDescription() {
        return "Adds the `{artifactId}-plugin-developers` team to `.github/CODEOWNERS` if absent.";
    }

    @Override
    public Scanned getInitialValue(ExecutionContext ctx) {
        return new Scanned(artifactId != null ? artifactId : "");
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getScanner(Scanned acc) {
        return new TreeVisitor<>() {
            @Override
            public Tree visit(@Nullable Tree tree, ExecutionContext ctx, Cursor parent) {
                SourceFile sourceFile = (SourceFile) requireNonNull(tree);
                Path sourcePath = sourceFile.getSourcePath();
                if (sourcePath != null && ArchetypeCommonFile.CODEOWNERS.same(sourcePath)) {
                    List<Path> orderedPaths = List.copyOf(ArchetypeCommonFile.CODEOWNERS.getPaths());
                    if (acc.codeownersPath == null
                            || orderedPaths.indexOf(sourcePath) < orderedPaths.indexOf(acc.codeownersPath)) {
                        acc.codeownersPath = sourcePath;
                    }
                }
                return sourceFile;
            }
        };
    }

    @Override
    public Collection<SourceFile> generate(Scanned acc, ExecutionContext ctx) {
        if (acc.codeownersPath != null || !acc.hasValidTeamName()) {
            return emptyList();
        }
        PlainTextParser parser = new PlainTextParser();
        String line = "* " + acc.teamName() + "\n";
        return parser.parse(line)
                .map(brandNewFile -> (PlainText) brandNewFile.withSourcePath(ArchetypeCommonFile.CODEOWNERS.getPath()))
                .collect(toList());
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor(Scanned acc) {
        return Preconditions.check(acc.codeownersPath != null && acc.hasValidTeamName(), new PlainTextVisitor<>() {
            @Override
            public PlainText visitText(PlainText plainText, ExecutionContext ctx) {
                if (acc.codeownersPath == null || !acc.codeownersPath.equals(plainText.getSourcePath())) {
                    return plainText;
                }
                String text = plainText.getText();
                if (acc.presentIn(text)) {
                    return moveToStandardPath(plainText);
                }
                boolean endsWithNewLine = text.endsWith("\n");
                List<String> lines = new LinkedList<>();
                List<String> after = new LinkedList<>();
                try (Scanner scanner = new Scanner(text)) {
                    int atPos = 0;
                    boolean lastComment = true;
                    while (scanner.hasNextLine()) {
                        String line = scanner.nextLine();
                        if (atPos == 0 && line.contains("@")) {
                            atPos = line.indexOf("@");
                        }
                        if (lastComment && line.startsWith("#")) {
                            lines.add(line);
                        } else {
                            lastComment = false;
                            after.add(line);
                        }
                    }
                    int spaces = Math.max(1, atPos - 1);
                    lines.add("*" + StringUtils.repeat(" ", spaces) + acc.teamName());
                    lines.addAll(after);
                    String updated = String.join("\n", lines);
                    if (endsWithNewLine) {
                        updated += "\n";
                    }
                    return moveToStandardPath(plainText.withText(updated));
                }
            }
        });
    }

    private static PlainText moveToStandardPath(PlainText plainText) {
        Path targetPath = ArchetypeCommonFile.CODEOWNERS.getPath();
        return targetPath.equals(plainText.getSourcePath()) ? plainText : plainText.withSourcePath(targetPath);
    }

    static String teamNameForArtifactId(String artifactId) {
        if (artifactId == null || artifactId.isBlank()) {
            return "";
        }
        String base = artifactId;
        if (base.endsWith("-parent") || base.endsWith("-plugin")) {
            base = base.substring(0, base.lastIndexOf('-'));
        }
        return ("@jenkinsci/" + base + "-plugin-developers").toLowerCase(Locale.ROOT);
    }

    public static class Scanned {
        private final String artifactId;

        @Nullable
        Path codeownersPath;

        public Scanned(String artifactId) {
            this.artifactId = artifactId;
        }

        /**
         * Check if the team already owns all files, alone or together with other owners
         * @param text The content of the CODEOWNERS file
         * @return True if a {@code *} rule lists the team
         */
        boolean presentIn(String text) {
            String teamName = teamName();
            return text.lines()
                    // Ignore comments, including the ones after the owners
                    .map(line -> line.split("#", 2)[0].trim().split("\\s+"))
                    .filter(rule -> "*".equals(rule[0]))
                    .flatMap(rule -> Arrays.stream(rule).skip(1))
                    .anyMatch(teamName::equalsIgnoreCase);
        }

        String teamName() {
            return teamNameForArtifactId(artifactId);
        }

        boolean hasValidTeamName() {
            return !teamName().isBlank();
        }
    }
}
