package io.dataease.system.manage;

import io.dataease.constant.BusiResourceEnum;
import io.dataease.constant.LogOT;
import io.dataease.enterprise.spi.EnterpriseResourceCatalog;
import io.dataease.exception.DEException;
import io.dataease.log.manage.InternalLogManage;
import io.dataease.system.dao.auto.entity.SysResourcePermission;
import io.dataease.system.dao.auto.mapper.SysResourcePermissionRepository;
import io.dataease.utils.IDUtils;
import jakarta.annotation.Resource;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 内部资源可见性配置接口，供简化授权页面使用。 */
@RestController
@RequestMapping("/internal/resource-auth")
public class InternalResourceAuthServer {

    @Resource
    private InternalManagementAccess managementAccess;

    @Resource
    private EnterpriseResourceCatalog resourceCatalog;

    @Resource
    private SysResourcePermissionRepository permissionRepository;

    @Resource
    private InternalLogManage logManage;

    @GetMapping("/resources")
    public List<EnterpriseResourceCatalog.Visualization> resources() {
        managementAccess.requireAdministrator();
        return resourceCatalog.visualizations();
    }

    @GetMapping("/grants/{type}/{id}")
    public List<String> grants(@PathVariable String type, @PathVariable Long id) {
        managementAccess.requireAdministrator();
        return permissionRepository.findByResourceIdAndResourceType(id, flag(type)).stream()
                .map(grant -> String.valueOf(grant.getRoleId())).toList();
    }

    @PostMapping("/grants/{type}/{id}")
    @Transactional
    public void save(@PathVariable String type, @PathVariable Long id, @RequestBody List<Long> roleIds) {
        managementAccess.requireAdministrator();
        int resourceType = flag(type);
        permissionRepository.deleteByResourceIdAndResourceType(id, resourceType);
        if (roleIds == null) return;
        for (Long roleId : roleIds) {
            if (roleId == null) continue;
            SysResourcePermission grant = new SysResourcePermission();
            grant.setId(IDUtils.snowID());
            grant.setResourceId(id);
            grant.setResourceType(resourceType);
            grant.setRoleId(roleId);
            permissionRepository.save(grant);
        }
        logManage.record(LogOT.AUTHORIZE, "变更资源可见性: " + type + ":" + id);
    }

    private int flag(String type) {
        if (type == null) {
            DEException.throwException("资源类型不能为空");
        }
        return switch (type.toLowerCase()) {
            case "panel", "dashboard" -> BusiResourceEnum.PANEL.getFlag();
            case "screen", "datav" -> BusiResourceEnum.SCREEN.getFlag();
            case "dataset" -> BusiResourceEnum.DATASET.getFlag();
            case "datasource" -> BusiResourceEnum.DATASOURCE.getFlag();
            default -> throw DEException.getException("不支持的资源类型: " + type);
        };
    }
}
