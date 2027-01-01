@import io.jenkins.tools.pluginmodernizer.core.model.Plugin
@import io.jenkins.tools.pluginmodernizer.core.model.Recipe
@import io.jenkins.tools.pluginmodernizer.core.utils.TemplateUtils
@param Plugin plugin
@param Recipe recipe
plugin-modernizer/${TemplateUtils.shortRecipeName(recipe.getName()).toLowerCase()}@if(plugin.isSharedRepository())-${plugin.getName()}@endif
