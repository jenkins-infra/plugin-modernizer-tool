package io.jenkins.tools.pluginmodernizer.core.recipes;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.openrewrite.ExecutionContext;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.java.ChangeType;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.service.ImportService;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.TypeTree;
import org.openrewrite.java.tree.TypeUtils;

public class MigrateJsr305WhenAnnotations extends Recipe {
    private static final String WHEN = "javax.annotation.meta.When";
    private static final String RETAINED_TYPES = MigrateJsr305WhenAnnotations.class.getName() + ".retainedTypes";
    private static final Map<String, String> TYPES = Map.of(
            "javax.annotation.Nonnull", "edu.umd.cs.findbugs.annotations.NonNull",
            "javax.annotation.CheckReturnValue", "edu.umd.cs.findbugs.annotations.CheckReturnValue");

    @Override
    public String getDisplayName() {
        return "Migrate JSR-305 annotations with compatible when values";
    }

    @Override
    public String getDescription() {
        return "Migrates Nonnull and CheckReturnValue to SpotBugs when their when value is absent or ALWAYS, "
                + "and preserves annotations with other values.";
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new JavaIsoVisitor<>() {
            @Override
            public J.CompilationUnit visitCompilationUnit(J.CompilationUnit cu, ExecutionContext ctx) {
                Set<String> retainedTypes = new HashSet<>();
                new JavaIsoVisitor<Set<String>>() {
                    @Override
                    public J.Annotation visitAnnotation(J.Annotation annotation, Set<String> retained) {
                        JavaType.FullyQualified type = TypeUtils.asFullyQualified(annotation.getType());
                        if (type != null
                                && TYPES.containsKey(type.getFullyQualifiedName())
                                && !canMigrate(annotation)) {
                            retained.add(type.getFullyQualifiedName());
                        }
                        return super.visitAnnotation(annotation, retained);
                    }
                }.visit(cu, retainedTypes);
                getCursor().putMessage(RETAINED_TYPES, retainedTypes);

                J.CompilationUnit result = super.visitCompilationUnit(cu, ctx);
                for (Map.Entry<String, String> type : TYPES.entrySet()) {
                    if (!retainedTypes.contains(type.getKey())) {
                        result = (J.CompilationUnit) new ChangeType(type.getKey(), type.getValue(), true)
                                .getVisitor()
                                .visitNonNull(result, ctx);
                    }
                }
                return result;
            }

            @Override
            public J.Annotation visitAnnotation(J.Annotation annotation, ExecutionContext ctx) {
                J.Annotation result = super.visitAnnotation(annotation, ctx);
                JavaType.FullyQualified type = TypeUtils.asFullyQualified(result.getType());
                String target = type == null ? null : TYPES.get(type.getFullyQualifiedName());
                if (target == null || !canMigrate(result)) {
                    return result;
                }

                if (result.getArguments() != null && !result.getArguments().isEmpty()) {
                    result = result.withArguments(null);
                    maybeRemoveImport(WHEN);
                    maybeRemoveImport(WHEN + ".ALWAYS");
                }

                Set<String> retainedTypes = getCursor().getNearestMessage(RETAINED_TYPES);
                if (retainedTypes != null && retainedTypes.contains(type.getFullyQualifiedName())) {
                    // A global type change would also rewrite annotations whose when value must be kept.
                    J.FieldAccess targetType = TypeTree.build(target);
                    result = result.withAnnotationType(
                            targetType.withName(targetType.getName().withType(targetType.getType())));
                    maybeRemoveImport(type.getFullyQualifiedName());
                    doAfterVisit(service(ImportService.class).shortenFullyQualifiedTypeReferencesIn(result));
                }
                return result;
            }
        };
    }

    private static boolean canMigrate(J.Annotation annotation) {
        List<Expression> arguments = annotation.getArguments();
        if (arguments == null || arguments.isEmpty() || arguments.size() == 1 && arguments.get(0) instanceof J.Empty) {
            return true;
        }
        if (arguments.size() != 1
                || !(arguments.get(0) instanceof J.Assignment assignment)
                || !(assignment.getVariable() instanceof J.Identifier name)
                || !"when".equals(name.getSimpleName())) {
            return false;
        }
        JavaType.Variable constant = null;
        if (assignment.getAssignment() instanceof J.FieldAccess field) {
            constant = field.getName().getFieldType();
        } else if (assignment.getAssignment() instanceof J.Identifier identifier) {
            constant = identifier.getFieldType();
        }
        return constant != null
                && "ALWAYS".equals(constant.getName())
                && TypeUtils.isOfClassType(constant.getOwner(), WHEN);
    }
}
