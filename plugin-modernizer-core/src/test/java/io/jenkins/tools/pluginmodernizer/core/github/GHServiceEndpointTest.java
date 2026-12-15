package io.jenkins.tools.pluginmodernizer.core.github;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.jenkins.tools.pluginmodernizer.core.config.Config;
import java.lang.reflect.Field;
import java.net.URL;
import org.junit.jupiter.api.Test;
import org.kohsuke.github.GitHubBuilder;

class GHServiceEndpointTest {

    @Test
    void configuresCustomGithubApiUrlForAppClients() throws Exception {
        URL githubApiUrl = new URL("https://github.example.com/api/v3");
        GHService service = new GHService();
        Field configField = GHService.class.getDeclaredField("config");
        configField.setAccessible(true);
        configField.set(service, Config.builder().withGithubApiUrl(githubApiUrl).build());

        GitHubBuilder builder = service.newGitHubBuilder();

        assertEquals(githubApiUrl.toString(), builder.build().getApiUrl());
    }
}
