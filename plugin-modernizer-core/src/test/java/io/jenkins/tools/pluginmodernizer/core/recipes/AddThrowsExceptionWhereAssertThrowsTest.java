package io.jenkins.tools.pluginmodernizer.core.recipes;

import static org.openrewrite.java.Assertions.java;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openrewrite.test.RewriteTest;

/**
 * Test for {@link AddThrowsExceptionWhereAssertThrows}.
 */
@Execution(ExecutionMode.CONCURRENT)
public class AddThrowsExceptionWhereAssertThrowsTest implements RewriteTest {

    @Test
    void shouldAddThrowsExceptionToTestMethodWhenUsingAssertThrows() {
        rewriteRun(
                spec -> spec.recipe(new AddThrowsExceptionWhereAssertThrows()),
                // language=java
                java("""
                    import static org.junit.jupiter.api.Assertions.assertThrows;
                    import org.junit.jupiter.api.Test;

                    public class MyTest {
                        @Test
                        public void testSomething() {
                            assertThrows(Exception.class, () -> {
                                //someMethod()
                             });
                        }
                    }
                    """, """
                    import static org.junit.jupiter.api.Assertions.assertThrows;
                    import org.junit.jupiter.api.Test;

                    public class MyTest {
                        @Test
                        public void testSomething() throws Exception {
                            assertThrows(Exception.class, () -> {
                                //someMethod()
                             });
                        }
                    }
                    """));
    }

    @Test
    void shouldAddThrowsExceptionForQualifiedAssertThrows() {
        rewriteRun(
                spec -> spec.recipe(new AddThrowsExceptionWhereAssertThrows()),
                // language=java
                java("""
                        import org.junit.jupiter.api.Assertions;
                        import org.junit.jupiter.api.Test;

                        public class MyTest {
                            @Test
                            public void testSomething() {
                                Assertions.assertThrows(Exception.class, () -> {
                                  //someMethod();
                                });
                            }
                        }
                        """, """
                        import org.junit.jupiter.api.Assertions;
                        import org.junit.jupiter.api.Test;

                        public class MyTest {
                            @Test
                            public void testSomething() throws Exception {
                                Assertions.assertThrows(Exception.class, () -> {
                                  //someMethod();
                                });
                            }
                        }
                        """));
    }

    @Test
    void shouldNotAddThrowsExceptionIfAlreadyPresent() {
        rewriteRun(
                spec -> spec.recipe(new AddThrowsExceptionWhereAssertThrows()),
                // language=java
                java("""
                        import static org.junit.jupiter.api.Assertions.assertThrows;
                        import org.junit.jupiter.api.Test;

                        public class MyTest {
                            @Test
                            public void testSomething() throws Exception {
                                assertThrows(Exception.class, () -> {
                                  //someMethod();
                                });
                            }
                        }
                        """));
    }

    @Test
    void shouldNotAddThrowsExceptionIfNoAssertThrows() {
        rewriteRun(
                spec -> spec.recipe(new AddThrowsExceptionWhereAssertThrows()),
                // language=java
                java("""
                        import org.junit.jupiter.api.Test;

                        public class MyTest {
                            @Test
                            public void testSomething() {
                                // No assertThrows
                            }
                        }
                        """));
    }

    @Test
    void preservesThrowsThrowableWhenUsingAssertThrows() {
        rewriteRun(spec -> spec.recipe(new AddThrowsExceptionWhereAssertThrows()), java("""
                        import static org.junit.jupiter.api.Assertions.assertThrows;
                        import org.junit.jupiter.api.Test;

                        class ExampleTest {
                            @Test
                            void testSomething() throws Throwable {
                                assertThrows(Exception.class, () -> {});
                                throw new CustomThrowable();
                            }

                            static class CustomThrowable extends Throwable {}
                        }
                        """));
    }

    @Test
    void shouldAddThrowsExceptionAlongWithExistingThrowsByReplacingIt() {
        rewriteRun(
                spec -> spec.recipe(new AddThrowsExceptionWhereAssertThrows()),
                // language=java
                java("""
                        import static org.junit.jupiter.api.Assertions.assertThrows;
                        import org.junit.jupiter.api.Test;
                        import java.io.IOException;

                        public class MyTest {
                            @Test
                            public void testSomething() throws IOException {
                                assertThrows(Exception.class, () -> {
                                  //someMethod();
                                });
                            }
                        }
                        """, """
                        import static org.junit.jupiter.api.Assertions.assertThrows;
                        import org.junit.jupiter.api.Test;
                        import java.io.IOException;

                        public class MyTest {
                            @Test
                            public void testSomething() throws Exception {
                                assertThrows(Exception.class, () -> {
                                  //someMethod();
                                });
                            }
                        }
                        """));
    }

    @ParameterizedTest
    @ValueSource(strings = {"@Override", ""})
    void shouldPreserveSuperclassContract(String overrideAnnotation) {
        rewriteRun(spec -> spec.recipe(new AddThrowsExceptionWhereAssertThrows()), java("""
                import static org.junit.jupiter.api.Assertions.assertThrows;
                import org.junit.jupiter.api.Test;

                class BaseTest {
                    public void check() {}
                }

                class ExampleTest extends BaseTest {
                    %s
                    @Test
                    public void check() {
                        assertThrows(Exception.class, () -> {});
                    }
                }
                """.formatted(
                        overrideAnnotation)));
    }

    @Test
    void shouldPreserveNarrowInterfaceContract() {
        rewriteRun(spec -> spec.recipe(new AddThrowsExceptionWhereAssertThrows()), java("""
                import static org.junit.jupiter.api.Assertions.assertThrows;
                import org.junit.jupiter.api.Test;
                import java.io.IOException;

                interface Contract {
                    void check() throws IOException;
                }

                class ExampleTest implements Contract {
                    @Override
                    @Test
                    public void check() throws IOException {
                        assertThrows(Exception.class, () -> {});
                    }
                }
                """));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Wide, Narrow", "Narrow, Wide"})
    void shouldRespectEveryInterfaceContract(String interfaces) {
        rewriteRun(spec -> spec.recipe(new AddThrowsExceptionWhereAssertThrows()), java("""
                import static org.junit.jupiter.api.Assertions.assertThrows;
                import org.junit.jupiter.api.Test;
                import java.io.IOException;

                interface Wide {
                    void check() throws Exception;
                }

                interface Narrow {
                    void check() throws IOException;
                }

                class ExampleTest implements %s {
                    @Test
                    public void check() throws IOException {
                        assertThrows(Exception.class, () -> {});
                    }
                }
                """.formatted(interfaces)));
    }

    @Test
    void shouldRespectInterfaceEvenWhenSuperclassAllowsException() {
        rewriteRun(spec -> spec.recipe(new AddThrowsExceptionWhereAssertThrows()), java("""
                import static org.junit.jupiter.api.Assertions.assertThrows;
                import org.junit.jupiter.api.Test;

                class BaseTest {
                    public void check() throws Exception {}
                }

                interface Contract {
                    void check();
                }

                class ExampleTest extends BaseTest implements Contract {
                    @Test
                    public void check() {
                        assertThrows(Exception.class, () -> {});
                    }
                }
                """));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Exception", "Throwable"})
    void shouldMigrateWhenSuperclassAllowsException(String inheritedException) {
        String before = """
                import static org.junit.jupiter.api.Assertions.assertThrows;
                import org.junit.jupiter.api.Test;

                class BaseTest {
                    public void check() throws %s {}
                }

                class ExampleTest extends BaseTest {
                    @Override
                    @Test
                    public void check() {
                        assertThrows(Exception.class, () -> {});
                    }
                }
                """.formatted(inheritedException);
        rewriteRun(
                spec -> spec.recipe(new AddThrowsExceptionWhereAssertThrows()),
                java(before, before.replace("public void check() {", "public void check() throws Exception {")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Exception", "Throwable"})
    void shouldMigrateWhenInterfaceAllowsException(String inheritedException) {
        String before = """
                import static org.junit.jupiter.api.Assertions.assertThrows;
                import org.junit.jupiter.api.Test;

                interface Contract {
                    void check() throws %s;
                }

                class ExampleTest implements Contract {
                    @Test
                    public void check() {
                        assertThrows(Exception.class, () -> {});
                    }
                }
                """.formatted(inheritedException);
        rewriteRun(
                spec -> spec.recipe(new AddThrowsExceptionWhereAssertThrows()),
                java(before, before.replace("public void check() {", "public void check() throws Exception {")));
    }

    @Test
    void shouldNotTreatPrivateSuperclassMethodAsAnOverride() {
        String before = """
                import static org.junit.jupiter.api.Assertions.assertThrows;
                import org.junit.jupiter.api.Test;

                class BaseTest {
                    private void check() {}
                }

                class ExampleTest extends BaseTest {
                    @Test
                    public void check() {
                        assertThrows(Exception.class, () -> {});
                    }
                }
                """;
        rewriteRun(
                spec -> spec.recipe(new AddThrowsExceptionWhereAssertThrows()),
                java(before, before.replace("public void check() {", "public void check() throws Exception {")));
    }

    @Test
    void shouldNotTreatOverloadAsAnOverride() {
        String before = """
                import static org.junit.jupiter.api.Assertions.assertThrows;
                import org.junit.jupiter.api.Test;

                class BaseTest {
                    public void check(String value) {}
                }

                class ExampleTest extends BaseTest {
                    @Test
                    public void check() {
                        assertThrows(Exception.class, () -> {});
                    }
                }
                """;
        rewriteRun(
                spec -> spec.recipe(new AddThrowsExceptionWhereAssertThrows()),
                java(before, before.replace("public void check() {", "public void check() throws Exception {")));
    }

    @Test
    void shouldPreserveProtectedSuperclassContractAcrossPackages() {
        rewriteRun(spec -> spec.recipe(new AddThrowsExceptionWhereAssertThrows()), java("""
                        package base;

                        public class BaseTest {
                            protected void check() {}
                        }
                        """), java("""
                        package example;

                        import static org.junit.jupiter.api.Assertions.assertThrows;
                        import org.junit.jupiter.api.Test;

                        class ExampleTest extends base.BaseTest {
                            @Test
                            public void check() {
                                assertThrows(Exception.class, () -> {});
                            }
                        }
                        """));
    }

    @Test
    void shouldPreserveIndirectInterfaceContract() {
        rewriteRun(spec -> spec.recipe(new AddThrowsExceptionWhereAssertThrows()), java("""
                import static org.junit.jupiter.api.Assertions.assertThrows;
                import org.junit.jupiter.api.Test;

                interface Contract {
                    void check();
                }

                interface Intermediate extends Contract {}

                class ExampleTest implements Intermediate {
                    @Test
                    public void check() {
                        assertThrows(Exception.class, () -> {});
                    }
                }
                """));
    }

    @Test
    void shouldPreserveGenericNarrowExceptionContract() {
        rewriteRun(spec -> spec.recipe(new AddThrowsExceptionWhereAssertThrows()), java("""
                import static org.junit.jupiter.api.Assertions.assertThrows;
                import org.junit.jupiter.api.Test;
                import java.io.IOException;

                interface Contract<E extends Exception> {
                    void check() throws E;
                }

                class ExampleTest implements Contract<IOException> {
                    @Test
                    public void check() throws IOException {
                        assertThrows(Exception.class, () -> {});
                    }
                }
                """));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " throws IOException"})
    void shouldPreserveStaticSuperclassContract(String throwsClause) {
        rewriteRun(spec -> spec.recipe(new AddThrowsExceptionWhereAssertThrows()), java("""
                import static org.junit.jupiter.api.Assertions.assertThrows;
                import org.junit.jupiter.api.Test;
                import java.io.IOException;

                class BaseTest {
                    public static void check()%1$s {}
                }

                class ExampleTest extends BaseTest {
                    @Test
                    public static void check()%1$s {
                        assertThrows(Exception.class, () -> {});
                    }
                }
                """.formatted(throwsClause)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Exception", "Throwable"})
    void shouldMigrateWhenStaticSuperclassAllowsException(String inheritedException) {
        String before = """
                import static org.junit.jupiter.api.Assertions.assertThrows;
                import org.junit.jupiter.api.Test;

                class BaseTest {
                    public static void check() throws %s {}
                }

                class ExampleTest extends BaseTest {
                    @Test
                    public static void check() {
                        assertThrows(Exception.class, () -> {});
                    }
                }
                """.formatted(inheritedException);
        rewriteRun(
                spec -> spec.recipe(new AddThrowsExceptionWhereAssertThrows()),
                java(
                        before,
                        before.replace(
                                "public static void check() {", "public static void check() throws Exception {")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"static ", ""})
    void shouldNotInheritStaticInterfaceMethod(String modifier) {
        String before = """
                import static org.junit.jupiter.api.Assertions.assertThrows;
                import org.junit.jupiter.api.Test;

                interface Contract {
                    static void check() {}
                }

                class ExampleTest implements Contract {
                    @Test
                    public %svoid check() {
                        assertThrows(Exception.class, () -> {});
                    }
                }
                """.formatted(modifier);
        rewriteRun(
                spec -> spec.recipe(new AddThrowsExceptionWhereAssertThrows()),
                java(
                        before,
                        before.replace(
                                "public " + modifier + "void check() {",
                                "public " + modifier + "void check() throws Exception {")));
    }

    @Test
    void shouldNotInheritPrivateStaticSuperclassMethod() {
        String before = """
                import static org.junit.jupiter.api.Assertions.assertThrows;
                import org.junit.jupiter.api.Test;

                class BaseTest {
                    private static void check() {}
                }

                class ExampleTest extends BaseTest {
                    @Test
                    public static void check() {
                        assertThrows(Exception.class, () -> {});
                    }
                }
                """;
        rewriteRun(
                spec -> spec.recipe(new AddThrowsExceptionWhereAssertThrows()),
                java(
                        before,
                        before.replace(
                                "public static void check() {", "public static void check() throws Exception {")));
    }

    @Test
    void shouldPreserveIndirectProtectedStaticSuperclassContractAcrossPackages() {
        rewriteRun(spec -> spec.recipe(new AddThrowsExceptionWhereAssertThrows()), java("""
                        package base;

                        public class BaseTest {
                            protected static void check() {}
                        }
                        """), java("""
                        package example;

                        import static org.junit.jupiter.api.Assertions.assertThrows;
                        import org.junit.jupiter.api.Test;

                        class Intermediate extends base.BaseTest {}

                        class ExampleTest extends Intermediate {
                            @Test
                            public static void check() {
                                assertThrows(Exception.class, () -> {});
                            }
                        }
                        """));
    }

    @Test
    void shouldPreserveThrowsThrowable() {
        rewriteRun(
                spec -> spec.recipe(new AddThrowsExceptionWhereAssertThrows()),
                // language=java
                java("""
                        import static org.junit.jupiter.api.Assertions.assertThrows;
                        import org.junit.jupiter.api.Test;

                        public class MyTest {
                            @Test
                            public void testSomething() throws Throwable {
                                assertThrows(Exception.class, () -> {
                                  //someMethod();
                                });
                                throw new CustomThrowable();
                            }

                            static class CustomThrowable extends Throwable {}
                        }
                        """));
    }
}
