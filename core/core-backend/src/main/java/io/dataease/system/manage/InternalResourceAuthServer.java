package io.dataease.system.manage;

import io.dataease.constant.BusiResourceEnum;
import io.dataease.dao.auto.entity.DataVisualizationInfo;
import io.dataease.constant.LogOT;
import io.dataease.exception.DEException;
import io.dataease.log.manage.InternalLogManage;
import io.dataease.system.dao.auto.entity.SysResourcePermission;
import io.dataease.system.dao.auto.mapper.SysResourcePermissionRepository;
import io.dataease.utils.IDUtils;
import io.dataease.visualization.dao.auto.mapper.DataVisualizationInfoRepository;
import jakarta.annotation.Resource;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 内部资源可见性配置接口，供简化授权页面使用。 */
@RestController
@RequestMapping("/internal/resource-auth")
public class InternalResourceAuthServer {

    @Resource
    private DataVisualizationInfoRepository visualizationRepository;

    @Resource
    private SysResourcePermissionRepository permissionRepository;

    @Resource
    private InternalLogManage logManage;

    @GetMapping("/resources")
    public List<Map<String, Object>> resources() {
        List<Map<String, Object>> result = new ArrayList<>();
        for (DataVisualizationInfo info : visualizationRepository.findAll()) {
            if (Boolean.TRUE.equals(info.getDeleteFlag()) || info.getNodeType() == null
                    || "folder".equalsIgnoreCase(info.getNodeType())) {
                continue;
            }
            Map<String, Object> item = new HashMap<>();
            item.put("id", String.valueOf(info.getId()));
            item.put("name", info.getName());
            item.put("type", info.getType());
            result.add(item);
        }
        return result;
    }

    @GetMapping("/grants/{type}/{id}")
    public List<String> grants(@PathVariable String type, @PathVariable Long id) {
        return permissionRepository.findByResourceIdAndResourceType(id, flag(type)).stream()
                .map(grant -> String.valueOf(grant.getRoleId())).toList();
    }

    @PostMapping("/grants/{type}/{id}")
    @Transactional
    public void save(@PathVariable String type, @PathVariable Long id, @RequestBody List<Long> roleIds) {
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
