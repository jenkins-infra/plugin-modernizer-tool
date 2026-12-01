package io.jenkins.tools.pluginmodernizer.cli.nativeimage;

import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * TamboUI loads its terminal backend and capabilities with {@link java.util.ServiceLoader}, which Quarkus does not
 * register automatically. The service files are listed in {@code quarkus.native.resources.includes}.
 */
@RegisterForReflection(
        classNames = {
            "dev.tamboui.backend.jline3.JLineBackendProvider",
            "dev.tamboui.capability.core.CoreCapabilityProvider"
        },
        methods = false,
        fields = false)
public class TamboUIReflectionConfiguration {}
