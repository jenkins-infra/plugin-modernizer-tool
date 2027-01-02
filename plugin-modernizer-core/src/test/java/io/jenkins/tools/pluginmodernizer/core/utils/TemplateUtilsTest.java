package io.jenkins.tools.pluginmodernizer.core.utils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

import io.jenkins.tools.pluginmodernizer.core.extractor.PluginMetadata;
import io.jenkins.tools.pluginmodernizer.core.model.JDK;
import io.jenkins.tools.pluginmodernizer.core.model.Plugin;
import io.jenkins.tools.pluginmodernizer.core.model.Recipe;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

@Execution(ExecutionMode.CONCURRENT)
public class TemplateUtilsTest {

    @Test
    void shortRecipeNameOnlyRemovesTheLiteralLeadingPackage() {
        assertEquals("Example", TemplateUtils.shortRecipeName("io.jenkins.tools.pluginmodernizer.Example"));
        assertEquals(
                "ioXjenkinsXtoolsXpluginmodernizer.Example",
                TemplateUtils.shortRecipeName("ioXjenkinsXtoolsXpluginmodernizer.Example"));
        assertEquals(
                "other.io.jenkins.tools.pluginmodernizer.Example",
                TemplateUtils.shortRecipeName("other.io.jenkins.tools.pluginmodernizer.Example"));
    }

    @Test
    public void testDefaultPrTitle() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("io.jenkins.tools.pluginmodernizer.FakeRecipe").when(recipe).getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertEquals("Applied recipe FakeRecipe", result);
    }

    @Test
    public void testDefaultCommit() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("io.jenkins.tools.pluginmodernizer.FakeRecipe").when(recipe).getName();

        // Test
        String result = TemplateUtils.renderCommitMessage(plugin, recipe);

        // Assert
        assertEquals("Applied recipe FakeRecipe", result);
    }

    @Test
    public void testDefaultBranchName() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("io.jenkins.tools.pluginmodernizer.FakeRecipe").when(recipe).getName();

        // Test
        String result = TemplateUtils.renderBranchName(plugin, recipe);

        // Assert
        assertEquals("plugin-modernizer/fakerecipe", result);
    }

    @Test
    public void testBranchNameForPluginOfSharedRepository() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(true).when(plugin).isSharedRepository();
        doReturn("pipeline-model-api").when(plugin).getName();
        doReturn("io.jenkins.tools.pluginmodernizer.FakeRecipe").when(recipe).getName();

        // Test
        String result = TemplateUtils.renderBranchName(plugin, recipe);

        // Assert
        assertEquals("plugin-modernizer/fakerecipe-pipeline-model-api", result);
    }

    @Test
    public void testFriendlyPrTitleUpgradeBomVersion() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("3208.vb_21177d4b_cd9").when(metadata).getBomVersion();
        doReturn("io.jenkins.tools.pluginmodernizer.UpgradeBomVersion")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertEquals("Bump bom to 3208.vb_21177d4b_cd9", result);
    }

    @Test
    public void testFriendlyCommitUpgradeBomVersion() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("3208.vb_21177d4b_cd9").when(metadata).getBomVersion();
        doReturn("io.jenkins.tools.pluginmodernizer.UpgradeBomVersion")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderCommitMessage(plugin, recipe);

        // Assert
        assertEquals("Bump bom to 3208.vb_21177d4b_cd9", result);
    }

    @Test
    public void testFriendlyPrBodyUpgradeBomVersion() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("3208.vb_21177d4b_cd9").when(metadata).getBomVersion();
        doReturn("io.jenkins.tools.pluginmodernizer.UpgradeBomVersion")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestBody(plugin, recipe);

        // Assert
        assertTrue(result.contains("Why is this important?"), "Missing 'Why is this important?' section");
    }

    @Test
    public void testFriendlyPrTitleUpgradeParentVersion() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("4.88").when(metadata).getParentVersion();
        doReturn("io.jenkins.tools.pluginmodernizer.UpgradeParentVersion")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertEquals("Bump parent pom to 4.88", result);
    }

    @Test
    public void testFriendlyPrBodyUpgradeParentVersion() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("4.88").when(metadata).getParentVersion();
        doReturn("io.jenkins.tools.pluginmodernizer.UpgradeParentVersion")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestBody(plugin, recipe);

        // Assert
        assertTrue(result.contains("Why is this important?"), "Missing 'Why is this important?' section");
        assertTrue(
                result.contains("https://www.jenkins.io/doc/developer/tutorial-improve/update-parent-pom/"),
                "Missing or invalid link");
    }

    @Test
    public void testFriendlyPrTitleUpdateScmUrl() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("2.452.4").when(metadata).getJenkinsVersion();
        doReturn("io.jenkins.tools.pluginmodernizer.UpdateScmUrl").when(recipe).getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertEquals("Updates SCM URLs in POM files from git:// to https:// protocol", result);
    }

    @Test
    public void testFriendlyPrBodyUpdateScmUrl() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("2.452.4").when(metadata).getJenkinsVersion();
        doReturn("io.jenkins.tools.pluginmodernizer.UpdateScmUrl").when(recipe).getName();

        // Test
        String result = TemplateUtils.renderPullRequestBody(plugin, recipe);

        // Assert
        assertTrue(result.contains("Why is this important?"), "Missing 'Why is this important?' section");
        assertTrue(
                result.contains("https://www.jenkins.io/doc/developer/tutorial-improve/update-scm-url/"),
                "Missing or invalid link");
    }

    @Test
    public void testFriendlyPrTitleUpgradeToRecommendCoreVersion() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("2.452.4").when(metadata).getJenkinsVersion();
        doReturn("io.jenkins.tools.pluginmodernizer.UpgradeToRecommendCoreVersion")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertEquals("chore(pom): Use recommended core version 2.452.4", result);
    }

    @Test
    public void testFriendlyPrTitleUpgradeToLatestJava11CoreVersion() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("2.462.3").when(metadata).getJenkinsVersion();
        doReturn("io.jenkins.tools.pluginmodernizer.UpgradeToLatestJava11CoreVersion")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertEquals("feat: upgrade to Jenkins LTS Core 2.462.3 for Java 11 support", result);
    }

    @Test
    public void testFriendlyPrTitleUpgradeToLatestJava8CoreVersion() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("2.346.3").when(metadata).getJenkinsVersion();
        doReturn("io.jenkins.tools.pluginmodernizer.UpgradeToLatestJava8CoreVersion")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertEquals("Require 2.346.3", result);
    }

    @Test
    public void testFriendlyPrTitleUpgradeNextMajorParentVersion() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("2.492.3").when(metadata).getJenkinsVersion();
        doReturn("io.jenkins.tools.pluginmodernizer.UpgradeNextMajorParentVersion")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertEquals("feat(java): Require Jenkins core 2.492.3 and Java 17", result);
    }

    @Test
    public void testFriendlyPrTitleBaseLineToJenkinsMinimumRequiredJava21Version() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("2.555.1").when(metadata).getJenkinsVersion();
        doReturn("io.jenkins.tools.pluginmodernizer.BaseLineToJenkinsMinimumRequiredJava21Version")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertEquals("feat(java): Require Jenkins core 2.555.1 and Java 21", result);
    }

    @Test
    public void testFriendlyPrTitleMigrateToJenkinsBaseLineProperty() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("2.479.3").when(metadata).getJenkinsVersion();
        doReturn("io.jenkins.tools.pluginmodernizer.MigrateToJenkinsBaseLineProperty")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertEquals(
                "Update pom.xml to match archetype and use `jenkins.baseline` property to keep bom in sync", result);
    }

    @Test
    public void testFriendlyPrBodyMigrateToJenkinsBaseLineProperty() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("2.479.3").when(metadata).getJenkinsVersion();
        doReturn("io.jenkins.tools.pluginmodernizer.MigrateToJenkinsBaseLineProperty")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestBody(plugin, recipe);

        // Just ensure it's using some key overall text
        assertTrue(result.contains("Why is this important?"), "Missing 'Why is this important?' section");
        assertTrue(result.contains("https://github.com/jenkinsci/archetypes/pull/737"), "Missing or invalid link");
    }

    @Test
    public void testFriendlyPrTitleSetupDependabot() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("io.jenkins.tools.pluginmodernizer.SetupDependabot")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertEquals("chore(dependencies): Automate dependency updates with Dependabot", result);
    }

    @Test
    public void testFriendlyPrTitleSetupRenovate() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("io.jenkins.tools.pluginmodernizer.SetupRenovate").when(recipe).getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertEquals("chore(dependencies): Automate dependency updates with Renovate", result);
    }

    @Test
    public void testFriendlyPrTitleSwitchToRenovate() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("io.jenkins.tools.pluginmodernizer.SwitchToRenovate")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertEquals("chore(dependencies): Switch to Renovate for automated dependency updates", result);
    }

    @Test
    public void testFriendlyPrTitleAutoMergeWorkflows() {
        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("io.jenkins.tools.pluginmodernizer.AutoMergeWorkflows")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertEquals(
                "chore(workflows): Setup auto-merge workflows for safe dependencies updates and BOM updates.", result);
    }

    @Test
    public void testFriendlyPrTitleSetupJenkinsfile() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("io.jenkins.tools.pluginmodernizer.SetupJenkinsfile")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertEquals("Add Jenkinsfile to build plugin on the Jenkins Infrastructure", result);
    }

    @Test
    public void testFriendlyPrTitleJsoupPlugin() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("io.jenkins.tools.pluginmodernizer.UseJsoupApiPlugin")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertEquals("chore(dependencies): Use jsoup API plugin instead of direct dependency", result);
    }

    @Test
    public void testFriendlyPrBodySetupJenkinsfileWithRecentJdk() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn(Set.of(JDK.JAVA_17, JDK.JAVA_21)).when(metadata).getJdks();
        doReturn("io.jenkins.tools.pluginmodernizer.SetupJenkinsfile")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestBody(plugin, recipe);
        System.out.println(result);
        assertTrue(result.contains("using Java 17 and 21"), "JDK message is missing");

        // Assert contains the JDK 21 specific message
        assertTrue(
                result.contains(
                        "Your plugin is already building with Java 17 and 21. We will continue to support these versions."),
                "Message about JDK 21 support is missing");
    }

    @Test
    public void testFriendlyPrBodySetupJenkinsfileWithOldJdk() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn(Set.of(JDK.JAVA_8)).when(metadata).getJdks();
        doReturn("io.jenkins.tools.pluginmodernizer.SetupJenkinsfile")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestBody(plugin, recipe);

        assertTrue(result.contains("using Java 8"), "JDK message is missing");

        // Assert contains the JDK 8/11 specific message
        assertTrue(
                result.contains("There will come a time when we no longer support plugins built with JDK 8 or 11."),
                "Message about JDK 8/11 support is missing");
    }

    @Test
    public void testFriendlyPrTitleRemoveReleaseDrafter() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("io.jenkins.tools.pluginmodernizer.RemoveReleaseDrafter")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertEquals("Remove release drafter due to enabled cd", result);
    }

    @Test
    public void testFriendlyPrBodyRemoveReleaseDrafter() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("io.jenkins.tools.pluginmodernizer.RemoveReleaseDrafter")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestBody(plugin, recipe);

        // Assert
        assertTrue(result.contains("Why is this important?"), "Missing 'Why is this important?' section");
        assertTrue(
                result.contains(
                        "https://www.jenkins.io/doc/developer/publishing/releasing-cd/#configure-release-drafter"),
                "Missing or invalid link");
    }

    @Test
    public void testFriendlyPrBodyAutoMergeWorkflows() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("io.jenkins.tools.pluginmodernizer.AutoMergeWorkflows")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestBody(plugin, recipe);

        // Assert
        assertTrue(result.contains("Why is this important?"), "Missing 'Why is this important?' section");
        assertTrue(
                result.contains("https://github.com/jenkinsci/archetypes/tree/master/common-files/.github/workflows"),
                "Missing or invalid link");
    }

    @Test
    public void testFriendlyPrBodyStrictBundledArtifact() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("io.jenkins.tools.pluginmodernizer.StrictBundledArtifacts")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestBody(plugin, recipe);

        // Assert
        assertTrue(result.contains("Why is this important?"), "Missing 'Why is this important?' section");
        assertTrue(result.contains("hpi.bundledArtifacts"), "Missing property name");
    }

    @Test
    public void testFriendlyPrTitleStrictBunldedArtifacts() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("io.jenkins.tools.pluginmodernizer.StrictBundledArtifacts")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertEquals("Strict bundled artifacts", result);
    }

    @Test
    public void testFriendlyPrBodyBanJavaxServletClasses() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("io.jenkins.tools.pluginmodernizer.BanJavaxServletClasses")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestBody(plugin, recipe);

        // Assert
        assertTrue(result.contains("Why is this important?"), "Missing 'Why is this important?' section");
        assertTrue(result.contains("ban-deprecated-stapler.skip"), "Missing property name");
    }

    @Test
    public void testFriendlyPrBodyBaseLineToJenkinsMinimumRequiredJava21Version() {

        // Mocks
        Plugin plugin = Plugin.build("example");
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        plugin.setMetadata(metadata);
        doReturn("io.jenkins.tools.pluginmodernizer.BaseLineToJenkinsMinimumRequiredJava21Version")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestBody(plugin, recipe);

        // Assert
        assertTrue(result.contains("supporting Java 21 features and APIs"));
    }

    @Test
    public void testFriendlyPrTitleBanJavaxServletClasses() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("io.jenkins.tools.pluginmodernizer.BanJavaxServletClasses")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertEquals("Ban deprecated javax.servlet classes", result);
    }

    @Test
    public void testFriendlyPrBodyBanObsoleteDependencyOverrides() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("io.jenkins.tools.pluginmodernizer.BanObsoleteDependencyOverrides")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestBody(plugin, recipe);

        // Assert
        assertTrue(result.contains("Why is this important?"), "Missing 'Why is this important?' section");
        assertTrue(result.contains("banObsoleteDependencyOverrides.skip"), "Missing property name");
        assertTrue(result.contains("https://github.com/jenkinsci/plugin-pom/pull/1381"), "Missing or invalid link");
    }

    @Test
    public void testFriendlyPrTitleBanObsoleteDependencyOverrides() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("io.jenkins.tools.pluginmodernizer.BanObsoleteDependencyOverrides")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertEquals("Fail the build if there are obsolete dependency management overrides", result);
    }

    @Test
    public void testFriendlyPrTitleEnsureRelativePath() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("io.jenkins.tools.pluginmodernizer.EnsureRelativePath")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertEquals("Disable local resolution of parent pom", result);
    }

    @Test
    public void testFriendlyPrTitleSetupGitIgnore() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("io.jenkins.tools.pluginmodernizer.SetupGitIgnore")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertEquals("Setup .gitignore file", result);
    }

    @Test
    public void testPrTitleForMergeGitIgnoreRecipe() {
        // Mocks
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        Recipe recipe = mock(Recipe.class);

        doReturn(metadata).when(plugin).getMetadata();
        doReturn("io.jenkins.tools.pluginmodernizer.MergeGitIgnoreRecipe")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertEquals("Merges .gitignore entries from archetype with existing .gitignore file", result);
    }

    @Test
    public void testFriendlyPrTitleRemoveDevelopersTag() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        Recipe recipe = mock(Recipe.class);

        doReturn("io.jenkins.tools.pluginmodernizer.RemoveDevelopersTag")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertEquals("chore: Remove `developers` tag from pom.xml", result);
    }

    @Test
    public void testFriendlyPrBodyRemoveDevelopersTag() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        Recipe recipe = mock(Recipe.class);

        doReturn("io.jenkins.tools.pluginmodernizer.RemoveDevelopersTag")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestBody(plugin, recipe);

        // Just ensure it's using some key overall text
        assertTrue(
                result.contains("Removing `developers` Tag from `pom.xml`"),
                "Missing 'Removing `developers` Tag from `pom.xml`' section");
        assertTrue(
                result.contains("Removing `developers` Tag from `pom.xml"),
                "Missing 'Removing `developers` Tag' section");
    }

    @Test
    public void testFriendlyPrBodyJsoupPlugin() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        Recipe recipe = mock(Recipe.class);

        doReturn("io.jenkins.tools.pluginmodernizer.UseJsoupApiPlugin")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestBody(plugin, recipe);

        // Just ensure it's using some key overall text
        assertTrue(result.contains("Why is this important?"), "Missing 'Why is this important?' section");
        assertTrue(result.contains("org.jsoup:jsoup"), "Missing org.jsoup:jsoup dependency section");
    }

    @Test
    public void testFriendlyPrTitleMigrateToJUnit5() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        Recipe recipe = mock(Recipe.class);

        doReturn("io.jenkins.tools.pluginmodernizer.MigrateToJUnit5")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertEquals("refactor(tests): Migrate tests to JUnit 5", result);
    }

    @Test
    public void testFriendlyPrBodyMigrateToJUnit5() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        Recipe recipe = mock(Recipe.class);

        doReturn("io.jenkins.tools.pluginmodernizer.MigrateToJUnit5")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestBody(plugin, recipe);

        // Just ensure it's using some key overall text
        assertTrue(result.contains("#### JUnit 5 migration"));
    }

    @Test
    public void testFriendlyPrTitleReplaceIOException2WithIOException() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        Recipe recipe = mock(Recipe.class);

        doReturn("io.jenkins.tools.pluginmodernizer.ReplaceIOException2WithIOException")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertEquals("Remove usage of deprecated IOException2", result);
    }

    @Test
    public void testFriendlyPrBodyReplaceIOException2WithIOException() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        Recipe recipe = mock(Recipe.class);

        doReturn("io.jenkins.tools.pluginmodernizer.ReplaceIOException2WithIOException")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestBody(plugin, recipe);

        // Just ensure it's using some key overall text
        assertTrue(
                result.contains("Remove usage of deprecated IOException2"),
                "Remove usage of deprecated IOException2 section");
    }

    @Test
    public void testFriendlyPrTitleMigrateToJava25() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        Recipe recipe = mock(Recipe.class);

        doReturn("io.jenkins.tools.pluginmodernizer.MigrateToJava25")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertEquals("Migrate plugins to Java 25 LTS", result);
    }

    @Test
    public void testFriendlyPrBodyMigrateToJava25() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        Recipe recipe = mock(Recipe.class);

        doReturn("io.jenkins.tools.pluginmodernizer.MigrateToJava25")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestBody(plugin, recipe);

        // Just ensure it's using some key overall text
        assertTrue(result.contains("## Java 25 migration"));
    }

    @Test
    public void testFriendlyPrTitleMigrateCommonsLang2ToLang3AndCommonText() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        Recipe recipe = mock(Recipe.class);

        doReturn("io.jenkins.tools.pluginmodernizer.MigrateCommonsLang2ToLang3AndCommonText")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertEquals("Migrate Commons Lang from 2 to 3", result);
    }

    @Test
    public void testFriendlyPrBodyMigrateCommonsLang2ToLang3AndCommonText() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        Recipe recipe = mock(Recipe.class);

        doReturn("io.jenkins.tools.pluginmodernizer.MigrateCommonsLang2ToLang3AndCommonText")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestBody(plugin, recipe);

        // Just ensure it's using some key overall text
        assertTrue(result.contains("## Commons Lang and Text migration"));
    }

    @Test
    public void testFriendlyPrTitleMigrateCommonsLangToJdkApi() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        Recipe recipe = mock(Recipe.class);

        doReturn("io.jenkins.tools.pluginmodernizer.MigrateCommonsLangToJdkApi")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertNotNull(result);
        assertTrue(result.contains("commons-lang"));
        assertEquals("Migrate commons-lang usage to JDK APIs", result);
    }

    @Test
    public void testFriendlyPrBodyMigrateCommonsLangToJdkApi() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        Recipe recipe = mock(Recipe.class);

        doReturn("io.jenkins.tools.pluginmodernizer.MigrateCommonsLangToJdkApi")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestBody(plugin, recipe);

        // Assert
        assertNotNull(result);
        assertTrue(result.contains("commons-lang"));
        assertTrue(result.contains("standard JDK APIs"));
    }

    @Test
    public void testFriendlyPrTitleMigrateJavaxAnnotationsToSpotbugs() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        Recipe recipe = mock(Recipe.class);

        doReturn("io.jenkins.tools.pluginmodernizer.JavaxAnnotationsToSpotbugs")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertEquals("Migrate `javax.annotations` to SpotBugs annotations", result);
    }

    @Test
    public void testFriendlyPrTitleMigrateJackson2To3() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        Recipe recipe = mock(Recipe.class);

        doReturn("io.jenkins.tools.pluginmodernizer.MigrateJackson2To3")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertNotNull(result);
        assertTrue(result.contains("Jackson"));
        assertEquals("Migrate Jackson 2 API plugin to Jackson 3 API plugin", result);
    }

    @Test
    public void testFriendlyPrBodyMigrateJackson2To3() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        Recipe recipe = mock(Recipe.class);

        doReturn("io.jenkins.tools.pluginmodernizer.MigrateJackson2To3")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestBody(plugin, recipe);

        // Assert
        assertNotNull(result);
        assertTrue(result.contains("jackson2-api"));
        assertTrue(result.contains("jackson3-api"));
    }

    @Test
    public void testFriendlyPrTitleModernizeCollections() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        Recipe recipe = mock(Recipe.class);

        doReturn("io.jenkins.tools.pluginmodernizer.ModernizeCollections")
                .when(recipe)
                .getName();

        // Test
        String result = TemplateUtils.renderPullRequestTitle(plugin, recipe);

        // Assert
        assertNotNull(result);
        assertEquals("Modernize Java collections to use factory methods", result);
    }

    @Test
    public void testFriendlyPrBodyModernizeCollections() {

        // Mocks
        Plugin plugin = mock(Plugin.class);
        Recipe recipe = mock(Recipe.class);

        doReturn("Modernize Java Collections").when(recipe).getDisplayName();
        doReturn("io.jenkins.tools.pluginmodernizer.ModernizeCollections")
                .when(recipe)
                .getName();
        doReturn("Replace legacy collection initializations with factory methods")
                .when(recipe)
                .getDescription();
        doReturn("test-plugin").when(plugin).getName();

        // Test
        String result = TemplateUtils.renderPullRequestBody(plugin, recipe);

        // Assert
        assertNotNull(result);
        assertTrue(result.contains("Modernize Java Collections"));
        assertTrue(result.contains("Map.of()"));
        assertTrue(result.contains("List.of()"));
        assertTrue(result.contains("Set.of()"));
        assertTrue(result.contains("Stream.toList()"));
    }

    @Test
    void parentUpgradeDescriptionIncludesOnlyAppliedSections() {
        Plugin plugin = Plugin.build("example");
        Recipe recipe = new Recipe();
        recipe.setName("io.jenkins.tools.pluginmodernizer.UpgradeNextMajorParentVersion");
        recipe.setDisplayName("Upgrade parent version");
        recipe.setDescription("Upgrade the plugin parent and Jenkins baseline.");

        plugin.setAppliedRecipes(Set.of("io.jenkins.tools.pluginmodernizer.core.recipes.UpgradeJenkinsVersion"));
        String body = TemplateUtils.renderPullRequestBody(plugin, recipe);
        assertThat(body).contains("#### Jenkins baseline and build requirements");
        assertThat(body).doesNotContain("#### Removing", "#### JEP-227", "Java 17 LTS");

        plugin.setAppliedRecipes(
                Set.of("io.jenkins.tools.pluginmodernizer.core.recipes.MigrateAcegiSecurityToSpringSecurity"));
        body = TemplateUtils.renderPullRequestBody(plugin, recipe);
        assertThat(body).contains("#### JEP-227");
        assertThat(body).doesNotContain("#### Jenkins baseline", "#### Removing");

        plugin.setAppliedRecipes(Set.of("io.jenkins.tools.pluginmodernizer.core.recipes.UpdateScmUrl"));
        body = TemplateUtils.renderPullRequestBody(plugin, recipe);
        assertThat(body).contains("<summary>Upgrade parent version</summary>");
        assertThat(body).doesNotContain("#### Jenkins baseline", "#### Removing", "#### JEP-227");
    }

    @Test
    void junit5DescriptionIncludesOnlySmallMigrationChanges() {
        Plugin plugin = Plugin.build("example");
        plugin.setAppliedRecipes(Set.of(
                "io.jenkins.tools.pluginmodernizer.core.recipes.UpdateParent",
                "org.openrewrite.java.testing.cleanup.TestsShouldNotBePublic"));

        String body = TemplateUtils.renderPullRequestBody(plugin, junit5Recipe());

        assertThat(body.lines().filter(line -> line.startsWith("- ")))
                .containsExactly(
                        "- Upgrade to the latest parent version",
                        "- Remove public visibility from test classes and methods");
        assertThat(body.lines())
                .containsSequence(
                        "- Upgrade to the latest parent version",
                        "- Remove public visibility from test classes and methods");
        assertThat(body).doesNotContain("large changeset", "Minor clean-up");
    }

    @Test
    void junit5DescriptionIncludesAppliedTestMigrations() {
        Plugin plugin = Plugin.build("example");
        plugin.setAppliedRecipes(Set.of(
                "org.openrewrite.java.testing.junit5.UpdateTestAnnotation",
                "org.openrewrite.java.testing.junit5.TemporaryFolderToTempDir",
                "org.openrewrite.java.testing.junit5.AssertToAssertions",
                "org.openrewrite.java.UseStaticImport"));

        String body = TemplateUtils.renderPullRequestBody(plugin, junit5Recipe());

        assertThat(body.lines().filter(line -> line.startsWith("- ")))
                .containsExactly(
                        "- Update `@Test` annotations to JUnit 5",
                        "- Migrate `TemporaryFolder` to `@TempDir`",
                        "- Convert `Assert.*` to `Assertions.*`",
                        "- Add static imports for assertion methods");
        assertThat(body.lines())
                .containsSequence(
                        "- Migrate `TemporaryFolder` to `@TempDir`", "- Convert `Assert.*` to `Assertions.*`");
    }

    @Test
    void junit5DescriptionKeepsPossibleChangesWithoutResults() {
        String body = TemplateUtils.renderPullRequestBody(Plugin.build("example"), junit5Recipe());

        assertThat(body.lines().filter(line -> line.startsWith("- "))).hasSize(18);
        assertThat(body)
                .contains(
                        "- Upgrade to the latest parent version",
                        "- Migrate `TemporaryFolder` to `@TempDir`",
                        "- Add static imports for assertion methods",
                        "- Add `throws Exception` to test methods using `assertThrows`");
    }

    private Recipe junit5Recipe() {
        Recipe recipe = new Recipe();
        recipe.setName("io.jenkins.tools.pluginmodernizer.MigrateToJUnit5");
        recipe.setDisplayName("Migrate to JUnit 5");
        recipe.setDescription("Migrate tests to JUnit5.");
        return recipe;
    }
}
