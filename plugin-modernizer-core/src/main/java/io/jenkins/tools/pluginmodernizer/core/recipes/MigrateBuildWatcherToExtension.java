package io.jenkins.tools.pluginmodernizer.core.recipes;

import org.openrewrite.ExecutionContext;
import org.openrewrite.Preconditions;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.AnnotationMatcher;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.search.UsesType;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.TypeUtils;

/**
 * Replace a JUnit 4 {@code @ClassRule BuildWatcher} field by a JUnit 5 {@code @RegisterExtension BuildWatcherExtension}.
 */
public class MigrateBuildWatcherToExtension extends Recipe {

    private static final String BUILD_WATCHER = "org.jvnet.hudson.test.BuildWatcher";
    private static final String BUILD_WATCHER_EXTENSION = "org.jvnet.hudson.test.junit.jupiter.BuildWatcherExtension";
    private static final String CLASS_RULE = "org.junit.ClassRule";
    private static final String REGISTER_EXTENSION = "org.junit.jupiter.api.extension.RegisterExtension";

    @Override
    public String getDisplayName() {
        return "Migrate BuildWatcher to BuildWatcherExtension";
    }

    @Override
    public String getDescription() {
        return "Replaces a static `@ClassRule BuildWatcher` field by a `@RegisterExtension BuildWatcherExtension` field.";
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new UsesType<>(BUILD_WATCHER, false), new JavaIsoVisitor<>() {
            private final AnnotationMatcher classRule = new AnnotationMatcher("@" + CLASS_RULE);
            private final JavaType.FullyQualified extensionType = JavaType.ShallowClass.build(BUILD_WATCHER_EXTENSION);

            @Override
            public J.VariableDeclarations visitVariableDeclarations(
                    J.VariableDeclarations field, ExecutionContext ctx) {
                field = super.visitVariableDeclarations(field, ctx);
                // BuildWatcherExtension only uses class level callbacks, which JUnit runs for static fields.
                // Other forms, such as qualified names or a factory method, are left as they are.
                if (!TypeUtils.isOfClassType(field.getType(), BUILD_WATCHER)
                        || !field.hasModifier(J.Modifier.Type.Static)
                        || !(field.getTypeExpression() instanceof J.Identifier typeName)
                        || field.getLeadingAnnotations().stream()
                                .noneMatch(annotation -> classRule.matches(annotation)
                                        && annotation.getAnnotationType() instanceof J.Identifier)
                        || !field.getVariables().stream()
                                .allMatch(variable -> isNewBuildWatcher(variable.getInitializer()))) {
                    return field;
                }
                field = field.withLeadingAnnotations(ListUtils.map(field.getLeadingAnnotations(), annotation -> {
                    if (classRule.matches(annotation) && annotation.getAnnotationType() instanceof J.Identifier name) {
                        return annotation.withAnnotationType(name.withSimpleName("RegisterExtension")
                                .withType(JavaType.ShallowClass.build(REGISTER_EXTENSION)));
                    }
                    return annotation;
                }));
                field = field.withTypeExpression(
                        typeName.withSimpleName("BuildWatcherExtension").withType(extensionType));
                field = field.withVariables(ListUtils.map(field.getVariables(), variable -> {
                    J.NewClass newClass = (J.NewClass) variable.getInitializer();
                    J.Identifier clazz = (J.Identifier) newClass.getClazz();
                    JavaType.Method constructor = newClass.getConstructorType();
                    newClass = newClass.withClazz(
                            clazz.withSimpleName("BuildWatcherExtension").withType(extensionType));
                    if (constructor != null) {
                        newClass = newClass.withConstructorType(
                                constructor.withDeclaringType(extensionType).withReturnType(extensionType));
                    }
                    variable = variable.withInitializer(newClass);
                    J.Identifier name = variable.getName().withType(extensionType);
                    if (name.getFieldType() != null) {
                        name = name.withFieldType(name.getFieldType().withType(extensionType));
                    }
                    return variable.withName(name);
                }));
                maybeAddImport(BUILD_WATCHER_EXTENSION);
                maybeAddImport(REGISTER_EXTENSION);
                maybeRemoveImport(BUILD_WATCHER);
                maybeRemoveImport(CLASS_RULE);
                return field;
            }

            private boolean isNewBuildWatcher(J initializer) {
                return initializer instanceof J.NewClass newClass
                        && newClass.getBody() == null
                        && newClass.getClazz() instanceof J.Identifier clazz
                        && TypeUtils.isOfClassType(clazz.getType(), BUILD_WATCHER);
            }
        });
    }
}
