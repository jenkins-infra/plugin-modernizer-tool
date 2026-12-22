package io.jenkins.tools.pluginmodernizer.cli.options;

import io.jenkins.tools.pluginmodernizer.core.config.Config;
import io.jenkins.tools.pluginmodernizer.core.config.Settings;
import java.nio.file.Path;
import picocli.CommandLine;

/**
 * Option for GitHub integration
 */
@CommandLine.Command(
        synopsisHeading = "%nUsage:%n",
        descriptionHeading = "%nDescription:%n",
        parameterListHeading = "%nParameters:%n",
        optionListHeading = "%nOptions:%n",
        commandListHeading = "%nCommands:%n")
public class GitHubOptions implements IOption {

    /**
     * Path to the authentication key
     */
    @CommandLine.Option(
            names = {"--ssh-private-key"},
            description = "Path to the authentication key for GitHub. Default to ~/.ssh/id_rsa")
    private Path sshPrivateKey = Settings.SSH_PRIVATE_KEY;

    @CommandLine.Option(
            names = {"-g", "--github-owner"},
            description = "GitHub owner for forked repositories.")
    private String githubOwner = Settings.GITHUB_OWNER;

    /**
     * Create a new config build for the global options
     */
    @Override
    public void config(Config.Builder builder) {
        builder.withGitHubOwner(githubOwner).withSshPrivateKey(sshPrivateKey);
    }
}
