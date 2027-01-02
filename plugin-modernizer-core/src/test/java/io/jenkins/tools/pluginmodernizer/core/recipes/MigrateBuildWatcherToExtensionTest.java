package io.jenkins.tools.pluginmodernizer.core.recipes;

import static io.jenkins.tools.pluginmodernizer.core.recipes.DeclarativeRecipesTest.collectRewriteTestDependencies;
import static org.openrewrite.java.Assertions.java;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.openrewrite.java.JavaParser;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

/**
 * Test for {@link MigrateBuildWatcherToExtension}.
 */
@Execution(ExecutionMode.CONCURRENT)
public class MigrateBuildWatcherToExtensionTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
        collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
        spec.recipe(new MigrateBuildWatcherToExtension()).parser(parser);
    }

    @Test
    void replacesClassRuleBuildWatcher() {
        rewriteRun(
                // language=java
                java("""
                        import org.junit.ClassRule;
                        import org.junit.Test;
                        import org.jvnet.hudson.test.BuildWatcher;

                        public class MyTest {
                            @ClassRule
                            public static BuildWatcher buildWatcher = new BuildWatcher();

                            @Test
                            public void myTest() {}
                        }
                        """, """
                        import org.junit.Test;
                        import org.junit.jupiter.api.extension.RegisterExtension;
                        import org.jvnet.hudson.test.junit.jupiter.BuildWatcherExtension;

                        public class MyTest {
                            @RegisterExtension
                            public static BuildWatcherExtension buildWatcher = new BuildWatcherExtension();

                            @Test
                            public void myTest() {}
                        }
                        """));
    }

    @Test
    void keepsOtherClassRules() {
        rewriteRun(
                // language=java
                java("""
                        import org.junit.ClassRule;
                        import org.junit.rules.TemporaryFolder;
                        import org.jvnet.hudson.test.BuildWatcher;

                        public class MyTest {
                            @ClassRule
                            public static final BuildWatcher BUILD_WATCHER = new BuildWatcher();

                            @ClassRule
                            public static TemporaryFolder folder = new TemporaryFolder();
                        }
                        """, """
                        import org.junit.ClassRule;
                        import org.junit.jupiter.api.extension.RegisterExtension;
                        import org.junit.rules.TemporaryFolder;
                        import org.jvnet.hudson.test.junit.jupiter.BuildWatcherExtension;

                        public class MyTest {
                            @RegisterExtension
                            public static final BuildWatcherExtension BUILD_WATCHER = new BuildWatcherExtension();

                            @ClassRule
                            public static TemporaryFolder folder = new TemporaryFolder();
                        }
                        """));
    }

    @Test
    void leavesInstanceRuleUnchanged() {
        rewriteRun(
                // language=java
                java("""
                        import org.junit.Rule;
                        import org.jvnet.hudson.test.BuildWatcher;

                        public class MyTest {
                            @Rule
                            public BuildWatcher buildWatcher = new BuildWatcher();
                        }
                        """));
    }

    @Test
    void leavesFormsItCannotRewriteUnchanged() {
        rewriteRun(
                // language=java
                java("""
                        import org.junit.ClassRule;
                        import org.jvnet.hudson.test.BuildWatcher;

                        public class QualifiedTypeTest {
                            @ClassRule
                            public static org.jvnet.hudson.test.BuildWatcher buildWatcher = new BuildWatcher();
                        }
                        """),
                // language=java
                java("""
                        import org.jvnet.hudson.test.BuildWatcher;

                        public class QualifiedAnnotationTest {
                            @org.junit.ClassRule
                            public static BuildWatcher buildWatcher = new BuildWatcher();
                        }
                        """),
                // language=java
                java("""
                        import org.junit.ClassRule;
                        import org.jvnet.hudson.test.BuildWatcher;

                        public class FactoryTest {
                            @ClassRule
                            public static BuildWatcher buildWatcher = create();

                            private static BuildWatcher create() {
                                return new BuildWatcher();
                            }
                        }
                        """));
    }
}
