package com.coco8talk.dawnward;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.docs.Documenter;

/**
 * Spring Modulith boundary verification.
 *
 * <p>The module migration is complete: all classes live in their business-domain modules
 * (common / config / auth / user / question / interaction / payment / filestorage) and
 * {@link #verifiesModuleBoundaries()} is GREEN. It must stay green — any new cross-module
 * dependency that isn't declared in a module's {@code allowedDependencies}, or any reach into
 * a non-{@code api} subpackage of another module, will fail this test. Cross-module collaboration
 * goes through public {@code XxxApi} interfaces or synchronous DIP ports, never domain events.
 */
class ModularityTests {

    static final ApplicationModules MODULES =
        ApplicationModules.of(DawnwardApplication.class);

    @Test
    void verifiesModuleBoundaries() {
        MODULES.verify();
    }

    @Test
    void writesDocumentation() {
        new Documenter(MODULES)
            .writeModulesAsPlantUml()
            .writeIndividualModulesAsPlantUml();
    }
}
