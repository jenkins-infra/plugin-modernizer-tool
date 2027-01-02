package io.jenkins.tools.pluginmodernizer.core.recipes;

import static io.jenkins.tools.pluginmodernizer.core.recipes.DeclarativeRecipesTest.collectRewriteTestDependencies;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.maven.Assertions.pomXml;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.openrewrite.java.JavaParser;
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
                        spec.recipeFromResource(
                                        "/META-INF/rewrite/recipes.yml",
                                        "io.jenkins.tools.pluginmodernizer.MigrateToJUnit5")
                                .parser(parser);
                    },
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
                            """),
                    java("""
                            import org.junit.Test;

                            class EligibleTest {
                                @Test
                                void check() {}
                            }
                            """, """
                            import org.junit.jupiter.api.Test;

                            class EligibleTest {
                                @Test
                                void check() {}
                            }
                            """),
                    java("""
                            import org.junit.Test;

                            public class ChildTest extends ManualMigrationTest {
                                @Test
                                public void inheritedRule() {
                                    jr.getInstance();
                                }
                            }
                            """),
                    pomXml("""
                            <project>
                              <modelVersion>4.0.0</modelVersion>
                              <groupId>example</groupId>
                              <artifactId>mixed-tests</artifactId>
                              <version>1.0</version>
                              <properties>
                                <ban-junit4-imports.skip>true</ban-junit4-imports.skip>
                              </properties>
                            </project>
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
