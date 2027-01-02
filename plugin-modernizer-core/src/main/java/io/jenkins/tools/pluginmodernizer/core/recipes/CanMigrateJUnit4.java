package io.jenkins.tools.pluginmodernizer.core.recipes;

import org.openrewrite.ExecutionContext;
import org.openrewrite.SourceFile;
import org.openrewrite.Tree;
import org.openrewrite.TreeVisitor;
import org.openrewrite.marker.SearchResult;

/** Precondition for the JUnit recipes that follow the JenkinsRule migration. */
public class CanMigrateJUnit4 extends AnnotateWithJenkins {
    @Override
    public String getDisplayName() {
        return "Find files eligible for JUnit 5 migration";
    }

    @Override
    public String getDescription() {
        return "Preserve tests requiring manual JenkinsRule migration and only enforce Jupiter imports after all rules can migrate.";
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor(RuleScan acc) {
        prepare(acc, false);
        return new TreeVisitor<Tree, ExecutionContext>() {
            @Override
            public Tree preVisit(Tree tree, ExecutionContext ctx) {
                stopAfterPreVisit();
                if (tree instanceof SourceFile file
                        && !acc.skipped.contains(file.getSourcePath())
                        && (tree instanceof org.openrewrite.java.tree.J.CompilationUnit || acc.skipped.isEmpty())) {
                    return SearchResult.found(tree);
                }
                return tree;
            }
        };
    }
}
