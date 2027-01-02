package io.jenkins.tools.pluginmodernizer.core.recipes;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.openrewrite.ExecutionContext;
import org.openrewrite.ScanningRecipe;
import org.openrewrite.Tree;
import org.openrewrite.TreeVisitor;
import org.openrewrite.java.AnnotationMatcher;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.Flag;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JRightPadded;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.Space;
import org.openrewrite.java.tree.TypeUtils;
import org.openrewrite.marker.Markers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class AnnotateWithJenkins extends ScanningRecipe<AnnotateWithJenkins.RuleScan> {

    private static final String JENKINS_RULE = "org.jvnet.hudson.test.JenkinsRule";

    private static boolean isCurrentInstance(Expression target) {
        String receiver = target instanceof J.Identifier identifier
                ? identifier.getSimpleName()
                : target instanceof J.FieldAccess qualified
                        ? qualified.getName().getSimpleName()
                        : null;
        return "this".equals(receiver) || "super".equals(receiver);
    }

    /**
     * Logger
     */
    private static final Logger LOG = LoggerFactory.getLogger(AnnotateWithJenkins.class);

    @Override
    public String getDisplayName() {
        return "Annotate classes with @WithJenkins";
    }

    @Override
    public String getDescription() {
        return "Detects classes using @Rule with JenkinsRule and annotates them with @WithJenkins.";
    }

    @Override
    public RuleScan getInitialValue(ExecutionContext ctx) {
        return new RuleScan();
    }

    /**
     * Detects classes that are using @Rule annotation with JenkinsRule.
     */
    @Override
    public TreeVisitor<?, ExecutionContext> getScanner(RuleScan acc) {
        return new RuleAnnotationScanner(acc);
    }

    /**
     * Annotate the classes with @WithJenkins if they were detected.
     */
    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor(RuleScan acc) {
        prepare(acc, true);
        return new WithJenkinsAnnotationVisitor(acc);
    }

    static void prepare(RuleScan acc, boolean warn) {
        if (acc.prepared) {
            return;
        }
        acc.prepared = true;
        Map<String, RuleUsage> usages = new HashMap<>(acc.rules);
        boolean changed;
        do {
            changed = false;
            for (var entry : acc.classes.entrySet()) {
                if (usages.containsKey(entry.getKey())) {
                    continue;
                }
                var parent = entry.getValue().getType().getSupertype();
                if (parent != null) {
                    RuleUsage inherited = usages.get(parent.getFullyQualifiedName());
                    if (inherited != null) {
                        usages.put(
                                entry.getKey(),
                                RuleUsage.scan(entry.getValue(), inherited.field(), inherited.methods()));
                        changed = true;
                    }
                }
            }
        } while (changed);
        Set<JavaType.Variable> unsafeFields = new HashSet<>(acc.otherInstanceFields);
        for (var entry : usages.entrySet()) {
            RuleUsage usage = entry.getValue();
            if (hasUnrewritableFieldUse(acc.classes.get(entry.getKey()), usage)
                    || usage.methods().stream()
                            .anyMatch(method -> acc.externalCalls.contains(method)
                                    || method.isConstructor()
                                    || method.hasFlags(Flag.Varargs)
                                    || !method.getDeclaredFormalTypeNames().isEmpty()
                                    || TypeUtils.findOverriddenMethod(method)
                                            .filter(parent -> !usage.methods().contains(parent))
                                            .isPresent()
                                    || hasSignatureCollision(method))) {
                unsafeFields.add(usage.field());
            }
        }
        // A source file and all classes sharing its rule must migrate together.
        do {
            changed = false;
            for (var entry : usages.entrySet()) {
                var file = acc.files.get(entry.getKey());
                var field = entry.getValue().field();
                if (unsafeFields.contains(field)) {
                    changed |= acc.skipped.add(file);
                } else if (acc.skipped.contains(file)) {
                    changed |= unsafeFields.add(field);
                }
            }
        } while (changed);
        acc.rules.entrySet().removeIf(entry -> {
            boolean unsafe = unsafeFields.contains(entry.getValue().field());
            if (unsafe && warn) {
                LOG.warn(
                        "Skipping @WithJenkins migration for {}: manual JUnit 5 migration required because Jupiter "
                                + "does not apply the remaining @Rule",
                        entry.getKey());
            }
            return unsafe;
        });
        acc.inheritedUsages.clear();
        usages.forEach((name, usage) -> {
            if (!acc.rules.containsKey(name) && !unsafeFields.contains(usage.field())) {
                acc.inheritedUsages.put(name, usage);
            }
        });
    }

    private static boolean hasSignatureCollision(JavaType.Method method) {
        List<JavaType> parameters = new ArrayList<>(method.getParameterTypes());
        parameters.add(JavaType.buildType(JENKINS_RULE));
        return method.getDeclaringType().getMethods().stream()
                .anyMatch(other -> other.getName().equals(method.getName())
                        && other.getParameterTypes().size() == parameters.size()
                        && java.util.stream.IntStream.range(0, parameters.size())
                                .allMatch(i -> TypeUtils.isOfType(
                                        parameters.get(i),
                                        other.getParameterTypes().get(i))));
    }

    private static boolean hasUnrewritableFieldUse(J.ClassDeclaration declaration, RuleUsage usage) {
        JavaType.Variable field = usage.field();
        Set<JavaType.Variable> references = new HashSet<>();
        var scanner = new JavaIsoVisitor<Set<JavaType.Variable>>() {
            @Override
            public J.Identifier visitIdentifier(J.Identifier identifier, Set<JavaType.Variable> found) {
                if (field.equals(identifier.getFieldType())) {
                    found.add(field);
                }
                return identifier;
            }

            @Override
            public J.MethodInvocation visitMethodInvocation(
                    J.MethodInvocation invocation, Set<JavaType.Variable> found) {
                if (usage.methods().contains(invocation.getMethodType())) {
                    found.add(field);
                }
                return super.visitMethodInvocation(invocation, found);
            }
        };
        for (var statement : declaration.getBody().getStatements()) {
            if (statement instanceof J.VariableDeclarations variables) {
                for (var variable : variables.getVariables()) {
                    if (variable.getInitializer() != null) {
                        scanner.visit(variable.getInitializer(), references);
                    }
                }
            } else if (!(statement instanceof J.MethodDeclaration)) {
                scanner.visit(statement, references);
            }
        }
        return references.contains(field);
    }

    public static class RuleScan {
        boolean prepared;
        final Set<Path> skipped = new HashSet<>();
        final Map<String, Path> files = new HashMap<>();
        private final Map<String, RuleUsage> rules = new HashMap<>();
        private final Map<String, J.ClassDeclaration> classes = new HashMap<>();
        private final Map<String, RuleUsage> inheritedUsages = new HashMap<>();
        private final Set<JavaType.Method> externalCalls = new HashSet<>();
        private final Set<JavaType.Variable> otherInstanceFields = new HashSet<>();

        private void recordUnsupportedCall(JavaType.Method method) {
            while (method != null && externalCalls.add(method)) {
                method = TypeUtils.findOverriddenMethod(method).orElse(null);
            }
        }
    }

    /** The rule field and the methods that need it, including callers of helper methods. */
    public record RuleUsage(JavaType.Variable field, Set<JavaType.Method> methods) {
        static RuleUsage scan(J.ClassDeclaration classDecl, JavaType.Variable field, Set<JavaType.Method> inherited) {
            Set<JavaType.Method> methods = new HashSet<>(inherited);
            Map<JavaType.Method, List<JavaType.Method>> callers = new HashMap<>();
            var scan = new JavaIsoVisitor<JavaType.Method>() {
                @Override
                public J.Identifier visitIdentifier(J.Identifier identifier, JavaType.Method caller) {
                    if (field.equals(identifier.getFieldType())) {
                        methods.add(caller);
                    }
                    return identifier;
                }

                @Override
                public J.MethodInvocation visitMethodInvocation(J.MethodInvocation call, JavaType.Method caller) {
                    JavaType.Method target = call.getMethodType();
                    if (target != null
                            && (target.getDeclaringType().equals(caller.getDeclaringType())
                                    || inherited.contains(target))) {
                        callers.computeIfAbsent(target, key -> new ArrayList<>())
                                .add(caller);
                    }
                    return super.visitMethodInvocation(call, caller);
                }
            };
            for (var statement : classDecl.getBody().getStatements()) {
                if (statement instanceof J.MethodDeclaration method
                        && method.getBody() != null
                        && method.getMethodType() != null) {
                    if (TypeUtils.findOverriddenMethod(method.getMethodType())
                            .filter(inherited::contains)
                            .isPresent()) {
                        methods.add(method.getMethodType());
                    }
                    scan.visit(method.getBody(), method.getMethodType());
                }
            }

            // A helper's callers also need the rule, regardless of declaration order.
            var pending = new ArrayDeque<>(methods);
            while (!pending.isEmpty()) {
                for (var caller : callers.getOrDefault(pending.remove(), List.of())) {
                    if (methods.add(caller)) {
                        pending.add(caller);
                    }
                }
            }
            return new RuleUsage(field, methods);
        }
    }

    public static class RuleAnnotationScanner extends JavaIsoVisitor<ExecutionContext> {
        private final RuleScan acc;

        public RuleAnnotationScanner(RuleScan acc) {
            this.acc = acc;
        }

        @Override
        public J.ClassDeclaration visitClassDeclaration(J.ClassDeclaration declaration, ExecutionContext ctx) {
            if (declaration.getType() != null) {
                acc.files.put(
                        declaration.getType().getFullyQualifiedName(),
                        getCursor()
                                .firstEnclosingOrThrow(J.CompilationUnit.class)
                                .getSourcePath());
                acc.classes.put(declaration.getType().getFullyQualifiedName(), declaration);
            }
            return super.visitClassDeclaration(declaration, ctx);
        }

        @Override
        public J.MethodInvocation visitMethodInvocation(J.MethodInvocation invocation, ExecutionContext ctx) {
            JavaType.Method target = invocation.getMethodType();
            J.ClassDeclaration caller = getCursor().firstEnclosing(J.ClassDeclaration.class);
            if (target != null
                    && caller != null
                    && caller.getType() != null
                    && (!TypeUtils.isAssignableTo(target.getDeclaringType(), caller.getType())
                            || (invocation.getSelect() != null && !isCurrentInstance(invocation.getSelect())))) {
                acc.recordUnsupportedCall(target);
            }
            return super.visitMethodInvocation(invocation, ctx);
        }

        @Override
        public J.MemberReference visitMemberReference(J.MemberReference reference, ExecutionContext ctx) {
            acc.recordUnsupportedCall(reference.getMethodType());
            return super.visitMemberReference(reference, ctx);
        }

        @Override
        public J.FieldAccess visitFieldAccess(J.FieldAccess access, ExecutionContext ctx) {
            JavaType.Variable field = access.getName().getFieldType();
            if (field != null
                    && TypeUtils.isOfClassType(field.getType(), JENKINS_RULE)
                    && !isCurrentInstance(access.getTarget())) {
                acc.otherInstanceFields.add(field);
            }
            return super.visitFieldAccess(access, ctx);
        }

        @Override
        public J.Annotation visitAnnotation(J.Annotation annotation, ExecutionContext ctx) {

            // Look for @Rule annotation and the field of type JenkinsRule
            if (annotation.getSimpleName().equals("Rule")) {
                // Check if the field annotated with @Rule is of type JenkinsRule
                J.VariableDeclarations variableDeclarations = getCursor().firstEnclosing(J.VariableDeclarations.class);
                if (variableDeclarations != null) {
                    var field = variableDeclarations.getVariables().getFirst().getVariableType();
                    if (field != null && TypeUtils.isOfClassType(field.getType(), JENKINS_RULE)) {
                        var initializer =
                                variableDeclarations.getVariables().getFirst().getInitializer();
                        if (!(initializer instanceof J.NewClass creation)
                                || creation.getBody() != null
                                || creation.getArguments().stream().anyMatch(arg -> !(arg instanceof J.Empty))) {
                            acc.otherInstanceFields.add(field);
                        }
                        J.ClassDeclaration classDecl = getCursor().firstEnclosing(J.ClassDeclaration.class);
                        if (classDecl != null && classDecl.getType() != null) {
                            String owner = classDecl.getType().getFullyQualifiedName();
                            acc.rules.put(owner, RuleUsage.scan(classDecl, field, Set.of()));
                            LOG.info(
                                    "Found @Rule JenkinsRule in class: {} with field name : {}",
                                    owner,
                                    field.getName());
                        }
                    }
                }
            }
            return super.visitAnnotation(annotation, ctx);
        }
    }

    public static class WithJenkinsAnnotationVisitor extends JavaIsoVisitor<ExecutionContext> {
        private final RuleScan acc;

        public WithJenkinsAnnotationVisitor(RuleScan acc) {
            this.acc = acc;
        }

        @Override
        public J.ClassDeclaration visitClassDeclaration(J.ClassDeclaration classDecl, ExecutionContext ctx) {

            assert classDecl.getType() != null;
            String fullyQualifiedClassName = classDecl.getType().getFullyQualifiedName();
            // if it's a class in accumulator then do these 3 things
            // 1- add @WithJenkins annotation
            // 2- remove @Rule JenkinsRule field
            // 3- pass the rule to methods that use it, directly or through helpers
            RuleUsage rule = acc.rules.get(fullyQualifiedClassName);
            if (rule != null) {
                if (classDecl.getLeadingAnnotations().stream()
                        .noneMatch(new AnnotationMatcher("@WithJenkins")::matches)) {

                    maybeAddImport("org.jvnet.hudson.test.junit.jupiter.WithJenkins");

                    ArrayList<J.Annotation> leading = new ArrayList<>(classDecl.getLeadingAnnotations());
                    leading.add(new J.Annotation(
                            UUID.randomUUID(),
                            Space.EMPTY,
                            Markers.EMPTY,
                            new J.Identifier(
                                    Tree.randomId(),
                                    Space.EMPTY,
                                    Markers.EMPTY,
                                    Collections.emptyList(),
                                    "WithJenkins\n",
                                    JavaType.buildType("org.jvnet.hudson.test.junit.jupiter.WithJenkins"),
                                    null),
                            null));
                    classDecl = classDecl.withLeadingAnnotations(leading);

                    LOG.info("Annotated class with @WithJenkins: {}", classDecl.getSimpleName());
                }
                // Remove the @Rule JenkinsRule field
                classDecl = classDecl.withBody(classDecl
                        .getBody()
                        .withStatements(classDecl.getBody().getStatements().stream()
                                .filter(statement -> {
                                    if (statement instanceof J.VariableDeclarations) {
                                        J.VariableDeclarations varDecl = (J.VariableDeclarations) statement;
                                        for (J.VariableDeclarations.NamedVariable var : varDecl.getVariables()) {
                                            if (var.getType() instanceof JavaType.FullyQualified type
                                                    && type.getFullyQualifiedName()
                                                            .equals(JENKINS_RULE)
                                                    && varDecl.getLeadingAnnotations().stream()
                                                            .anyMatch(ann -> ann.getSimpleName()
                                                                    .equals("Rule"))) {
                                                return false; // remove this field
                                            }
                                        }
                                    }
                                    return true;
                                })
                                .collect(Collectors.toList())));

                classDecl = addParamJenkinsRule(classDecl, rule, ctx);
            } else {
                RuleUsage inherited = acc.inheritedUsages.get(fullyQualifiedClassName);
                if (inherited != null) {
                    classDecl = addParamJenkinsRule(classDecl, inherited, ctx);
                }
            }
            return super.visitClassDeclaration(classDecl, ctx);
        }

        private String ruleParameterName(J.MethodDeclaration method, RuleUsage rule) {
            Set<String> names = new HashSet<>();
            new JavaIsoVisitor<Set<String>>() {
                @Override
                public J.Identifier visitIdentifier(J.Identifier identifier, Set<String> names) {
                    if (!rule.field().equals(identifier.getFieldType())) {
                        names.add(identifier.getSimpleName());
                    }
                    return identifier;
                }
            }.visit(method, names);
            String base = rule.field().getName();
            String candidate = base;
            for (int suffix = 1; names.contains(candidate); suffix++) {
                candidate = base + suffix;
            }
            return candidate;
        }

        private JavaVisitor<ExecutionContext> rewriteRuleReferences(RuleUsage rule, String jenkinsRuleFieldName) {
            return new JavaVisitor<ExecutionContext>() {
                @Override
                public J visitFieldAccess(J.FieldAccess access, ExecutionContext ctx) {
                    if (isCurrentInstance(access.getTarget())
                            && rule.field().equals(access.getName().getFieldType())) {
                        return access.getName()
                                .withSimpleName(jenkinsRuleFieldName)
                                .withPrefix(access.getPrefix())
                                .withFieldType(null);
                    }
                    return super.visitFieldAccess(access, ctx);
                }

                @Override
                public J visitIdentifier(J.Identifier identifier, ExecutionContext ctx) {
                    if (rule.field().equals(identifier.getFieldType())) {
                        return identifier.withSimpleName(jenkinsRuleFieldName).withFieldType(null);
                    }
                    return super.visitIdentifier(identifier, ctx);
                }

                @Override
                public J visitMethodInvocation(J.MethodInvocation call, ExecutionContext ctx) {
                    J.MethodInvocation invocation = (J.MethodInvocation) super.visitMethodInvocation(call, ctx);
                    if (!rule.methods().contains(invocation.getMethodType())) {
                        return invocation;
                    }
                    List<Expression> args = new ArrayList<>(invocation.getArguments());
                    args.removeIf(J.Empty.class::isInstance);
                    args.add(new J.Identifier(
                            Tree.randomId(),
                            args.isEmpty() ? Space.EMPTY : Space.SINGLE_SPACE,
                            Markers.EMPTY,
                            List.of(),
                            jenkinsRuleFieldName,
                            rule.field().getType(),
                            null));
                    return invocation.withArguments(args);
                }
            };
        }

        private J.ClassDeclaration addParamJenkinsRule(
                J.ClassDeclaration classDecl, RuleUsage rule, ExecutionContext ctx) {
            var methods = rule.methods();
            if (methods.isEmpty()) {
                return classDecl;
            }
            classDecl = classDecl.withBody(classDecl
                    .getBody()
                    .withStatements(classDecl.getBody().getStatements().stream()
                            .map(statement -> {
                                if (statement instanceof J.MethodDeclaration) {
                                    J.MethodDeclaration methodDecl = (J.MethodDeclaration) statement;
                                    if (methodDecl.getBody() != null && methods.contains(methodDecl.getMethodType())) {
                                        String jenkinsRuleFieldName = ruleParameterName(methodDecl, rule);
                                        var rewrite = rewriteRuleReferences(rule, jenkinsRuleFieldName);
                                        maybeAddImport(JENKINS_RULE);
                                        LOG.info(
                                                "JenkinsRule {} parameter added to: {}",
                                                jenkinsRuleFieldName,
                                                methodDecl.getSimpleName());
                                        J.MethodDeclaration finalMethodDecl = methodDecl;
                                        boolean emptyParams = finalMethodDecl.getParameters().stream()
                                                .anyMatch(param -> param instanceof J.Empty);
                                        java.util.List<org.openrewrite.java.tree.Statement> newParams =
                                                new java.util.ArrayList<>();
                                        if (!emptyParams) {
                                            newParams.addAll(finalMethodDecl.getParameters());
                                        }
                                        newParams.add(new J.VariableDeclarations(
                                                Tree.randomId(),
                                                emptyParams ? Space.EMPTY : Space.SINGLE_SPACE,
                                                Markers.EMPTY,
                                                Collections.emptyList(),
                                                Collections.emptyList(),
                                                new J.Identifier(
                                                        Tree.randomId(),
                                                        Space.EMPTY,
                                                        Markers.EMPTY,
                                                        Collections.emptyList(),
                                                        "JenkinsRule",
                                                        rule.field().getType(),
                                                        null),
                                                null,
                                                Collections.emptyList(),
                                                java.util.Collections.singletonList(new JRightPadded<>(
                                                        new J.VariableDeclarations.NamedVariable(
                                                                Tree.randomId(),
                                                                Space.SINGLE_SPACE,
                                                                Markers.EMPTY,
                                                                new J.Identifier(
                                                                        Tree.randomId(),
                                                                        Space.EMPTY,
                                                                        Markers.EMPTY,
                                                                        java.util.Collections.emptyList(),
                                                                        jenkinsRuleFieldName,
                                                                        rule.field()
                                                                                .getType(),
                                                                        null),
                                                                java.util.Collections.emptyList(),
                                                                null,
                                                                null),
                                                        Space.EMPTY,
                                                        Markers.EMPTY))));
                                        methodDecl = methodDecl
                                                .withParameters(newParams)
                                                .withBody((J.Block) rewrite.visit(methodDecl.getBody(), ctx));
                                    }

                                    return methodDecl;
                                }

                                return statement;
                            })
                            .collect(Collectors.toList())));
            return classDecl;
        }
    }
}
