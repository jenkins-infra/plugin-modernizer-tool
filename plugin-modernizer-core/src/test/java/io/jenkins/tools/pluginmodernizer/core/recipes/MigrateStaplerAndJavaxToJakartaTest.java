package io.jenkins.tools.pluginmodernizer.core.recipes;

import static io.jenkins.tools.pluginmodernizer.core.recipes.DeclarativeRecipesTest.collectRewriteTestDependencies;
import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.java.Assertions.srcMainResources;
import static org.openrewrite.java.Assertions.srcTestJava;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.openrewrite.java.JavaParser;
import org.openrewrite.test.RewriteTest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Test for {@link MigrateStaplerAndJavaxToJakarta}.
 */
@Execution(ExecutionMode.SAME_THREAD)
public class MigrateStaplerAndJavaxToJakartaTest implements RewriteTest {

    /**
     * LOGGER.
     */
    private static final Logger LOG = LoggerFactory.getLogger(MigrateStaplerAndJavaxToJakartaTest.class);

    @Test
    void migrateStaplerAndJavaxToJakartaAsChartUtilIsNotUsed() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateStaplerAndJavaxToJakarta()).parser(parser);
                },
                srcMainResources(
                        // language=java
                        java("""
                        import javax.servlet.ServletException;
                        import org.kohsuke.stapler.Stapler;
                        import org.kohsuke.stapler.StaplerRequest;
                        import org.kohsuke.stapler.StaplerResponse;

                        public class Foo {
                            public void foo() {
                                StaplerRequest req = Stapler.getCurrentRequest();
                                StaplerResponse response = Stapler.getCurrentResponse();
                            }
                        }
                        """, """
                        import jakarta.servlet.ServletException;
                        import org.kohsuke.stapler.Stapler;
                        import org.kohsuke.stapler.StaplerRequest2;
                        import org.kohsuke.stapler.StaplerResponse2;

                        public class Foo {
                            public void foo() {
                                StaplerRequest2 req = Stapler.getCurrentRequest2();
                                StaplerResponse2 response = Stapler.getCurrentResponse2();
                            }
                        }
                        """)));
    }

    @Test
    void migrateStaticallyImportedStaplerAccessors() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateStaplerAndJavaxToJakarta()).parser(parser);
                },
                // language=java
                java("""
                        import static org.kohsuke.stapler.Stapler.getCurrentRequest;
                        import static org.kohsuke.stapler.Stapler.getCurrentResponse;

                        import org.kohsuke.stapler.StaplerRequest;
                        import org.kohsuke.stapler.StaplerResponse;

                        class Example {
                            StaplerRequest request = getCurrentRequest();
                            StaplerResponse response = getCurrentResponse();
                        }
                        """, """
                        import static org.kohsuke.stapler.Stapler.getCurrentRequest2;
                        import static org.kohsuke.stapler.Stapler.getCurrentResponse2;

                        import org.kohsuke.stapler.StaplerRequest2;
                        import org.kohsuke.stapler.StaplerResponse2;

                        class Example {
                            StaplerRequest2 request = getCurrentRequest2();
                            StaplerResponse2 response = getCurrentResponse2();
                        }
                        """));
    }

    @Test
    void migrateStaplerMethodReferences() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateStaplerAndJavaxToJakarta()).parser(parser);
                },
                // language=java
                java("""
                        import java.util.function.Supplier;
                        import org.kohsuke.stapler.Stapler;
                        import org.kohsuke.stapler.StaplerRequest;
                        import org.kohsuke.stapler.StaplerResponse;

                        class Example {
                            Supplier<StaplerRequest> request = Stapler::getCurrentRequest;
                            Supplier<StaplerResponse> response = Stapler::getCurrentResponse;
                        }
                        """, """
                        import java.util.function.Supplier;
                        import org.kohsuke.stapler.Stapler;
                        import org.kohsuke.stapler.StaplerRequest2;
                        import org.kohsuke.stapler.StaplerResponse2;

                        class Example {
                            Supplier<StaplerRequest2> request = Stapler::getCurrentRequest2;
                            Supplier<StaplerResponse2> response = Stapler::getCurrentResponse2;
                        }
                        """));
    }

    /**
     * Regression test for <a href="https://github.com/jenkins-infra/plugin-modernizer-tool/issues/826">#826</a>.
     */
    @Test
    void migrateMockitoHttpSessionInTestCode() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateStaplerAndJavaxToJakarta()).parser(parser);
                },
                srcTestJava(
                        // language=java
                        java("""
                                import javax.servlet.http.HttpSession;
                                import org.kohsuke.stapler.StaplerRequest;

                                import static org.mockito.Mockito.*;

                                public class TuleapAuthorizationCodeUrlBuilderImplTest {
                                    public void testItShouldReturnTheAuthorizationCodeUriWithTheRightParameters() {
                                        StaplerRequest request = mock(StaplerRequest.class);
                                        HttpSession session = spy(HttpSession.class);
                                        when(request.getSession()).thenReturn(session);
                                    }
                                }
                                """, """
                                import jakarta.servlet.http.HttpSession;
                                import org.kohsuke.stapler.StaplerRequest2;

                                import static org.mockito.Mockito.*;

                                public class TuleapAuthorizationCodeUrlBuilderImplTest {
                                    public void testItShouldReturnTheAuthorizationCodeUriWithTheRightParameters() {
                                        StaplerRequest2 request = mock(StaplerRequest2.class);
                                        HttpSession session = spy(HttpSession.class);
                                        when(request.getSession()).thenReturn(session);
                                    }
                                }
                                """)));
    }

    /**
     * Regression test for <a href="https://github.com/jenkins-infra/plugin-modernizer-tool/issues/826">#826</a>
     * when javax servlet types are fully qualified.
     */
    @Test
    void migrateMockitoHttpSessionWithFullyQualifiedTypeNames() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateStaplerAndJavaxToJakarta()).parser(parser);
                },
                srcTestJava(
                        // language=java
                        java("""
                                import org.kohsuke.stapler.StaplerRequest;

                                import static org.mockito.Mockito.*;

                                public class TuleapAuthorizationCodeUrlBuilderImplTest {
                                    public void testItShouldReturnTheAuthorizationCodeUriWithTheRightParameters() {
                                        StaplerRequest request = mock(StaplerRequest.class);
                                        javax.servlet.http.HttpSession session = spy(javax.servlet.http.HttpSession.class);
                                        when(request.getSession()).thenReturn(session);
                                    }
                                }
                                """, """
                                import org.kohsuke.stapler.StaplerRequest2;

                                import static org.mockito.Mockito.*;

                                public class TuleapAuthorizationCodeUrlBuilderImplTest {
                                    public void testItShouldReturnTheAuthorizationCodeUriWithTheRightParameters() {
                                        StaplerRequest2 request = mock(StaplerRequest2.class);
                                        jakarta.servlet.http.HttpSession session = spy(jakarta.servlet.http.HttpSession.class);
                                        when(request.getSession()).thenReturn(session);
                                    }
                                }
                                """)));
    }

    @Test
    void notMigrateStaplerAndJavaxToJakartaAsChartUtilIsUsed() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateStaplerAndJavaxToJakarta()).parser(parser);
                },
                srcTestJava(
                        // language=java
                        java("""
                        package hudson.util;
                        public class ChartUtil {}
                        """)),
                srcMainResources(
                        // language=java
                        java("""
                        import javax.servlet.ServletException;
                        import org.kohsuke.stapler.Stapler;
                        import org.kohsuke.stapler.StaplerRequest;
                        import org.kohsuke.stapler.StaplerResponse;
                        import hudson.util.ChartUtil;

                        public class Foo {
                            public void foo() {
                                StaplerRequest req = Stapler.getCurrentRequest();
                                StaplerResponse response = Stapler.getCurrentResponse();
                            }
                        }
                        """)));
    }

    @Test
    void notMigrateWhenChartUtilIsUsedViaWildcardImport() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateStaplerAndJavaxToJakarta()).parser(parser);
                },
                srcTestJava(
                        // language=java
                        java("""
                        package hudson.util;
                        public class ChartUtil {
                            public static void generateGraph() {}
                        }
                        """)),
                srcMainResources(
                        // language=java
                        java("""
                        import hudson.util.*;
                        import javax.servlet.ServletException;
                        import org.kohsuke.stapler.Stapler;
                        import org.kohsuke.stapler.StaplerRequest;
                        import org.kohsuke.stapler.StaplerResponse;

                        public class Foo {
                            public void foo() {
                                ChartUtil.generateGraph();
                                StaplerRequest req = Stapler.getCurrentRequest();
                                StaplerResponse response = Stapler.getCurrentResponse();
                            }
                        }
                        """)));
    }

    @Test
    void notMigrateWhenChartUtilIsUsedViaFullyQualifiedName() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateStaplerAndJavaxToJakarta()).parser(parser);
                },
                srcTestJava(
                        // language=java
                        java("""
                        package hudson.util;
                        public class ChartUtil {
                            public static void generateGraph() {}
                        }
                        """)),
                srcMainResources(
                        // language=java
                        java("""
                        import javax.servlet.ServletException;
                        import org.kohsuke.stapler.Stapler;
                        import org.kohsuke.stapler.StaplerRequest;
                        import org.kohsuke.stapler.StaplerResponse;

                        public class Foo {
                            public void foo() {
                                hudson.util.ChartUtil.generateGraph();
                                StaplerRequest req = Stapler.getCurrentRequest();
                                StaplerResponse response = Stapler.getCurrentResponse();
                            }
                        }
                        """)));
    }

    @Test
    void notMigrateWhenChartUtilIsUsedViaStaticWildcardImport() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateStaplerAndJavaxToJakarta()).parser(parser);
                },
                srcTestJava(
                        // language=java
                        java("""
                        package hudson.util;
                        public class ChartUtil {
                            public static void generateGraph() {}
                        }
                        """)),
                srcMainResources(
                        // language=java
                        java("""
                        import static hudson.util.ChartUtil.*;
                        import javax.servlet.ServletException;
                        import org.kohsuke.stapler.Stapler;
                        import org.kohsuke.stapler.StaplerRequest;
                        import org.kohsuke.stapler.StaplerResponse;

                        public class Foo {
                            public void foo() {
                                generateGraph();
                                StaplerRequest req = Stapler.getCurrentRequest();
                                StaplerResponse response = Stapler.getCurrentResponse();
                            }
                        }
                        """)));
    }

    @Test
    void notMigrateWhenChartUtilIsUsedInSamePackage() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateStaplerAndJavaxToJakarta()).parser(parser);
                },
                srcTestJava(
                        // language=java
                        java("""
                        package hudson.util;
                        public class ChartUtil {
                            public static void generateGraph() {}
                        }
                        """)),
                srcMainResources(
                        // language=java
                        java("""
                        package hudson.util;

                        import javax.servlet.ServletException;
                        import org.kohsuke.stapler.Stapler;
                        import org.kohsuke.stapler.StaplerRequest;
                        import org.kohsuke.stapler.StaplerResponse;

                        public class Foo {
                            public void foo() {
                                ChartUtil.generateGraph();
                                StaplerRequest req = Stapler.getCurrentRequest();
                                StaplerResponse response = Stapler.getCurrentResponse();
                            }
                        }
                        """)));
    }

    @Test
    void notMigrateWhenChartUtilIsReferencedAsClassLiteralViaWildcardImport() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateStaplerAndJavaxToJakarta()).parser(parser);
                },
                srcTestJava(
                        // language=java
                        java("""
                        package hudson.util;
                        public class ChartUtil {
                            public static void generateGraph() {}
                        }
                        """)),
                srcMainResources(
                        // language=java
                        java("""
                        import hudson.util.*;
                        import javax.servlet.ServletException;
                        import org.kohsuke.stapler.Stapler;
                        import org.kohsuke.stapler.StaplerRequest;
                        import org.kohsuke.stapler.StaplerResponse;

                        public class Foo {
                            public void foo() {
                                Class<?> chartUtilClass = ChartUtil.class;
                                StaplerRequest req = Stapler.getCurrentRequest();
                                StaplerResponse response = Stapler.getCurrentResponse();
                            }
                        }
                        """)));
    }

    @Test
    void notMigrateWhenChartUtilIsReferencedAsMethodReferenceViaWildcardImport() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateStaplerAndJavaxToJakarta()).parser(parser);
                },
                srcTestJava(
                        // language=java
                        java("""
                        package hudson.util;
                        public class ChartUtil {
                            public static void generateGraph() {}
                        }
                        """)),
                srcMainResources(
                        // language=java
                        java("""
                        import hudson.util.*;
                        import javax.servlet.ServletException;
                        import org.kohsuke.stapler.Stapler;
                        import org.kohsuke.stapler.StaplerRequest;
                        import org.kohsuke.stapler.StaplerResponse;

                        public class Foo {
                            public void foo() {
                                Runnable draw = ChartUtil::generateGraph;
                                StaplerRequest req = Stapler.getCurrentRequest();
                                StaplerResponse response = Stapler.getCurrentResponse();
                            }
                        }
                        """)));
    }

    @Test
    void migrateWhenWildcardImportDoesNotUseChartUtil() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateStaplerAndJavaxToJakarta()).parser(parser);
                },
                srcTestJava(
                        // language=java
                        java("""
                        package hudson.util;
                        public class ChartUtil {
                            public static void generateGraph() {}
                        }
                        """),
                        // language=java
                        java("""
                        package hudson.util;
                        public class OtherUtil {
                            public static void noop() {}
                        }
                        """)),
                srcMainResources(
                        // language=java
                        java("""
                        import hudson.util.*;
                        import javax.servlet.ServletException;
                        import org.kohsuke.stapler.Stapler;
                        import org.kohsuke.stapler.StaplerRequest;
                        import org.kohsuke.stapler.StaplerResponse;

                        public class Foo {
                            public void foo() {
                                OtherUtil.noop();
                                StaplerRequest req = Stapler.getCurrentRequest();
                                StaplerResponse response = Stapler.getCurrentResponse();
                            }
                        }
                        """, """
                        import hudson.util.*;
                        import jakarta.servlet.ServletException;
                        import org.kohsuke.stapler.Stapler;
                        import org.kohsuke.stapler.StaplerRequest2;
                        import org.kohsuke.stapler.StaplerResponse2;

                        public class Foo {
                            public void foo() {
                                OtherUtil.noop();
                                StaplerRequest2 req = Stapler.getCurrentRequest2();
                                StaplerResponse2 response = Stapler.getCurrentResponse2();
                            }
                        }
                        """)));
    }
}
