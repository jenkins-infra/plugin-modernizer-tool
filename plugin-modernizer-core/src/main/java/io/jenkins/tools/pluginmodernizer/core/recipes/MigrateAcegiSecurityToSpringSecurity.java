package io.jenkins.tools.pluginmodernizer.core.recipes;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.openrewrite.Cursor;
import org.openrewrite.ExecutionContext;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.java.ChangeMethodName;
import org.openrewrite.java.ChangePackage;
import org.openrewrite.java.ChangeType;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavaParser;
import org.openrewrite.java.JavaTemplate;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JContainer;
import org.openrewrite.java.tree.JLeftPadded;
import org.openrewrite.java.tree.JRightPadded;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.Space;
import org.openrewrite.java.tree.Statement;
import org.openrewrite.marker.Markers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class MigrateAcegiSecurityToSpringSecurity extends Recipe {
    /**
     * Logger
     */
    private static final Logger LOG = LoggerFactory.getLogger(MigrateAcegiSecurityToSpringSecurity.class);

    @Override
    public String getDisplayName() {
        return "Migrate Acegi Security to Spring Security";
    }

    @Override
    public String getDescription() {
        return "Migrate acegi security to spring security.";
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new JavaIsoVisitor<>() {
            @Override
            public J.CompilationUnit visitCompilationUnit(J.CompilationUnit cu, ExecutionContext ctx) {
                // Migrate Acegi packages that have Spring Security equivalents.
                // Do not rewrite org.acegisecurity.acls.*: Jenkins still ships ACL Sid types as Acegi
                // compatibility facades (JEP-227), and spring-security-acl packages do not exist on the CP.
                cu = (J.CompilationUnit)
                        new ChangePackage("org.acegisecurity", "org.springframework.security.core", false)
                                .getVisitor()
                                .visitNonNull(cu, ctx);
                cu = (J.CompilationUnit) new ChangePackage(
                                "org.acegisecurity.userdetails", "org.springframework.security.core.userdetails", true)
                        .getVisitor()
                        .visitNonNull(cu, ctx);
                cu = (J.CompilationUnit) new ChangePackage(
                                "org.acegisecurity.context", "org.springframework.security.core.context", true)
                        .getVisitor()
                        .visitNonNull(cu, ctx);
                cu = (J.CompilationUnit) new ChangePackage(
                                "org.acegisecurity.providers", "org.springframework.security.core.providers", true)
                        .getVisitor()
                        .visitNonNull(cu, ctx);

                List<J.Import> originalImports = cu.getImports();

                cu = (J.CompilationUnit) new ChangeType(
                                "org.springframework.security.core.GrantedAuthorityImpl",
                                "org.springframework.security.core.authority.SimpleGrantedAuthority",
                                null)
                        .getVisitor()
                        .visitNonNull(cu, ctx);

                if (!cu.getImports().equals(originalImports)) {
                    cu = addImportIfNotExists(
                            cu, "SimpleGrantedAuthority", "org.springframework.security.core.authority");
                }
                originalImports = cu.getImports();

                // Authentication classes
                cu = (J.CompilationUnit) new ChangeType(
                                "org.springframework.security.core.providers.AbstractAuthenticationToken",
                                "org.springframework.security.authentication.AbstractAuthenticationToken",
                                null)
                        .getVisitor()
                        .visitNonNull(cu, ctx);
                if (!cu.getImports().equals(originalImports)) {
                    cu = addImportIfNotExists(
                            cu, "AbstractAuthenticationToken", "org.springframework.security.authentication");

                    cu = addImportIfNotExists(cu, "List", "java.util");
                    cu = addImportIfNotExists(cu, "Collection", "java.util");
                }
                originalImports = cu.getImports();

                cu = (J.CompilationUnit) new ChangeType(
                                "org.springframework.security.core.AuthenticationManager",
                                " org.springframework.security.authentication.AuthenticationManager",
                                null)
                        .getVisitor()
                        .visitNonNull(cu, ctx);
                if (!cu.getImports().equals(originalImports)) {
                    cu = addImportIfNotExists(
                            cu, "AuthenticationManager", "org.springframework.security.authentication");
                }
                originalImports = cu.getImports();
                cu = (J.CompilationUnit) new ChangeType(
                                "org.springframework.security.core.BadCredentialsException",
                                "org.springframework.security.authentication.BadCredentialsException",
                                null)
                        .getVisitor()
                        .visitNonNull(cu, ctx);

                if (!cu.getImports().equals(originalImports)) {
                    cu = addImportIfNotExists(
                            cu, "BadCredentialsException", "org.springframework.security.authentication");
                }

                // add java.util.Collections where UserDetails is used
                for (J.Import anImport : cu.getImports()) {
                    String importName = anImport.getQualid().toString();
                    if (importName.equals("import org.acegisecurity.userdetails.UserDetails")
                            || importName.equals("org.springframework.security.core.userdetails.UserDetails")) {
                        cu = addImportIfNotExists(cu, "Collection", "java.util");
                    }
                }

                getCursor().putMessage("hasListImport", hasJavaUtilListImport(cu));
                return super.visitCompilationUnit(cu, ctx);
            }

            @Override
            public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                // migration of getAuthentication to getAuthentication2
                method = (J.MethodInvocation) new ChangeMethodName(
                                "jenkins.model.Jenkins getAuthentication()", "getAuthentication2", null, null)
                        .getVisitor()
                        .visitNonNull(method, ctx);

                // Migrate fireAuthenticated to fireAuthenticated2
                if (method.getSimpleName().equals("fireAuthenticated")) {
                    method = method.withName(method.getName().withSimpleName("fireAuthenticated2"));
                }

                // migrate loadUserByUsername to loadUserByUsername2
                MethodMatcher methodMatcher =
                        new MethodMatcher("hudson.security.SecurityRealm loadUserByUsername(java.lang.String)", true);
                if (methodMatcher.matches(method)) {
                    JavaType.Method type = method.getMethodType();

                    if (type != null) {
                        type = type.withName("loadUserByUsername2");
                    }

                    method = method.withName(method.getName()
                                    .withSimpleName("loadUserByUsername2")
                                    .withType(type))
                            .withMethodType(type);
                }
                return super.visitMethodInvocation(method, ctx);
            }

            @Override
            public J.MethodDeclaration visitMethodDeclaration(J.MethodDeclaration method, ExecutionContext ctx) {
                // migration of changing the getAuthorities() return type from GrantedAuthority[] to
                // Collection<GrantedAuthority>
                // Identify methods named `getAuthorities()`
                J.ClassDeclaration enclosingClass = getCursor().firstEnclosing(J.ClassDeclaration.class);
                if ("getAuthorities".equals(method.getSimpleName())
                        && hasNoParameters(method)
                        && method.getReturnTypeExpression() != null) {
                    JavaType returnType = method.getReturnTypeExpression().getType();

                    // Check if the return type is an array of `GrantedAuthority`
                    if (returnType instanceof JavaType.Array
                            && isGrantedAuthorityType(((JavaType.Array) returnType).getElemType())) {

                        boolean hasBody = method.getBody() != null
                                && !method.getBody().getStatements().isEmpty();
                        Set<String> grantedAuthorityFields =
                                hasBody ? collectGrantedAuthorityFields(enclosingClass) : Collections.emptySet();
                        if (hasBody
                                && !canMigrateGetAuthoritiesBody(
                                        method.getBody(), grantedAuthorityFields, getCursor(), ctx)) {
                            LOG.debug(
                                    "Skipping getAuthorities() migration in {} because not all return expressions can be safely converted",
                                    enclosingClass != null ? enclosingClass.getSimpleName() : "<unknown>");
                            return super.visitMethodDeclaration(method, ctx);
                        }

                        List<JRightPadded<Expression>> typeParameters = Collections.singletonList(new JRightPadded<>(
                                new J.Identifier(
                                        UUID.randomUUID(),
                                        Space.EMPTY,
                                        Markers.EMPTY,
                                        Collections.emptyList(),
                                        "GrantedAuthority",
                                        JavaType.buildType("org.springframework.security.core.GrantedAuthority"),
                                        null),
                                Space.EMPTY, // No trailing space
                                Markers.EMPTY));

                        JContainer<Expression> typeParametersContainer = JContainer.build(typeParameters);
                        // Change return type to `Collection<GrantedAuthority>`
                        method = method.withReturnTypeExpression(new J.ParameterizedType(
                                UUID.randomUUID(),
                                Space.EMPTY,
                                Markers.EMPTY,
                                new J.Identifier(
                                        UUID.randomUUID(),
                                        Space.SINGLE_SPACE,
                                        Markers.EMPTY,
                                        Collections.emptyList(),
                                        "Collection",
                                        JavaType.buildType("java.util.Collection"),
                                        null),
                                typeParametersContainer,
                                JavaType.buildType("java.util.Collection")));

                        // Safely migrate method body without discarding existing authorization logic
                        if (hasBody) {
                            boolean hasListImport =
                                    Boolean.TRUE.equals(getCursor().getNearestMessage("hasListImport"));
                            J.Block updatedBody = (J.Block)
                                    new JavaIsoVisitor<ExecutionContext>() {
                                        @Override
                                        public J.Lambda visitLambda(
                                                J.Lambda lambda, ExecutionContext executionContext) {
                                            return lambda;
                                        }

                                        @Override
                                        public J.ClassDeclaration visitClassDeclaration(
                                                J.ClassDeclaration classDecl, ExecutionContext executionContext) {
                                            return classDecl;
                                        }

                                        @Override
                                        public J.MethodDeclaration visitMethodDeclaration(
                                                J.MethodDeclaration nestedMethod, ExecutionContext executionContext) {
                                            return nestedMethod;
                                        }

                                        @Override
                                        public J.Return visitReturn(
                                                J.Return returnStatement, ExecutionContext executionContext) {
                                            Expression expr = returnStatement.getExpression();
                                            if (expr != null) {
                                                Expression converted = convertAuthorityReturnExpression(
                                                        expr, getCursor(), grantedAuthorityFields, hasListImport);
                                                if (converted != expr) {
                                                    return returnStatement.withExpression(converted);
                                                }
                                            }
                                            return returnStatement;
                                        }
                                    }.visitNonNull(method.getBody(), ctx, getCursor());
                            method = method.withBody(updatedBody);
                        }
                    }
                }

                // Migrate loadUserByUsername to loadUserByUsername2 method declaration if the class extends Security
                // Realm
                MethodMatcher methodMatcher =
                        new MethodMatcher("hudson.security.SecurityRealm loadUserByUsername(java.lang.String)", true);
                if (enclosingClass != null
                        && enclosingClass.getExtends() != null
                        && enclosingClass.getExtends().getType() != null
                        && enclosingClass.getExtends().getType().toString().equals("hudson.security.SecurityRealm")) {

                    // Check if the overriding method is named loadUserByUsername
                    if (methodMatcher.matches(method, enclosingClass)) {
                        JavaType.Method type = method.getMethodType();

                        // Check if the method type and its override are available
                        if (type == null || type.getOverride() == null) {
                            LOG.debug(
                                    "Skipping migration for method without override information (e.g., in anonymous class): {}",
                                    method.getSimpleName());
                            return super.visitMethodDeclaration(method, ctx);
                        }

                        if (!type.getOverride()
                                .toString()
                                .equals(
                                        "hudson.security.SecurityRealm{name=loadUserByUsername,return=org.acegisecurity.userdetails.UserDetails,parameters=[java.lang.String]}")) {
                            LOG.info(
                                    "Don't migrate this one to loadUserByUsername2 as it doesn't override the method of SecurityRealm, instead overrides of: {}",
                                    type.getOverride().toString());
                            return super.visitMethodDeclaration(method, ctx);
                        }
                        type = type.withName("loadUserByUsername2");
                        method = method.withName(method.getName()
                                        .withSimpleName("loadUserByUsername2")
                                        .withType(type))
                                .withMethodType(type);
                    }
                }

                // add super(null) call to the constructor of the class that extends AbstractAuthenticationToken
                if (enclosingClass != null
                        && enclosingClass.getExtends() != null
                        && enclosingClass.getExtends().getType() != null
                        && enclosingClass
                                .getExtends()
                                .getType()
                                .toString()
                                .equals("org.springframework.security.authentication.AbstractAuthenticationToken")) {
                    if (method.isConstructor()) {
                        if (method.getBody() != null) {
                            J.Block body = method.getBody();

                            // Avoid duplicate insertions
                            if (body.getStatements().isEmpty()
                                    || !(body.getStatements().get(0) instanceof J.MethodInvocation
                                            && body.getStatements()
                                                    .get(0)
                                                    .printTrimmed()
                                                    .contains("super("))) {
                                method = addSuperCallTemplate.apply(
                                        updateCursor(method),
                                        body.getCoordinates().firstStatement());
                            }
                        }
                    }
                }

                return super.visitMethodDeclaration(method, ctx);
            }

            private final JavaTemplate addSuperCallTemplate = JavaTemplate.builder("super(null);")
                    .contextSensitive()
                    .javaParser(JavaParser.fromJavaVersion()
                            .addClasspathEntry(
                                    Path.of("target/openrewrite-jars").resolve("jenkins-core-2.497.jar")))
                    .build();

            private static boolean hasNoParameters(J.MethodDeclaration method) {
                List<Statement> params = method.getParameters();
                return params.isEmpty() || (params.size() == 1 && params.get(0) instanceof J.Empty);
            }

            private static boolean hasJavaUtilListImport(J.CompilationUnit cu) {
                return cu.getImports().stream().anyMatch(imp -> {
                    if (imp.isStatic()) {
                        return false;
                    }
                    String name = imp.getQualid().printTrimmed().trim();
                    return "java.util.List".equals(name) || "java.util.*".equals(name);
                });
            }

            private boolean isGrantedAuthorityListType(JavaType type) {
                if (!(type instanceof JavaType.Parameterized parameterized)) {
                    return false;
                }
                if (parameterized.getType() == null
                        || parameterized.getTypeParameters().isEmpty()) {
                    return false;
                }
                String rawType = parameterized.getType().toString();
                String elementType = parameterized.getTypeParameters().get(0).toString();
                return ("java.util.List".equals(rawType) || "java.util.Collection".equals(rawType))
                        && ("org.springframework.security.core.GrantedAuthority".equals(elementType)
                                || "org.acegisecurity.GrantedAuthority".equals(elementType));
            }

            private static boolean isEmptyArrayInitializer(List<Expression> initializer) {
                return initializer != null && initializer.stream().allMatch(J.Empty.class::isInstance);
            }

            private static boolean isGrantedAuthorityType(JavaType type) {
                if (type == null) {
                    return false;
                }
                String name = type.toString();
                return "org.springframework.security.core.GrantedAuthority".equals(name)
                        || "org.acegisecurity.GrantedAuthority".equals(name);
            }

            private static boolean isEmptyGrantedAuthorityArrayArg(Expression arg) {
                if (!(arg instanceof J.NewArray newArray)) {
                    return false;
                }
                if (!(newArray.getType() instanceof JavaType.Array arrayType)
                        || !isGrantedAuthorityType(arrayType.getElemType())) {
                    return false;
                }
                boolean emptyInitializer = isEmptyArrayInitializer(newArray.getInitializer());
                boolean zeroDimension = !newArray.getDimensions().isEmpty()
                        && newArray.getDimensions().get(0).toString().contains("[0]");
                return emptyInitializer || zeroDimension;
            }

            private Set<String> collectGrantedAuthorityFields(J.ClassDeclaration enclosingClass) {
                Set<String> grantedAuthorityFields = new HashSet<>();
                if (enclosingClass != null) {
                    for (J.VariableDeclarations field : enclosingClass.getBody().getStatements().stream()
                            .filter(J.VariableDeclarations.class::isInstance)
                            .map(J.VariableDeclarations.class::cast)
                            .toList()) {
                        if (isGrantedAuthorityListType(
                                field.getTypeExpression() != null
                                        ? field.getTypeExpression().getType()
                                        : null)) {
                            for (J.VariableDeclarations.NamedVariable var : field.getVariables()) {
                                grantedAuthorityFields.add(var.getSimpleName());
                            }
                        }
                    }
                }
                return grantedAuthorityFields;
            }

            private boolean canMigrateGetAuthoritiesBody(
                    J.Block body, Set<String> grantedAuthorityFields, Cursor parentCursor, ExecutionContext ctx) {
                boolean[] allConvertible = {true};
                new JavaIsoVisitor<ExecutionContext>() {
                    @Override
                    public J.Lambda visitLambda(J.Lambda lambda, ExecutionContext executionContext) {
                        return lambda;
                    }

                    @Override
                    public J.ClassDeclaration visitClassDeclaration(
                            J.ClassDeclaration classDecl, ExecutionContext executionContext) {
                        return classDecl;
                    }

                    @Override
                    public J.MethodDeclaration visitMethodDeclaration(
                            J.MethodDeclaration nestedMethod, ExecutionContext executionContext) {
                        return nestedMethod;
                    }

                    @Override
                    public J.Return visitReturn(J.Return returnStatement, ExecutionContext executionContext) {
                        if (!allConvertible[0]) {
                            return returnStatement;
                        }
                        Expression expr = returnStatement.getExpression();
                        if (expr == null || !canConvertAuthorityReturnExpression(expr, grantedAuthorityFields)) {
                            allConvertible[0] = false;
                        }
                        return returnStatement;
                    }
                }.visit(body, ctx, parentCursor);
                return allConvertible[0];
            }

            private boolean canConvertAuthorityReturnExpression(Expression expr, Set<String> grantedAuthorityFields) {
                if (expr instanceof J.Literal literal && literal.getType() == JavaType.Primitive.Null) {
                    return true;
                }
                if (expr instanceof J.Ternary ternary) {
                    return canConvertAuthorityReturnExpression(ternary.getTruePart(), grantedAuthorityFields)
                            && canConvertAuthorityReturnExpression(ternary.getFalsePart(), grantedAuthorityFields);
                }
                if (isConvertibleToArrayCall(expr, grantedAuthorityFields)) {
                    return true;
                }
                return isConvertibleNewGrantedAuthorityArray(expr);
            }

            private boolean isConvertibleToArrayCall(Expression expr, Set<String> grantedAuthorityFields) {
                return expr instanceof J.MethodInvocation mi
                        && "toArray".equals(mi.getSimpleName())
                        && mi.getSelect() != null
                        && mi.getArguments().size() == 1
                        && isEmptyGrantedAuthorityArrayArg(mi.getArguments().get(0))
                        && isAuthorityCollectionSelect(mi.getSelect(), grantedAuthorityFields);
            }

            private static boolean isConvertibleNewGrantedAuthorityArray(Expression expr) {
                if (!(expr instanceof J.NewArray newArray)
                        || !(newArray.getType() instanceof JavaType.Array arrayType)
                        || !isGrantedAuthorityType(arrayType.getElemType())) {
                    return false;
                }
                if (newArray.getInitializer() != null && !isEmptyArrayInitializer(newArray.getInitializer())) {
                    return true;
                }
                boolean emptyInitializer = isEmptyArrayInitializer(newArray.getInitializer());
                boolean zeroDimension = !newArray.getDimensions().isEmpty()
                        && newArray.getDimensions().get(0).toString().contains("[0]");
                return emptyInitializer || zeroDimension;
            }

            private Expression convertAuthorityReturnExpression(
                    Expression expr, Cursor parentCursor, Set<String> grantedAuthorityFields, boolean hasListImport) {
                if (expr instanceof J.Ternary ternary) {
                    Cursor ternaryCursor = new Cursor(parentCursor, ternary);
                    Expression truePart = convertAuthorityReturnExpression(
                            ternary.getTruePart(), ternaryCursor, grantedAuthorityFields, hasListImport);
                    Expression falsePart = convertAuthorityReturnExpression(
                            ternary.getFalsePart(), ternaryCursor, grantedAuthorityFields, hasListImport);
                    if (truePart != ternary.getTruePart() || falsePart != ternary.getFalsePart()) {
                        return ternary.withTruePart(truePart).withFalsePart(falsePart);
                    }
                    return ternary;
                }
                if (isConvertibleToArrayCall(expr, grantedAuthorityFields)) {
                    J.MethodInvocation mi = (J.MethodInvocation) expr;
                    return mi.getSelect().withPrefix(mi.getPrefix());
                }
                if (isConvertibleNewGrantedAuthorityArray(expr)) {
                    J.NewArray newArray = (J.NewArray) expr;
                    Cursor arrayCursor = new Cursor(parentCursor, newArray);
                    if (newArray.getInitializer() != null && !isEmptyArrayInitializer(newArray.getInitializer())) {
                        List<Expression> init = newArray.getInitializer();
                        String placeholders = String.join(", ", Collections.nCopies(init.size(), "#{any()}"));
                        JavaTemplate asListTemplate = JavaTemplate.builder(
                                        "java.util.Arrays.asList(" + placeholders + ")")
                                .contextSensitive()
                                .build();
                        Expression result = asListTemplate.apply(
                                arrayCursor, newArray.getCoordinates().replace(), init.toArray(Object[]::new));
                        return result.withPrefix(newArray.getPrefix());
                    }
                    boolean emptyInitializer = isEmptyArrayInitializer(newArray.getInitializer());
                    boolean zeroDimension = !newArray.getDimensions().isEmpty()
                            && newArray.getDimensions().get(0).toString().contains("[0]");
                    if (emptyInitializer || zeroDimension) {
                        LOG.info("Found empty GrantedAuthority array in getAuthorities method");
                        JavaTemplate emptyListTemplate = hasListImport
                                ? JavaTemplate.builder("List.of()")
                                        .imports("java.util.List")
                                        .contextSensitive()
                                        .build()
                                : JavaTemplate.builder("java.util.List.of()")
                                        .contextSensitive()
                                        .build();
                        Expression result = emptyListTemplate.apply(
                                arrayCursor, newArray.getCoordinates().replace());
                        return result.withPrefix(newArray.getPrefix());
                    }
                }
                return expr;
            }

            private boolean isAuthorityCollectionSelect(Expression select, Set<String> grantedAuthorityFields) {
                if (select.getType() != null) {
                    return isGrantedAuthorityListType(select.getType());
                }
                if (select instanceof J.Identifier ident) {
                    return grantedAuthorityFields.contains(ident.getSimpleName());
                }
                if (select instanceof J.FieldAccess fa
                        && fa.getTarget() instanceof J.Identifier target
                        && "this".equals(target.getSimpleName())) {
                    return grantedAuthorityFields.contains(fa.getSimpleName());
                }
                return false;
            }

            private J.CompilationUnit addImportIfNotExists(J.CompilationUnit cu, String className, String packageName) {
                boolean importExists = cu.getImports().stream().anyMatch(anImport -> (packageName + "." + className)
                        .equals(anImport.getQualid().toString()));
                if (!importExists) {
                    J.Identifier identifier = new J.Identifier(
                            UUID.randomUUID(),
                            Space.EMPTY,
                            Markers.EMPTY,
                            Collections.emptyList(),
                            className,
                            null,
                            null);

                    J.Identifier packageIdentifier = new J.Identifier(
                            UUID.randomUUID(),
                            Space.SINGLE_SPACE,
                            Markers.EMPTY,
                            Collections.emptyList(),
                            packageName,
                            null,
                            null);

                    J.FieldAccess fieldAccess = new J.FieldAccess(
                            UUID.randomUUID(),
                            Space.EMPTY,
                            Markers.EMPTY,
                            packageIdentifier,
                            JLeftPadded.build(identifier),
                            null);

                    J.Import newImport = new J.Import(
                            UUID.randomUUID(),
                            Space.format("\n"), // Ensure the import appears on a new line
                            Markers.EMPTY,
                            JLeftPadded.build(false), // static: false
                            fieldAccess,
                            null);

                    List<J.Import> modifiedImports = new ArrayList<>(cu.getImports());
                    modifiedImports.add(newImport);

                    return cu.withImports(modifiedImports);
                }

                return cu;
            }
        };
    }
}
