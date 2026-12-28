package io.jenkins.tools.pluginmodernizer.core.recipes;

import static io.jenkins.tools.pluginmodernizer.core.recipes.DeclarativeRecipesTest.collectRewriteTestDependencies;
import static org.openrewrite.java.Assertions.java;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openrewrite.java.JavaParser;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

class JavaxAnnotationsToSpotbugsTest implements RewriteTest {
    private static final String NAME = "io.jenkins.tools.pluginmodernizer.JavaxAnnotationsToSpotbugs";

    @Override
    public void defaults(RecipeSpec spec) {
        var parser = JavaParser.fromJavaVersion().classpath("spotbugs-annotations");
        collectRewriteTestDependencies().stream()
                .filter(path -> {
                    String name = path.getFileName().toString();
                    return name.startsWith("jsr305-") || name.startsWith("javax.annotation-api-");
                })
                .forEach(parser::addClasspathEntry);
        spec.parser(parser).recipeFromResource("/META-INF/rewrite/recipes.yml", NAME);

    }

    @Test
    void plainNonnullMigrates() {
        rewriteRun(java("""
                import javax.annotation.Nonnull;

                class Example {
                    @Nonnull
                    String value = "value";
                }
                """, """
                import edu.umd.cs.findbugs.annotations.NonNull;

                class Example {
                    @NonNull
                    String value = "value";
                }
                """));
    }

    @Test
    void explicitDefaultNonnullArgumentProducesCompilableOutput() {
        rewriteRun(java("""
                import javax.annotation.Nonnull;
                import javax.annotation.meta.When;

                class Example {
                    @Nonnull(when = When.ALWAYS)
                    String value = "value";
                }
                """, """
                import edu.umd.cs.findbugs.annotations.NonNull;

                class Example {
                    @NonNull
                    String value = "value";
                }
                """));
    }

    @Test
    void explicitDefaultCheckReturnValueArgumentProducesCompilableOutput() {
        rewriteRun(java("""
                import javax.annotation.CheckReturnValue;
                import javax.annotation.meta.When;

                class Example {
                    @CheckReturnValue(when = When.ALWAYS)
                    String value() {
                        return "value";
                    }
                }
                """, """
                import edu.umd.cs.findbugs.annotations.CheckReturnValue;

                class Example {
                    @CheckReturnValue
                    String value() {
                        return "value";
                    }
                }
                """));
    }

    @Test
    void migratesAllSupportedAnnotationsWithoutArguments() {
        rewriteRun(java("""
                import javax.annotation.CheckForNull;
                import javax.annotation.CheckReturnValue;
                import javax.annotation.Nonnull;
                import javax.annotation.Nullable;

                class Example {
                    @Nonnull
                    String required = "value";
                    @Nullable
                    String optional;
                    @CheckForNull
                    String checked;

                    @CheckReturnValue
                    String value() {
                        return required;
                    }
                }
                """, """
                import edu.umd.cs.findbugs.annotations.CheckForNull;
                import edu.umd.cs.findbugs.annotations.CheckReturnValue;
                import edu.umd.cs.findbugs.annotations.NonNull;
                import edu.umd.cs.findbugs.annotations.Nullable;

                class Example {
                    @NonNull
                    String required = "value";
                    @Nullable
                    String optional;
                    @CheckForNull
                    String checked;

                    @CheckReturnValue
                    String value() {
                        return required;
                    }
                }
                """));
    }

    @Test
    void removesStaticImportOfExplicitDefault() {
        rewriteRun(java("""
                import static javax.annotation.meta.When.ALWAYS;

                import javax.annotation.Nonnull;

                class Example {
                    @Nonnull(when = ALWAYS)
                    String value = "value";
                }
                """, """
                import edu.umd.cs.findbugs.annotations.NonNull;

                class Example {
                    @NonNull
                    String value = "value";
                }
                """));
    }

    @Test
    void migratesFullyQualifiedExplicitDefault() {
        rewriteRun(java("""
                class Example {
                    @javax.annotation.Nonnull(when = javax.annotation.meta.When.ALWAYS)
                    String value = "value";
                }
                """, """
                import edu.umd.cs.findbugs.annotations.NonNull;

                class Example {
                    @NonNull
                    String value = "value";
                }
                """));
    }

    @ParameterizedTest
    @ValueSource(strings = {"MAYBE", "NEVER", "UNKNOWN"})
    void preservesNonDefaultWhenValues(String when) {
        rewriteRun(java("""
                import javax.annotation.CheckReturnValue;
                import javax.annotation.Nonnull;
                import javax.annotation.meta.When;

                class Example {
                    @Nonnull(when = When.%1$s)
                    String value;

                    @CheckReturnValue(when = When.%1$s)
                    String value() {
                        return value;
                    }
                }
                """.formatted(when)));
    }

    @Test
    void migratesDefaultNonnullAlongsideRetainedNonnull() {
        rewriteRun(java("""
                import javax.annotation.Nonnull;
                import javax.annotation.meta.When;

                class Example {
                    @Nonnull(when = When.ALWAYS)
                    String required = "value";
                    @Nonnull
                    String alsoRequired = "value";
                    @Nonnull(when = When.MAYBE)
                    String optional;
                }
                """, """
                import edu.umd.cs.findbugs.annotations.NonNull;

                import javax.annotation.Nonnull;
                import javax.annotation.meta.When;

                class Example {
                    @NonNull
                    String required = "value";
                    @NonNull
                    String alsoRequired = "value";
                    @Nonnull(when = When.MAYBE)
                    String optional;
                }
                """));
    }

    @Test
    void keepsConflictingCheckReturnValueTypesDistinct() {
        rewriteRun(java("""
                import javax.annotation.CheckReturnValue;
                import javax.annotation.meta.When;

                class Example {
                    @CheckReturnValue(when = When.ALWAYS)
                    String required() { return "value"; }
                    @CheckReturnValue(when = When.NEVER)
                    String optional() { return "value"; }
                }
                """, """
                import javax.annotation.CheckReturnValue;
                import javax.annotation.meta.When;

                class Example {
                    @edu.umd.cs.findbugs.annotations.CheckReturnValue
                    String required() { return "value"; }
                    @CheckReturnValue(when = When.NEVER)
                    String optional() { return "value"; }
                }
                """));
    }

    @Test
    void preservesOtherStaticWhenImports() {
        rewriteRun(java("""
                import static javax.annotation.meta.When.ALWAYS;
                import static javax.annotation.meta.When.MAYBE;

                import javax.annotation.Nonnull;

                class Example {
                    @Nonnull(when = ALWAYS)
                    String required = "value";
                    @Nonnull(when = MAYBE)
                    String optional;
                }
                """, """
                import static javax.annotation.meta.When.MAYBE;

                import javax.annotation.Nonnull;

                import edu.umd.cs.findbugs.annotations.NonNull;

                class Example {
                    @NonNull
                    String required = "value";
                    @Nonnull(when = MAYBE)
                    String optional;
                }
                """));
    }

    @Test
    void continuesMigratingClassLiteralsWhenNoAnnotationsAreRetained() {
        rewriteRun(java("""
                import javax.annotation.Nonnull;

                class Example {
                    @Nonnull(when = javax.annotation.meta.When.ALWAYS)
                    String value = "value";
                    Class<Nonnull> annotationType = Nonnull.class;
                }
                """, """
                import edu.umd.cs.findbugs.annotations.NonNull;

                class Example {
                    @NonNull
                    String value = "value";
                    Class<NonNull> annotationType = NonNull.class;
                }
                """));
    }

    @Test
    void preservesClassLiteralsForRetainedAnnotationTypes() {
        rewriteRun(java("""
                import javax.annotation.Nonnull;
                import javax.annotation.meta.When;

                class Example {
                    @Nonnull(when = When.MAYBE)
                    String value;
                    Class<Nonnull> annotationType = Nonnull.class;
                }
                """));
    }

    @Test
    void preservesUnrelatedJsr250AndJsr305Annotations() {
        rewriteRun(java("""
                import javax.annotation.Generated;
                import javax.annotation.Nonnegative;
                import javax.annotation.ParametersAreNonnullByDefault;
                import javax.annotation.PostConstruct;
                import javax.annotation.PreDestroy;
                import javax.annotation.Resource;

                @Generated("example")
                @ParametersAreNonnullByDefault
                class Example {
                    @Resource
                    String resource;
                    @Nonnegative
                    int count;
                    @PostConstruct
                    void initialize() {}
                    @PreDestroy
                    void destroy() {}
                }
                """));
    }

    @Test
    void migratesAnnotationsWithEmptyParentheses() {
        rewriteRun(java("""
                import javax.annotation.CheckReturnValue;
                import javax.annotation.Nonnull;

                class Example {
                    @Nonnull()
                    String value = "value";
                    @CheckReturnValue()
                    String value() { return value; }
                }
                """, """
                import edu.umd.cs.findbugs.annotations.CheckReturnValue;
                import edu.umd.cs.findbugs.annotations.NonNull;

                class Example {
                    @NonNull
                    String value = "value";
                    @CheckReturnValue
                    String value() { return value; }
                }
                """));
    }
}
