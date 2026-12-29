package io.jenkins.tools.pluginmodernizer.core.recipes;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.openrewrite.ExecutionContext;
import org.openrewrite.Recipe;
import org.openrewrite.Tree;
import org.openrewrite.TreeVisitor;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.tree.Flag;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JRightPadded;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.NameTree;
import org.openrewrite.java.tree.Space;
import org.openrewrite.java.tree.TypeUtils;
import org.openrewrite.marker.Markers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class AddThrowsExceptionWhereAssertThrows extends Recipe {

    /**
     * Logger
     */
    private static final Logger LOG = LoggerFactory.getLogger(AddThrowsExceptionWhereAssertThrows.class);

    @Override
    public String getDisplayName() {
        return "Add throws exception to methods using assertThrows";
    }

    @Override
    public String getDescription() {
        return "Adds 'throws Exception' to test methods that contain assertThrows calls.";
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new JavaIsoVisitor<>() {
            // find the test method using assertThrows
            // firstly check if assertThrows is imported, if not skip that file
            @Override
            public J.CompilationUnit visitCompilationUnit(J.CompilationUnit cu, ExecutionContext ctx) {
                // Check for relevant imports
                boolean hasAssertThrowsImport = cu.getImports().stream()
                        .anyMatch(imp -> imp.getPackageName().equals("org.junit.jupiter.api")
                                && (imp.getClassName().equals("Assertions")
                                        || imp.getClassName().equals("*")));
                if (!hasAssertThrowsImport) {
                    return cu; // Skip files without relevant imports
                }

                return super.visitCompilationUnit(cu, ctx);
            }

            @Override
            public J.MethodDeclaration visitMethodDeclaration(J.MethodDeclaration method, ExecutionContext ctx) {
                method = super.visitMethodDeclaration(method, ctx);
                JavaType.Method methodType = method.getMethodType();
                if (methodType == null) {
                    return method;
                }
                // Check if method is a test method (has @Test annotation)
                if (method.getLeadingAnnotations().stream()
                        .anyMatch(annotation -> annotation.getType() != null
                                && annotation.getSimpleName().equals("Test"))) {
                    // Check if method contains assertThrows
                    if (containsAssertThrows(method)) {
                        LOG.info(
                                "Found assertThrows for method {} in class {}",
                                method.getSimpleName(),
                                methodType.getDeclaringType().getFullyQualifiedName());
                        if (declaresThrowable(method)) {
                            return method;
                        }
                        // Check if 'throws Exception' is already present
                        if (method.getThrows() == null
                                || method.getThrows().stream()
                                        .noneMatch(t -> t.getType() != null
                                                && t.getType().toString().equals("java.lang.Exception"))) {
                            // Replacing Throwable with Exception can make a method uncompilable when it throws a
                            // checked type that extends Throwable directly.
                            if (method.getThrows() != null
                                    && method.getThrows().stream()
                                            .anyMatch(t -> t.getType() != null
                                                    && (t.getType().toString().equals("java.lang.Throwable")
                                                            || t.toString().equals("Throwable")))) {
                                LOG.warn(
                                        "Preserving existing 'throws Throwable' on method {} because replacing it with 'throws Exception' could make the method uncompilable.",
                                        method.getSimpleName());
                                return method;
                            }
                            if (!canDeclareException(methodType)) {
                                LOG.info(
                                        "Preserving throws declaration on method {} to respect inherited contracts",
                                        method.getSimpleName());
                                return method;
                            }
                            // Add 'throws Exception'
                            List<NameTree> newThrows = new ArrayList<>();
                            newThrows.add(new JRightPadded<>(
                                            new J.Identifier(
                                                    Tree.randomId(),
                                                    Space.SINGLE_SPACE,
                                                    Markers.EMPTY,
                                                    Collections.emptyList(),
                                                    "Exception",
                                                    JavaType.buildType("java.lang.Exception"),
                                                    null),
                                            Space.SINGLE_SPACE,
                                            Markers.EMPTY)
                                    .getElement());
                            J.MethodDeclaration withThrows = method.withThrows(newThrows);
                            LOG.info(
                                    "Added 'throws Exception' to method {} in class {}",
                                    method.getSimpleName(),
                                    methodType.getDeclaringType().getFullyQualifiedName());
                            return withThrows;
                        }
                    }
                }
                return method;
            }

            private boolean canDeclareException(JavaType.Method method) {
                if (method.hasFlags(Flag.Private)) {
                    return true;
                }
                boolean staticMethod = method.hasFlags(Flag.Static);
                JavaType.FullyQualified declaringType = method.getDeclaringType();
                Deque<JavaType.FullyQualified> ancestors = new ArrayDeque<>(declaringType.getInterfaces());
                if (declaringType.getSupertype() != null) {
                    ancestors.add(declaringType.getSupertype());
                }
                Set<String> visited = new HashSet<>();
                while (!ancestors.isEmpty()) {
                    JavaType.FullyQualified ancestor = ancestors.removeFirst();
                    if (!visited.add(ancestor.getFullyQualifiedName())) {
                        continue;
                    }
                    JavaType.Method inherited = TypeUtils.findDeclaredMethod(
                                    ancestor, method.getName(), method.getParameterTypes())
                            .orElse(null);
                    // Static class methods carry hiding contracts; static interface methods are not inherited.
                    if (inherited != null
                            && !inherited.hasFlags(Flag.Private)
                            && inherited.hasFlags(Flag.Static) == staticMethod
                            && (!staticMethod
                                    || inherited.getDeclaringType().getKind() != JavaType.FullyQualified.Kind.Interface)
                            && (inherited.hasFlags(Flag.Public)
                                    || inherited.hasFlags(Flag.Protected)
                                    || inherited
                                            .getDeclaringType()
                                            .getPackageName()
                                            .equals(declaringType.getPackageName()))) {
                        // A generic throws type can be specialized to a narrower exception.
                        boolean permitsException = inherited.getThrownExceptions().stream()
                                .anyMatch(exception -> exception instanceof JavaType.FullyQualified
                                        && (TypeUtils.isOfClassType(exception, "java.lang.Exception")
                                                || TypeUtils.isOfClassType(exception, "java.lang.Throwable")));
                        if (!permitsException) {
                            return false;
                        }
                    }
                    if (ancestor.getSupertype() != null) {
                        ancestors.add(ancestor.getSupertype());
                    }
                    ancestors.addAll(ancestor.getInterfaces());
                }
                return true;
            }

            private boolean declaresThrowable(J.MethodDeclaration method) {
                if (method.getThrows() == null) {
                    return false;
                }
                return method.getThrows().stream().anyMatch(type -> {
                    if (type instanceof J.Identifier identifier && "Throwable".equals(identifier.getSimpleName())) {
                        return true;
                    }
                    return type.getType() != null
                            && "java.lang.Throwable".equals(type.getType().toString());
                });
            }

            private boolean containsAssertThrows(J.MethodDeclaration method) {
                AtomicBoolean found = new AtomicBoolean(false);
                new JavaIsoVisitor<AtomicBoolean>() {
                    @Override
                    public J.MethodInvocation visitMethodInvocation(
                            J.MethodInvocation methodInvocation, AtomicBoolean found) {
                        if (found.get()) return methodInvocation; // Short-circuit if already found
                        if ("assertThrows".equals(methodInvocation.getSimpleName())) {
                            if (methodInvocation.getSelect() == null
                                    || (methodInvocation.getSelect() instanceof J.Identifier
                                            && "Assertions"
                                                    .equals(((J.Identifier) methodInvocation.getSelect())
                                                            .getSimpleName()))) {
                                found.set(true);
                            }
                        }
                        return super.visitMethodInvocation(methodInvocation, found);
                    }
                }.visit(method.getBody(), found);
                return found.get();
            }
        };
    }
}
