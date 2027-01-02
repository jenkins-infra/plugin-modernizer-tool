package io.jenkins.tools.pluginmodernizer.core.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.jenkins.tools.pluginmodernizer.core.model.Plugin;
import io.jenkins.tools.pluginmodernizer.core.model.PluginStatus;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class PluginModernizerStatusConcurrencyTest {

    @Test
    void fetchesConcurrentlyWithinBoundedParallelismAndPreservesOrder() {
        int concurrency = 2;
        List<Plugin> plugins = List.of(
                Plugin.build("plugin-a"), Plugin.build("plugin-b"), Plugin.build("plugin-c"), Plugin.build("plugin-d"));

        CountDownLatch twoActive = new CountDownLatch(concurrency);
        AtomicInteger active = new AtomicInteger();
        AtomicInteger maxActive = new AtomicInteger();

        PluginModernizer modernizer = new PluginModernizer() {
            @Override
            public PluginStatus getStatus(Plugin plugin, boolean withPullRequests) {
                int current = active.incrementAndGet();
                maxActive.accumulateAndGet(current, Math::max);
                try {
                    twoActive.countDown();
                    assertTrue(twoActive.await(5, TimeUnit.SECONDS), "Expected concurrent status lookups");
                    // Make earlier plugins finish slower to verify output preserves original input order
                    if ("plugin-a".equals(plugin.getName())) {
                        Thread.sleep(60);
                    }
                    return okStatus(plugin.getName());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new RuntimeException(e);
                } finally {
                    active.decrementAndGet();
                }
            }
        };

        List<PluginStatus> statuses = modernizer.getStatuses(plugins, true, concurrency);

        assertEquals(
                List.of("plugin-a", "plugin-b", "plugin-c", "plugin-d"),
                statuses.stream().map(PluginStatus::name).toList());
        assertEquals(concurrency, maxActive.get());
        assertTrue(statuses.stream().allMatch(status -> status.errors().isEmpty()));
    }

    @Test
    void isolatesIndividualFailuresWithoutLosingOtherResults() {
        List<Plugin> plugins = List.of(Plugin.build("ok-first"), Plugin.build("broken"), Plugin.build("ok-last"));

        PluginModernizer modernizer = new PluginModernizer() {
            @Override
            public PluginStatus getStatus(Plugin plugin, boolean withPullRequests) {
                if ("broken".equals(plugin.getName())) {
                    throw new IllegalStateException("remote API boom");
                }
                return okStatus(plugin.getName());
            }
        };

        List<PluginStatus> statuses = modernizer.getStatuses(plugins, true, 3);

        assertEquals(
                List.of("ok-first", "broken", "ok-last"),
                statuses.stream().map(PluginStatus::name).toList());
        assertTrue(statuses.get(0).errors().isEmpty());
        assertEquals(
                List.of("Status lookup failed: remote API boom"),
                statuses.get(1).errors());
        assertTrue(statuses.get(2).errors().isEmpty());
    }

    @Test
    void handlesEmptyListAndInvalidConcurrency() {
        PluginModernizer modernizer = new PluginModernizer();
        assertEquals(List.of(), modernizer.getStatuses(List.of(), true, 4));
        assertThrows(
                IllegalArgumentException.class, () -> modernizer.getStatuses(List.of(Plugin.build("git")), true, 0));
    }

    private static PluginStatus okStatus(String name) {
        return new PluginStatus(
                name, name + "-plugin", "1.0.0", 100, 90.0, List.of(), false, false, List.of(), List.of());
    }
}
