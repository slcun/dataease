package io.dataease.system.manage;

import io.dataease.permission.model.V3BaseUser;
import io.dataease.permission.template.V3AuthTemplate;
import io.dataease.system.dao.auto.entity.SysUser;
import io.dataease.system.dao.auto.mapper.SysUserRepository;
import org.springframework.stereotype.Component;

/**
 * 上游 share/visualization 等模块通过 V3AuthTemplate 查询用户信息并校验启用状态；
 * license-sdk 里该接口由官方企业包实现，本增强包提供自研用户体系的等价实现。
 * 上游在 V3AuthTemplate 与 InteractiveAuthApi 同时存在时走组合校验（见
 * ShareAuthorizationManage.checkSubject），缺任一个都会直接拒绝。
 */
@Component
public class InternalV3AuthTemplate implements V3AuthTemplate {

    private final SysUserRepository userRepository;

    public InternalV3AuthTemplate(SysUserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public V3BaseUser getUserInfo(Long uid) {
        if (uid == null) {
            return null;
        }
        SysUser user = userRepository.findById(uid)
                .filter(u -> !Boolean.TRUE.equals(u.getDeleteFlag()))
                .orElse(null);
        if (user == null) {
            return null;
        }
        V3BaseUser result = new V3BaseUser();
        result.setAccount(user.getAccount());
        result.setName(user.getName());
        result.setOid(user.getOid());
        result.setEnable(Boolean.TRUE.equals(user.getEnable()));
        return result;
    }
}
