@import io.jenkins.tools.pluginmodernizer.core.model.Plugin
@import io.jenkins.tools.pluginmodernizer.core.model.Recipe
@param Plugin plugin
@param Recipe recipe
Hello `${plugin.getName()}` developers! :wave:

This is an automated pull request created by the [Jenkins Plugin Modernizer](https://github.com/jenkins-infra/plugin-modernizer-tool) tool. The tool has applied the following recipes to modernize the plugin:
<details aria-label="Recipe details for ${recipe.getDisplayName()}">
    <summary>${recipe.getDisplayName()}</summary>
    <p><em>${recipe.getName()}</em></p>
    <blockquote>${recipe.getDescription()}</blockquote>
</details>

@if(plugin.shouldDescribeRecipe("io.jenkins.tools.pluginmodernizer.core.recipes.EnsureJellyEscapeByDefault"))## Jelly views escape by default

The tool added `<?jelly escape-by-default='true'?>` to the Jelly files that did not have it. The test harness of this Jenkins baseline fails `InjectedTest` without it. With it, `${'$'}{...}` expressions in these views are HTML escaped. Please check any view that is meant to output raw HTML, and use `<j:out value="${'$'}{...}"/>` there.
@endif
