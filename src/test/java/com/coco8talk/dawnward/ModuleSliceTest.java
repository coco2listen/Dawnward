package com.coco8talk.dawnward;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

/**
 * 模块切片守卫：列出每个业务模块并校验边界。
 *
 * <p>与 {@link ModularityTests} 互补——本测试在校验之外打印模块清单，
 * 便于人工核对最终的 8 个业务模块(shared / platform / auth / user / question /
 * interaction / payment / filestorage)及其依赖方向。任何新增的跨模块 internal
 * 直连都会让 {@link #eachModuleRespectsBoundaries()} 变红。
 */
class ModuleSliceTest {

    static final ApplicationModules MODULES =
        ApplicationModules.of(DawnwardApplication.class);

    @Test
    void eachModuleRespectsBoundaries() {
        MODULES.forEach(module -> System.out.println(module.getDisplayName()));
        MODULES.verify();
    }
}
