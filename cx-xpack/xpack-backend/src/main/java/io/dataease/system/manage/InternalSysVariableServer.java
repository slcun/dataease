package io.dataease.system.manage;

import io.dataease.api.permissions.variable.api.SysVariablesApi;
import io.dataease.api.permissions.variable.dto.SysVariableDto;
import io.dataease.api.permissions.variable.dto.SysVariableValueDto;
import io.dataease.auth.DeApiPath;
import io.dataease.constant.AuthResourceEnum;
import io.dataease.result.PageResult;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** 系统变量与变量值管理，实现上游 SDK 契约。 */
@RestController
@RequestMapping("sysVariable")
@DeApiPath(value = "/sysVariable", rt = AuthResourceEnum.SYSTEM)
public class InternalSysVariableServer implements SysVariablesApi {

    @Resource
    private InternalSysVariableService service;

    @Resource
    private InternalManagementAccess managementAccess;

    @Override
    public SysVariableDto create(SysVariableDto sysVariableDto) {
        managementAccess.requireAdministrator();
        return service.create(sysVariableDto);
    }

    @Override
    public SysVariableDto edit(SysVariableDto sysVariableDto) {
        managementAccess.requireAdministrator();
        return service.edit(sysVariableDto);
    }

    @Override
    public void delete(Long id) {
        managementAccess.requireAdministrator();
        service.delete(id);
    }

    @Override
    public SysVariableDto detail(Long id) {
        managementAccess.requireAdministrator();
        return service.detail(id);
    }

    @Override
    public List<SysVariableDto> query(SysVariableDto sysVariableDto) {
        managementAccess.requireAdministrator();
        return service.query();
    }

    @Override
    public SysVariableValueDto createValue(SysVariableValueDto sysVariableDto) {
        managementAccess.requireAdministrator();
        return service.createValue(sysVariableDto);
    }

    @Override
    public SysVariableValueDto editValue(SysVariableValueDto sysVariableDto) {
        managementAccess.requireAdministrator();
        return service.editValue(sysVariableDto);
    }

    @Override
    public void deleteValue(String id) {
        managementAccess.requireAdministrator();
        service.deleteValue(parseId(id));
    }

    @Override
    public List<SysVariableValueDto> selectVariableValue(Long id) {
        managementAccess.requireAdministrator();
        return service.selectVariableValue(id);
    }

    @Override
    public PageResult<SysVariableValueDto> selectPage(int goPage, int pageSize, SysVariableValueDto sysVariableValueDto) {
        managementAccess.requireAdministrator();
        return service.selectPage(goPage, pageSize, sysVariableValueDto);
    }

    @Override
    public void batchDel(List<Long> ids) {
        managementAccess.requireAdministrator();
        service.batchDel(ids);
    }

    @Override
    public Map<Long, Map<String, String>> queryBatchSysVariable(List<Long> uids) {
        managementAccess.requireAdministrator();
        return service.queryBatchSysVariable(uids);
    }

    private static Long parseId(String id) {
        try {
            return id == null ? null : Long.valueOf(id);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
