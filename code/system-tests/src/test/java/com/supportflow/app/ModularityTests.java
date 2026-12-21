package com.supportflow.app;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Modules are the direct sub-packages of com.supportflow (app, tenancy, identity, ...).
 * Fails the build if a module reaches into another module's internals or modules depend on each other in a cycle. */
class ModularityTests {

    final ApplicationModules modules = ApplicationModules.of("com.supportflow");

    @Test
    void modulesAreDetected() {
        assertThat(modules.stream().map(m -> m.getIdentifier().toString())).contains("tenancy", "identity");
    }

    @Test
    void moduleBoundariesAreRespected() {
        modules.verify();
    }
}
