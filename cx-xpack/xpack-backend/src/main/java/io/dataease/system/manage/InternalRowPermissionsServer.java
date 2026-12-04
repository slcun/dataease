package io.dataease.system.manage;

import io.dataease.api.permissions.auth.dto.PermissionSubjectRequest;
import io.dataease.api.permissions.auth.vo.SubjectNode;
import io.dataease.api.permissions.dataset.api.RowPermissionsApi;
import io.dataease.api.permissions.dataset.dto.DataSetRowPermissionsTreeDTO;
import io.dataease.api.permissions.dataset.dto.DatasetRowPermissionsTreeRequest;
import io.dataease.api.permissions.dataset.dto.Item;
import io.dataease.api.permissions.dataset.dto.WhiteListUsersRequest;
import io.dataease.api.permissions.user.vo.UserFormVO;
import io.dataease.result.PageResult;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 空规则行权限 provider。
 *
 * <p>上游 core 的 PermissionManage / DatasetSqlCompiler 等在 RowPermissionsApi Bean 存在时
 * 走上游分支。本增强包不提供真正的行级过滤，返回空规则（不限制行），语义与"未配置行权限"
 * 一致。getUserById 返回非 null 空壳对象：上游直接调用其 getRoleIds() 且无判空。</p>
 *
 * <p>只加 @Component 不加 @RestController：Spring 不会把接口上的 REST 注解映射为 HTTP
 * 端点，避免暴露前端行权限配置接口（本增强包不实现该能力）。</p>
 */
@Component
public class InternalRowPermissionsServer implements RowPermissionsApi {

    @Resource
    private InternalSysVariableService variableService;

    @Override
    public PageResult<DataSetRowPermissionsTreeDTO> rowPermissions(Long datasetId, int goPage, int pageSize) {
        PageResult<DataSetRowPermissionsTreeDTO> result = new PageResult<>();
        result.setRecords(Collections.emptyList());
        result.setTotal(0L);
        result.setCurrent(goPage);
        result.setSize(pageSize);
        return result;
    }

    @Override
    public void save(DataSetRowPermissionsTreeDTO datasetRowPermissions) {
        // no-op: 本增强包不提供行权限配置
    }

    @Override
    public void delete(DataSetRowPermissionsTreeDTO datasetRowPermissions) {
        // no-op
    }

    @Override
    public List<Item> authObjs(Long datasetId, String type) {
        return Collections.emptyList();
    }

    @Override
    public DataSetRowPermissionsTreeDTO dataSetRowPermissionInfo(DataSetRowPermissionsTreeDTO request) {
        return null;
    }

    @Override
    public List<UserFormVO> whiteListUsers(WhiteListUsersRequest request) {
        return Collections.emptyList();
    }

    @Override
    public UserFormVO getUserById(Long id) {
        UserFormVO user = new UserFormVO();
        user.setId(id);
        user.setRoleIds(new ArrayList<>());
        // 空串而非 null：SqlparserUtils 会对 name/phone/orgName 调 Translator.get，
        // 传 null 有异常风险；空串会被 buildSysVariableBinding 的 isNotEmpty 过滤，
        // 安全回退恒真（DE-BI = DE-BI）。
        user.setAccount("");
        user.setName("");
        user.setEmail("");
        user.setPhone("");
        user.setOrgName("");
        user.setVariables(variableService.variablesForUser(id));
        user.setEnable(false);
        return user;
    }

    @Override
    public List<DataSetRowPermissionsTreeDTO> list(DatasetRowPermissionsTreeRequest request) {
        return Collections.emptyList();
    }

    @Override
    public List<SubjectNode> subjectTree(PermissionSubjectRequest request) {
        return Collections.emptyList();
    }
}
