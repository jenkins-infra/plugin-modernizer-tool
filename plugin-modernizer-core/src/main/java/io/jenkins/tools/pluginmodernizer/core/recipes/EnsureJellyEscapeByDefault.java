package io.jenkins.tools.pluginmodernizer.core.recipes;

import io.jenkins.tools.pluginmodernizer.core.visitors.JellyEscapeByDefaultVisitor;
import org.openrewrite.ExecutionContext;
import org.openrewrite.FindSourceFiles;
import org.openrewrite.Preconditions;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;

/**
 * Add {@code <?jelly escape-by-default='true'?>} to Jelly files that do not have it, after the XML declaration if
 * there is one.
 */
public class EnsureJellyEscapeByDefault extends Recipe {

    @Override
    public String getDisplayName() {
        return "Add `escape-by-default` to Jelly files";
    }

    @Override
    public String getDescription() {
        return "Add `<?jelly escape-by-default='true'?>` to Jelly files that do not have it, after the XML "
                + "declaration if there is one.";
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new FindSourceFiles("**/*.jelly"), new JellyEscapeByDefaultVisitor());
    }
}
