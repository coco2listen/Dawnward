package com.coco8talk.dawnward;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.docs.Documenter;

/**
 * 由 Spring Modulith {@link Documenter} 生成 C4 风格的模块依赖图与 module canvas。
 *
 * <p>纯静态分析(不启动容器/上下文),输出到 {@code target/spring-modulith-docs}:
 * 全局模块图({@code .puml})、各模块独立图、以及每个模块的 canvas(职责/依赖/对外 API)。
 * 归档版本见 {@code docs/modules/}。
 */
class ModuleDocumentationTest {

    @Test
    void writeModuleDocs() {
        ApplicationModules modules = ApplicationModules.of(DawnwardApplication.class);
        new Documenter(modules)
            .writeModulesAsPlantUml()
            .writeIndividualModulesAsPlantUml()
            .writeModuleCanvases();
    }
}
