package io.jenkins.tools.pluginmodernizer.core.recipes;

import static io.jenkins.tools.pluginmodernizer.core.recipes.DeclarativeRecipesTest.collectRewriteTestDependencies;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.openrewrite.java.Assertions.java;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.openrewrite.java.JavaParser;
import org.openrewrite.java.testing.junit5.UpdateBeforeAfterAnnotations;
import org.openrewrite.java.testing.junit5.UpdateTestAnnotation;
import org.openrewrite.test.RewriteTest;
import org.slf4j.LoggerFactory;

/**
 * Test for {@link AnnotateWithJenkins}.
 */
@Isolated
public class AnnotateWithJenkinsMigrationWarningTest implements RewriteTest {
    @Test
    void warnsWhenSkippedRuleRequiresManualMigrationToJUnit5() {
        Logger logger = (Logger) LoggerFactory.getLogger(AnnotateWithJenkins.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            rewriteRun(
                    spec -> {
                        var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                        collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                        spec.recipes(
                                        new AnnotateWithJenkins(),
                                        new UpdateTestAnnotation(),
                                        new UpdateBeforeAfterAnnotations())
                                .parser(parser);
                    },
                    // The subsequent annotation recipes still run. Preventing that is tracked in #2624.
                    java("""
                            import org.junit.Before;
                            import org.junit.Rule;
                            import org.junit.Test;
                            import org.jvnet.hudson.test.JenkinsRule;

                            public class ManualMigrationTest {
                                @Rule public JenkinsRule jr = new JenkinsRule() {};

                                @Before
                                public void setUp() {
                                    jr.getInstance();
                                }

                                @Test
                                public void check() {
                                    jr.getInstance();
                                }
                            }
                            """, """
                            import org.junit.Rule;
                            import org.junit.jupiter.api.BeforeEach;
                            import org.junit.jupiter.api.Test;
                            import org.jvnet.hudson.test.JenkinsRule;

                            public class ManualMigrationTest {
                                @Rule public JenkinsRule jr = new JenkinsRule() {};

                                @BeforeEach
                                public void setUp() {
                                    jr.getInstance();
                                }

                                @Test
                                public void check() {
                                    jr.getInstance();
                                }
                            }
                            """));
            assertTrue(appender.list.stream()
                    .anyMatch(event -> event.getLevel() == Level.WARN
                            && event.getFormattedMessage()
                                    .contains("ManualMigrationTest: manual JUnit 5 migration required")));
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }
}
