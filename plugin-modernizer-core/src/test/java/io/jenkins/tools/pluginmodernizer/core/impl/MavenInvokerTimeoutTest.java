package io.jenkins.tools.pluginmodernizer.core.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.maven.shared.invoker.DefaultInvocationRequest;
import org.apache.maven.shared.invoker.InvocationResult;
import org.apache.maven.shared.invoker.Invoker;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.parallel.Isolated;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Test for the Maven build timeout of {@link MavenInvoker}.
 */
@ExtendWith(MockitoExtension.class)
// Stops the child processes of the test JVM started during a build, so no other test may start one meanwhile
@Isolated
public class MavenInvokerTimeoutTest {

    @Mock
    private Invoker invoker;

    @Mock
    private InvocationResult invocationResult;

    @InjectMocks
    private MavenInvoker mavenInvoker;

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void stopsWholeProcessTreeWhenBuildRunsPastTimeout() throws Exception {
        AtomicReference<ProcessHandle> build = new AtomicReference<>();
        AtomicReference<ProcessHandle> test = new AtomicReference<>();
        // Like maven-invoker: a shell that starts a process which never ends, as a hanging test does
        when(invoker.execute(any())).thenAnswer(invocation -> {
            Process shell = new ProcessBuilder("/bin/sh", "-c", "sleep 300; true").start();
            build.set(shell.toHandle());
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (shell.toHandle().children().findFirst().isEmpty() && System.nanoTime() < deadline) {
                Thread.sleep(20);
            }
            test.set(shell.toHandle().children().findFirst().orElseThrow());
            shell.waitFor();
            return invocationResult;
        });

        AtomicBoolean timedOut = new AtomicBoolean();
        long start = System.nanoTime();
        InvocationResult result =
                mavenInvoker.executeWithTimeout(new DefaultInvocationRequest(), Duration.ofSeconds(1), timedOut);

        assertThat(result).isSameAs(invocationResult);
        assertThat(timedOut).isTrue();
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(60));
        assertThat(build.get().onExit().get(10, TimeUnit.SECONDS).isAlive()).isFalse();
        assertThat(test.get().onExit().get(10, TimeUnit.SECONDS).isAlive()).isFalse();
    }

    @Test
    void doesNotStopBuildFinishingInTime() throws Exception {
        when(invoker.execute(any())).thenReturn(invocationResult);

        AtomicBoolean timedOut = new AtomicBoolean();
        InvocationResult result =
                mavenInvoker.executeWithTimeout(new DefaultInvocationRequest(), Duration.ofMinutes(1), timedOut);

        assertThat(result).isSameAs(invocationResult);
        assertThat(timedOut).isFalse();
    }
}
