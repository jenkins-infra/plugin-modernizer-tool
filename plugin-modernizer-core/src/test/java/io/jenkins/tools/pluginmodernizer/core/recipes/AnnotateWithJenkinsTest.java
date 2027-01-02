package io.jenkins.tools.pluginmodernizer.core.recipes;

import static io.jenkins.tools.pluginmodernizer.core.recipes.DeclarativeRecipesTest.collectRewriteTestDependencies;
import static org.openrewrite.java.Assertions.java;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.openrewrite.java.JavaParser;
import org.openrewrite.test.RewriteTest;

/**
 * Test for {@link AnnotateWithJenkins}.
 */
@Execution(ExecutionMode.CONCURRENT)
public class AnnotateWithJenkinsTest implements RewriteTest {
    @Test
    void preservesRuleWhenHelperIsCalledFromInitializer() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new AnnotateWithJenkins()).parser(parser);
                },
                java("""
                        import org.junit.Rule;
                        import org.jvnet.hudson.test.JenkinsRule;

                        class FieldInitializerTest {
                            @Rule public JenkinsRule jr = new JenkinsRule();
                            private final Runnable action = () -> helper();

                            void helper() {
                                org.junit.Assert.assertNotNull(jr);
                            }
                        }
                        """),
                java("""
                        import org.junit.Rule;
                        import org.jvnet.hudson.test.JenkinsRule;

                        class BlockInitializerTest {
                            @Rule public JenkinsRule jr = new JenkinsRule();
                            {
                                helper();
                            }

                            void helper() {
                                org.junit.Assert.assertNotNull(jr);
                            }
                        }
                        """));
    }

    @Test
    void preservesRuleForGenericHelper() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new AnnotateWithJenkins()).parser(parser);
                },
                java("""
                        import org.junit.Rule;
                        import org.jvnet.hudson.test.JenkinsRule;

                        class MyTest {
                            @Rule
                            public JenkinsRule jr = new JenkinsRule();
                            <T> T helper(T value) {
                                org.junit.Assert.assertNotNull(jr);
                                return value;
                            }
                            void check() {
                                helper("value");
                            }
                        }
                        """));
    }

    @Test
    void preservesRuleForConflictingHelperSignatures() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new AnnotateWithJenkins()).parser(parser);
                },
                java("""
                        import org.junit.Rule;
                        import org.jvnet.hudson.test.JenkinsRule;

                        class MyTest {
                            @Rule
                            public JenkinsRule jr = new JenkinsRule();
                            private void helper() {
                                helper(jr);
                            }
                            public static void helper(JenkinsRule rule) {}
                        }
                        """));
    }

    @Test
    void preservesRuleForUnchangedAbstractContract() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new AnnotateWithJenkins()).parser(parser);
                },
                java("""
                        import org.junit.Rule;
                        import org.jvnet.hudson.test.JenkinsRule;

                        abstract class Parent {
                            @Rule
                            public JenkinsRule jr = new JenkinsRule();
                            abstract void helper();
                        }
                        class Child extends Parent {
                            @Override
                            void helper() {
                                org.junit.Assert.assertNotNull(jr);
                            }
                        }
                        """));
    }

    @Test
    void preservesRuleForMemberClassReference() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new AnnotateWithJenkins()).parser(parser);
                },
                java("""
                        import org.junit.Rule;
                        import org.jvnet.hudson.test.JenkinsRule;

                        class MyTest {
                            @Rule
                            public JenkinsRule jr = new JenkinsRule();
                            class Member {
                                void check() {
                                    org.junit.Assert.assertNotNull(jr);
                                }
                            }
                        }
                        """));
    }

    @Test
    void preservesCustomRuleInitializer() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new AnnotateWithJenkins()).parser(parser);
                },
                java("""
                        import org.junit.Rule;
                        import org.jvnet.hudson.test.JenkinsRule;

                        class MyTest {
                            @Rule
                            public JenkinsRule jr = new JenkinsRule() {
                                @Override
                                public String toString() {
                                    return "custom";
                                }
                            };
                            void check() {
                                org.junit.Assert.assertNotNull(jr);
                            }
                        }
                        """));
    }

    @Test
    void preservesRuleWhenHelperUsesVarargs() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new AnnotateWithJenkins()).parser(parser);
                },
                java("""
                        import org.junit.Rule;
                        import org.jvnet.hudson.test.JenkinsRule;

                        class MyTest {
                            @Rule
                            public JenkinsRule jr = new JenkinsRule();

                            void helper(String... args) {
                                org.junit.Assert.assertNotNull(jr);
                            }
                            void check() {
                                helper("one", "two");
                            }
                        }
                        """));
    }

    @Test
    void preservesRuleWhenConstructorUsesIt() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new AnnotateWithJenkins()).parser(parser);
                },
                java("""
                        import org.junit.Rule;
                        import org.jvnet.hudson.test.JenkinsRule;

                        class MyTest {
                            @Rule
                            public JenkinsRule jr = new JenkinsRule();

                            MyTest() {
                                org.junit.Assert.assertNotNull(jr);
                            }
                        }
                        """));
    }

    @Test
    void preservesRuleWhenHelperHasAnotherReceiver() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new AnnotateWithJenkins()).parser(parser);
                },
                java("""
                        import org.junit.Rule;
                        import org.jvnet.hudson.test.JenkinsRule;

                        class MyTest {
                            @Rule
                            public JenkinsRule jr = new JenkinsRule();

                            void helper() {
                                org.junit.Assert.assertNotNull(jr);
                            }
                            void check(MyTest other) {
                                other.helper();
                            }
                        }
                        """));
    }

    @Test
    void preservesInheritedRuleWhenDescendantHelperHasExternalCaller() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new AnnotateWithJenkins()).parser(parser);
                },
                java("""
                        import org.junit.Rule;
                        import org.jvnet.hudson.test.JenkinsRule;

                        class Parent {
                            @Rule
                            public JenkinsRule jr = new JenkinsRule();
                        }
                        class Middle extends Parent {}
                        class Child extends Middle {
                            void helper() {
                                org.junit.Assert.assertNotNull(jr);
                            }
                        }
                        class Caller {
                            void check() {
                                new Child().helper();
                            }
                        }
                        """));
    }

    @Test
    void preservesRuleWhenOverrideHasExternalCaller() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new AnnotateWithJenkins()).parser(parser);
                },
                java("""
                        import org.junit.Rule;
                        import org.jvnet.hudson.test.JenkinsRule;

                        class Parent {
                            @Rule
                            public JenkinsRule jr = new JenkinsRule();

                            public void helper() {
                                org.junit.Assert.assertNotNull(jr);
                            }
                        }
                        class Child extends Parent {
                            @Override
                            public void helper() {}
                        }
                        class Caller {
                            void check() {
                                new Child().helper();
                            }
                        }
                        """));
    }

    @Test
    void preservesRuleWhenHelperIsReferenced() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new AnnotateWithJenkins()).parser(parser);
                },
                java("""
                        import org.junit.Rule;
                        import org.jvnet.hudson.test.JenkinsRule;

                        class MyTest {
                            @Rule
                            public JenkinsRule jr = new JenkinsRule();

                            void helper() {
                                org.junit.Assert.assertNotNull(jr);
                            }

                            void check() {
                                Runnable action = this::helper;
                                action.run();
                            }
                        }
                        """));
    }

    @Test
    void preservesRuleWhenAccessedThroughAnotherInstance() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new AnnotateWithJenkins()).parser(parser);
                },
                java("""
                        import org.junit.Rule;
                        import org.jvnet.hudson.test.JenkinsRule;

                        class MyTest {
                            @Rule
                            public JenkinsRule jr = new JenkinsRule();

                            void check(MyTest other) {
                                org.junit.Assert.assertNotNull(other.jr);
                            }
                        }
                        """));
    }

    @Test
    void preservesRuleWhenHelperHasExternalCaller() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new AnnotateWithJenkins()).parser(parser);
                },
                // language=java
                java("""
                        import org.junit.Rule;
                        import org.jvnet.hudson.test.JenkinsRule;

                        public class HelperTest {
                            @Rule
                            public JenkinsRule jr = new JenkinsRule();

                            public void helper() {
                                org.junit.Assert.assertNotNull(jr);
                            }
                        }
                        """),
                // language=java
                java("""
                        import org.junit.Rule;
                        import org.junit.Test;
                        import org.jvnet.hudson.test.JenkinsRule;

                        public class CallerTest {
                            @Rule
                            public JenkinsRule jr = new JenkinsRule();

                            @Test
                            public void check() {
                                new HelperTest().helper();
                            }
                        }
                        """, """
                        import org.junit.Rule;
                        import org.junit.Test;
                        import org.jvnet.hudson.test.JenkinsRule;
                        import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

                        @WithJenkins
                        public class CallerTest {

                            @Test
                            public void check() {
                                new HelperTest().helper();
                            }
                        }
                        """));
    }

    @Test
    void propagatesRuleToOverridingHelperAndItsCaller() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new AnnotateWithJenkins()).parser(parser);
                },
                // language=java
                java("""
                        import org.junit.Rule;
                        import org.junit.Test;
                        import org.jvnet.hudson.test.JenkinsRule;

                        public class MyTest {
                            @Rule
                            public JenkinsRule jr = new JenkinsRule();

                            protected void helper() {
                                org.junit.Assert.assertNotNull(jr);
                            }
                        }

                        class Child extends MyTest {
                            @Override
                            protected void helper() {
                                org.junit.Assert.assertTrue(true);
                            }

                            @Test
                            public void check() {
                                helper();
                            }
                        }
                        """, """
                        import org.junit.Rule;
                        import org.junit.Test;
                        import org.jvnet.hudson.test.JenkinsRule;
                        import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

                        @WithJenkins
                        public class MyTest {

                            protected void helper(JenkinsRule jr) {
                                org.junit.Assert.assertNotNull(jr);
                            }
                        }

                        class Child extends MyTest {
                            @Override
                            protected void helper(JenkinsRule jr) {
                                org.junit.Assert.assertTrue(true);
                            }

                            @Test
                            public void check(JenkinsRule jr) {
                                helper(jr);
                            }
                        }
                        """));
    }

    @Test
    void replacesQualifiedOuterRuleReference() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new AnnotateWithJenkins()).parser(parser);
                },
                // language=java
                java("""
                        import org.junit.Rule;
                        import org.junit.Test;
                        import org.jvnet.hudson.test.JenkinsRule;

                        public class MyTest {
                            @Rule
                            public JenkinsRule jr = new JenkinsRule();

                            @Test
                            public void check() {
                                class Check {
                                    void run() {
                                        org.junit.Assert.assertNotNull(MyTest.this.jr);
                                    }
                                }
                                new Check().run();
                            }
                        }
                        """, """
                        import org.junit.Rule;
                        import org.junit.Test;
                        import org.jvnet.hudson.test.JenkinsRule;
                        import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

                        @WithJenkins
                        public class MyTest {

                            @Test
                            public void check(JenkinsRule jr) {
                                class Check {
                                    void run() {
                                        org.junit.Assert.assertNotNull(jr);
                                    }
                                }
                                new Check().run();
                            }
                        }
                        """));
    }

    @Test
    void avoidsCollisionWithExistingParameter() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new AnnotateWithJenkins()).parser(parser);
                },
                // language=java
                java("""
                        import org.junit.Rule;
                        import org.jvnet.hudson.test.JenkinsRule;

                        public class MyTest {
                            @Rule
                            public JenkinsRule jr = new JenkinsRule();

                            public void check(String jr) {
                                org.junit.Assert.assertNotNull(jr);
                                org.junit.Assert.assertNotNull(this.jr);
                            }
                        }
                        """, """
                        import org.junit.Rule;
                        import org.jvnet.hudson.test.JenkinsRule;
                        import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

                        @WithJenkins
                        public class MyTest {

                            public void check(String jr, JenkinsRule jr1) {
                                org.junit.Assert.assertNotNull(jr);
                                org.junit.Assert.assertNotNull(jr1);
                            }
                        }
                        """));
    }

    @Test
    void avoidsLocalCollisionsWhenForwardingRuleToHelper() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new AnnotateWithJenkins()).parser(parser);
                },
                // language=java
                java("""
                        import org.junit.Rule;
                        import org.junit.Test;
                        import org.jvnet.hudson.test.JenkinsRule;

                        public class MyTest {
                            @Rule
                            public JenkinsRule jr = new JenkinsRule();

                            @Test
                            public void check() {
                                String jr = "message";
                                String jr1 = "another";
                                helper(jr + jr1);
                                org.junit.Assert.assertNotNull(this.jr);
                            }

                            private void helper(String jr) {
                                org.junit.Assert.assertNotNull(jr);
                                org.junit.Assert.assertNotNull(this.jr);
                            }

                            @Test
                            public void checkUnqualifiedReference() {
                                String jr1 = "message";
                                helper(jr1);
                                org.junit.Assert.assertNotNull(jr);
                            }
                        }
                        """, """
                        import org.junit.Rule;
                        import org.junit.Test;
                        import org.jvnet.hudson.test.JenkinsRule;
                        import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

                        @WithJenkins
                        public class MyTest {

                            @Test
                            public void check(JenkinsRule jr2) {
                                String jr = "message";
                                String jr1 = "another";
                                helper(jr + jr1, jr2);
                                org.junit.Assert.assertNotNull(jr2);
                            }

                            private void helper(String jr, JenkinsRule jr1) {
                                org.junit.Assert.assertNotNull(jr);
                                org.junit.Assert.assertNotNull(jr1);
                            }

                            @Test
                            public void checkUnqualifiedReference(JenkinsRule jr) {
                                String jr1 = "message";
                                helper(jr1, jr);
                                org.junit.Assert.assertNotNull(jr);
                            }
                        }
                        """));
    }

    @Test
    void importsJenkinsRuleWhenTheFieldTypeIsFullyQualified() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new AnnotateWithJenkins()).parser(parser);
                },
                // language=java
                java("""
                        import org.junit.Rule;
                        import org.junit.Test;

                        public class MyTest {
                            @Rule
                            public org.jvnet.hudson.test.JenkinsRule jr = new org.jvnet.hudson.test.JenkinsRule();

                            @Test
                            public void check() {
                                org.junit.Assert.assertNotNull(jr);
                            }
                        }
                        """, """
                        import org.junit.Rule;
                        import org.junit.Test;
                        import org.jvnet.hudson.test.JenkinsRule;
                        import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

                        @WithJenkins
                        public class MyTest {

                            @Test
                            public void check(JenkinsRule jr) {
                                org.junit.Assert.assertNotNull(jr);
                            }
                        }
                        """));
    }

    @Test
    void replacesQualifiedRuleArgumentsInParentAndChild() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new AnnotateWithJenkins()).parser(parser);
                },
                // language=java
                java("""
                        import org.junit.Rule;
                        import org.junit.Test;
                        import org.jvnet.hudson.test.JenkinsRule;

                        public class MyTest {
                            @Rule
                            public JenkinsRule jr = new JenkinsRule();

                            @Test
                            public void check() {
                                org.junit.Assert.assertNotNull(this.jr);
                            }
                        }
                        class Child extends MyTest {
                            @Test
                            public void checkInherited() {
                                org.junit.Assert.assertNotNull(super.jr);
                            }
                        }
                        """, """
                        import org.junit.Rule;
                        import org.junit.Test;
                        import org.jvnet.hudson.test.JenkinsRule;
                        import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

                        @WithJenkins
                        public class MyTest {

                            @Test
                            public void check(JenkinsRule jr) {
                                org.junit.Assert.assertNotNull(jr);
                            }
                        }
                        class Child extends MyTest {
                            @Test
                            public void checkInherited(JenkinsRule jr) {
                                org.junit.Assert.assertNotNull(jr);
                            }
                        }
                        """));
    }

    @Test
    void forwardsRuleThroughHelpersWithoutChangingOtherOverloads() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new AnnotateWithJenkins()).parser(parser);
                },
                // language=java
                java("""
                        import org.junit.Rule;
                        import org.junit.Test;
                        import org.jvnet.hudson.test.JenkinsRule;

                        public class MyTest {
                            @Rule
                            public JenkinsRule jr = new JenkinsRule();

                            @Test
                            public void check() {
                                helper();
                                verify(1);
                            }

                            protected void helper() {
                                verify("rule");
                            }

                            private void verify(String message) {
                                org.junit.Assert.assertNotNull(message, jr);
                            }

                            private void verify(int value) {}
                        }
                        class Child extends MyTest {
                            @Test
                            public void checkInheritedHelper() {
                                helper();
                            }
                        }
                        """, """
                        import org.junit.Rule;
                        import org.junit.Test;
                        import org.jvnet.hudson.test.JenkinsRule;
                        import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

                        @WithJenkins
                        public class MyTest {

                            @Test
                            public void check(JenkinsRule jr) {
                                helper(jr);
                                verify(1);
                            }

                            protected void helper(JenkinsRule jr) {
                                verify("rule", jr);
                            }

                            private void verify(String message, JenkinsRule jr) {
                                org.junit.Assert.assertNotNull(message, jr);
                            }

                            private void verify(int value) {}
                        }
                        class Child extends MyTest {
                            @Test
                            public void checkInheritedHelper(JenkinsRule jr) {
                                helper(jr);
                            }
                        }
                        """));
    }

    @Test
    void passesRuleToHelper() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new AnnotateWithJenkins())
                            .parser(parser)
                            .expectedCyclesThatMakeChanges(1)
                            .cycles(1);
                },
                // language=java
                java("""
                        import org.junit.Rule;
                        import org.jvnet.hudson.test.JenkinsRule;
                        import org.junit.Test;

                        public class MyTest {
                            @Rule
                            public JenkinsRule jr = new JenkinsRule();

                            @Test
                            public void myTestMethod() {
                                org.junit.Assert.assertNotNull(jr);
                            }

                            @Test
                            public void myTestMethodWithParam(String str) {
                                org.junit.Assert.assertNotNull(jr);
                            }
                        }
                        """, """
                        import org.junit.Rule;
                        import org.jvnet.hudson.test.JenkinsRule;
                        import org.jvnet.hudson.test.junit.jupiter.WithJenkins;
                        import org.junit.Test;

                        @WithJenkins
                        public class MyTest {

                            @Test
                            public void myTestMethod(JenkinsRule jr) {
                                org.junit.Assert.assertNotNull(jr);
                            }

                            @Test
                            public void myTestMethodWithParam(String str, JenkinsRule jr) {
                                org.junit.Assert.assertNotNull(jr);
                            }
                        }
                        """));
    }

    @Test
    void shouldAddWithJenkinsAnnotationWhenRuleWithJenkinsRuleIsUsedAndPassJenkinsRuleAsParameter() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new AnnotateWithJenkins())
                            .parser(parser)
                            .expectedCyclesThatMakeChanges(1)
                            .cycles(1);
                },
                // language=java
                java("""
                        import org.junit.Rule;
                        import org.jvnet.hudson.test.JenkinsRule;
                        import org.junit.Test;

                        public class MyTest {
                            @Rule
                            public JenkinsRule jr = new JenkinsRule();

                            @Test
                            public void myTestMethod() {
                                jr.before();
                            }

                            @Test
                            public void myTestMethodWithParam(String str) {
                                jr.before();
                            }
                        }
                        """, """
                        import org.junit.Rule;
                        import org.jvnet.hudson.test.JenkinsRule;
                        import org.jvnet.hudson.test.junit.jupiter.WithJenkins;
                        import org.junit.Test;

                        @WithJenkins
                        public class MyTest {

                            @Test
                            public void myTestMethod(JenkinsRule jr) {
                                jr.before();
                            }

                            @Test
                            public void myTestMethodWithParam(String str, JenkinsRule jr) {
                                jr.before();
                            }
                        }
                        """));
    }

    @Test
    void shouldAddWithJenkinsAnnotationWhenRuleWithJenkinsRuleIsUsedAndPassJenkinsRuleAsParameterInChildAndParent() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new AnnotateWithJenkins())
                            .parser(parser)
                            .expectedCyclesThatMakeChanges(1)
                            .cycles(1);
                },
                // language=java
                java("""
                        import org.junit.Rule;
                        import org.jvnet.hudson.test.JenkinsRule;
                        import org.junit.Test;

                        public class MyTest {
                            @Rule
                            public JenkinsRule jenkinsRule = new JenkinsRule();

                            @Test
                            public void myTestMethod() {
                                jenkinsRule.before();
                            }

                            @Test
                            public void myTestMethodWithParam(String str) {
                                jenkinsRule.before();
                            }
                        }
                        class MyTestChild extends MyTest {
                            @Test
                            public void myTestMethodChild() {
                                jenkinsRule.before();
                            }

                            @Test
                            public void myTestMethodWithParamChild(String str) {
                                jenkinsRule.before();
                            }
                        }
                        """, """
                        import org.junit.Rule;
                        import org.jvnet.hudson.test.JenkinsRule;
                        import org.jvnet.hudson.test.junit.jupiter.WithJenkins;
                        import org.junit.Test;

                        @WithJenkins
                        public class MyTest {

                            @Test
                            public void myTestMethod(JenkinsRule jenkinsRule) {
                                jenkinsRule.before();
                            }

                            @Test
                            public void myTestMethodWithParam(String str, JenkinsRule jenkinsRule) {
                                jenkinsRule.before();
                            }
                        }
                        class MyTestChild extends MyTest {
                            @Test
                            public void myTestMethodChild(JenkinsRule jenkinsRule) {
                                jenkinsRule.before();
                            }

                            @Test
                            public void myTestMethodWithParamChild(String str, JenkinsRule jenkinsRule) {
                                jenkinsRule.before();
                            }
                        }
                        """));
    }

    @Test
    void shouldAddWithJenkinsAnnotationWhenRuleWithJenkinsRuleIsUsedButNotPassJenkinsRuleAsParameter() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new AnnotateWithJenkins())
                            .parser(parser)
                            .expectedCyclesThatMakeChanges(1)
                            .cycles(1);
                },
                // language=java
                java("""
                        import org.junit.Rule;
                        import org.jvnet.hudson.test.JenkinsRule;
                        import org.junit.Test;

                        public class MyTest {
                            @Rule
                            public JenkinsRule j = new JenkinsRule();

                            @Test
                            public void myTestMethod() {
                                // j.before();
                            }
                        }
                        """, """
                        import org.junit.Rule;
                        import org.jvnet.hudson.test.JenkinsRule;
                        import org.jvnet.hudson.test.junit.jupiter.WithJenkins;
                        import org.junit.Test;

                        @WithJenkins
                        public class MyTest {

                            @Test
                            public void myTestMethod() {
                                // j.before();
                            }
                        }
                        """));
    }

    @Test
    void shouldNotAddWithJenkinsAnnotationWhenRuleIsNotUsed() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new AnnotateWithJenkins()).parser(parser);
                },
                // language=java
                java("""
                        import org.junit.Test;

                        public class AnotherTest {
                            @Test
                            public void myTestMethod() {
                                // some test
                            }
                        }
                        """));
    }

    @Test
    void shouldNotAddWithJenkinsAnnotationWhenRuleIsNotJenkinsRule() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new AnnotateWithJenkins()).parser(parser);
                },
                // language=java
                java("""
                        import org.junit.Rule;
                        import org.junit.rules.TemporaryFolder;
                        import org.junit.Test;

                        public class FolderTest {
                            @Rule
                            public TemporaryFolder folder = new TemporaryFolder();

                            @Test
                            public void myTestMethod() {
                                // some test
                            }
                        }
                        """));
    }

    @Test
    void shouldHandlePrimitiveAndArrayFieldsInTestClass() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new AnnotateWithJenkins())
                            .parser(parser)
                            .expectedCyclesThatMakeChanges(1)
                            .cycles(1);
                },
                // language=java
                java("""
                        import org.junit.Rule;
                        import org.jvnet.hudson.test.JenkinsRule;
                        import org.junit.Test;

                        public class PrimitiveFieldTest {
                            private int count = 0;
                            private String[] args = new String[0];

                            @Rule
                            public JenkinsRule j = new JenkinsRule();

                            @Test
                            public void myTestMethod() {
                                j.before();
                            }
                        }
                        """, """
                        import org.junit.Rule;
                        import org.jvnet.hudson.test.JenkinsRule;
                        import org.jvnet.hudson.test.junit.jupiter.WithJenkins;
                        import org.junit.Test;

                        @WithJenkins
                        public class PrimitiveFieldTest {
                            private int count = 0;
                            private String[] args = new String[0];

                            @Test
                            public void myTestMethod(JenkinsRule j) {
                                j.before();
                            }
                        }
                        """));
    }
}
