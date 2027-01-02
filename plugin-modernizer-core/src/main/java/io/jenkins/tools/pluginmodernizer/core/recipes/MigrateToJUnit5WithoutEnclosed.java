package io.jenkins.tools.pluginmodernizer.core.recipes;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import org.openrewrite.Cursor;
import org.openrewrite.ExecutionContext;
import org.openrewrite.Recipe;
import org.openrewrite.ScanningRecipe;
import org.openrewrite.SourceFile;
import org.openrewrite.Tree;
import org.openrewrite.TreeVisitor;
import org.openrewrite.config.Environment;
import org.openrewrite.config.YamlResourceLoader;
import org.openrewrite.java.search.UsesType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Repository-wide guard for {@code io.jenkins.tools.pluginmodernizer.MigrateToJUnit5}.
 * <p>
 * Scans all source files for {@code org.junit.experimental.runners.Enclosed}. If any file uses it,
 * every migration step — including {@code pom.xml} and sibling test files — is skipped atomically.
 * Otherwise, the internal YAML migration steps are executed in order.
 */
public class MigrateToJUnit5WithoutEnclosed extends ScanningRecipe<MigrateToJUnit5WithoutEnclosed.State> {

    private static final Logger LOG = LoggerFactory.getLogger(MigrateToJUnit5WithoutEnclosed.class);

    static final String ENCLOSED_RUNNER = "org.junit.experimental.runners.Enclosed";
    static final String STEPS_RESOURCE = "/io/jenkins/tools/pluginmodernizer/core/recipes/migrate-to-junit5-steps.yml";
    static final String STEPS_RECIPE_NAME = "io.jenkins.tools.pluginmodernizer.internal.MigrateToJUnit5Steps";

    @Override
    public String getDisplayName() {
        return "Migrate to JUnit 5 unless Enclosed runner is used";
    }

    @Override
    public String getDescription() {
        return "Skips all JUnit 5 migration changes across the repository if any source file uses " + ENCLOSED_RUNNER
                + ".";
    }

    @Override
    public State getInitialValue(ExecutionContext ctx) {
        List<Recipe> steps = new ArrayList<>();
        collectSteps(loadStepsRecipe(), steps);
        Map<ScanningRecipe<?>, Object> accumulators = new IdentityHashMap<>();
        for (Recipe step : steps) {
            if (step instanceof ScanningRecipe<?> scanningRecipe) {
                accumulators.put(scanningRecipe, scanningRecipe.getInitialValue(ctx));
            }
        }
        return new State(steps, accumulators);
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getScanner(State acc) {
        TreeVisitor<?, ExecutionContext> enclosedFinder = new UsesType<>(ENCLOSED_RUNNER, false);
        return new TreeVisitor<>() {
            @Override
            public Tree visit(Tree tree, ExecutionContext ctx) {
                if (!(tree instanceof SourceFile sourceFile) || acc.usesEnclosed) {
                    return tree;
                }
                Cursor rootCursor = getCursor().getRoot();
                if (enclosedFinder.isAcceptable(sourceFile, ctx)) {
                    Tree found = enclosedFinder.visit(sourceFile, ctx, rootCursor);
                    if (found != sourceFile) {
                        acc.usesEnclosed = true;
                        LOG.info(
                                "Detected {} in {}; skipping MigrateToJUnit5 across the entire repository.",
                                ENCLOSED_RUNNER,
                                sourceFile.getSourcePath());
                        return sourceFile;
                    }
                }
                for (Recipe step : acc.steps) {
                    if (step instanceof ScanningRecipe<?> scanningRecipe) {
                        scanWith(scanningRecipe, acc.accumulators.get(scanningRecipe), sourceFile, ctx, rootCursor);
                    }
                }
                return sourceFile;
            }
        };
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor(State acc) {
        if (acc.usesEnclosed) {
            return TreeVisitor.noop();
        }
        return new TreeVisitor<>() {
            @Override
            public Tree visit(Tree tree, ExecutionContext ctx) {
                if (!(tree instanceof SourceFile sourceFile)) {
                    return tree;
                }
                Cursor rootCursor = getCursor().getRoot();
                SourceFile current = sourceFile;
                for (Recipe step : acc.steps) {
                    TreeVisitor<?, ExecutionContext> visitor = visitorFor(step, acc);
                    if (visitor.isAcceptable(current, ctx)) {
                        Tree updated = visitor.visit(current, ctx, rootCursor);
                        if (updated == null) {
                            return null;
                        }
                        if (updated instanceof SourceFile updatedFile) {
                            current = updatedFile;
                        }
                    }
                }
                return current;
            }
        };
    }

    @SuppressWarnings("unchecked")
    private static <T> void scanWith(
            ScanningRecipe<T> scanningRecipe,
            Object accumulator,
            SourceFile sourceFile,
            ExecutionContext ctx,
            Cursor rootCursor) {
        TreeVisitor<?, ExecutionContext> scanner = scanningRecipe.getScanner((T) accumulator);
        if (scanner.isAcceptable(sourceFile, ctx)) {
            scanner.visit(sourceFile, ctx, rootCursor);
        }
    }

    @SuppressWarnings("unchecked")
    private static TreeVisitor<?, ExecutionContext> visitorFor(Recipe step, State acc) {
        if (step instanceof ScanningRecipe<?> scanningRecipe) {
            Object accumulator = acc.accumulators.get(scanningRecipe);
            return ((ScanningRecipe<Object>) scanningRecipe).getVisitor(accumulator);
        }
        return step.getVisitor();
    }

    private static void collectSteps(Recipe recipe, List<Recipe> out) {
        List<Recipe> children = recipe.getRecipeList();
        if (children.isEmpty()) {
            out.add(recipe);
            return;
        }
        for (Recipe child : children) {
            collectSteps(child, out);
        }
    }

    private static Recipe loadStepsRecipe() {
        try (InputStream is = MigrateToJUnit5WithoutEnclosed.class.getResourceAsStream(STEPS_RESOURCE)) {
            if (is == null) {
                throw new IllegalStateException("Missing internal recipe resource: " + STEPS_RESOURCE);
            }
            YamlResourceLoader loader =
                    new YamlResourceLoader(is, URI.create("classpath:" + STEPS_RESOURCE), new Properties());
            return Environment.builder()
                    .scanRuntimeClasspath()
                    .load(loader)
                    .build()
                    .activateRecipes(STEPS_RECIPE_NAME);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to load " + STEPS_RESOURCE, e);
        }
    }

    static final class State {
        final List<Recipe> steps;
        final Map<ScanningRecipe<?>, Object> accumulators;
        boolean usesEnclosed;

        State(List<Recipe> steps, Map<ScanningRecipe<?>, Object> accumulators) {
            this.steps = steps;
            this.accumulators = accumulators;
        }
    }
}
