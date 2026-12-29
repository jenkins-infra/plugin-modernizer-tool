package io.jenkins.tools.pluginmodernizer.core.utils;

import com.google.gson.JsonSyntaxException;
import io.jenkins.tools.pluginmodernizer.core.model.ModernizerException;
import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class CSVUtils {

    private static final Logger LOG = LoggerFactory.getLogger(CSVUtils.class);
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

    private CSVUtils() {
        // Hide constructor
    }

    /**
     * Download CSV data from a URL and convert it to an object
     * @param url The URL to download from
     * @return The object
     */
    public static String fromUrl(URL url) {
        try {
            HttpClient client = HttpClient.newBuilder()
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .connectTimeout(CONNECT_TIMEOUT)
                    .build();
            HttpRequest request = HttpRequest.newBuilder()
                    .GET()
                    .uri(url.toURI())
                    .timeout(REQUEST_TIMEOUT)
                    .build();
            LOG.debug("Fetching data from: {}", url);
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new ModernizerException(
                        "Failed to get CSV data. Received response code: " + response.statusCode() + " from " + url);
            }
            LOG.debug("Fetched data from: {}", url);
            return response.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ModernizerException("Interrupted while fetching data from " + url, e);
        } catch (IOException | JsonSyntaxException | URISyntaxException e) {
            throw new ModernizerException("Unable to fetch data from " + url, e);
        }
    }

    /**
     * Parse a 2 column CSV stats
     * @param data The CSV data
     * @return The parsed stats
     */
    public static Map<String, Integer> parseStats(String data) {
        Map<String, Integer> stats = new HashMap<>();
        if (data == null || data.isBlank()) {
            return stats;
        }
        String[] lines = data.split("\\R");
        for (String line : lines) {
            if (line.isBlank()) {
                continue;
            }
            String[] columns = line.split(",", -1);
            if (columns.length == 2) {
                String pluginName = columns[0].trim().replace("\"", "");
                String countValue = columns[1].trim().replace("\"", "");
                if (pluginName.isEmpty()) {
                    LOG.debug("Skipping CSV row with empty plugin name: {}", line);
                    continue;
                }
                try {
                    Integer installations = Integer.parseInt(countValue);
                    if (installations < 0) {
                        LOG.debug("Skipping CSV row with negative installation count: {}", line);
                        continue;
                    }
                    stats.put(pluginName, installations);
                } catch (NumberFormatException e) {
                    LOG.debug("Skipping CSV row with non-numeric installation count: {}", line);
                }
            }
        }
        return stats;
    }
}
