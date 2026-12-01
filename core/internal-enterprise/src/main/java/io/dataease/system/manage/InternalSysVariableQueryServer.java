package io.dataease.system.manage;

import io.dataease.api.permissions.variable.api.SysVariablesApi;
import io.dataease.api.permissions.variable.dto.SysVariableDto;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 用户表单在未安装系统变量模块时仍需要加载变量选项。 */
@RestController
@ConditionalOnMissingBean(SysVariablesApi.class)
public class InternalSysVariableQueryServer {

    @PostMapping("/sysVariable/query")
    public List<SysVariableDto> query() {
        return List.of();
    }
}
