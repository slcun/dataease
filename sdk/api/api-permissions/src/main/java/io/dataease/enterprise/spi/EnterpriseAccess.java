package io.dataease.enterprise.spi;

import io.dataease.api.permissions.auth.dto.BusiPerCheckDTO;

/**
 * 自研增强包访问契约。default 方法承担旧增强包 JAR 与新 SDK 的兼容降级：
 * 旧 JAR 未实现新增方法时按最保守语义执行，禁止企业能力静默放行。
 * Bean 缺失（增强包未挂载）时注入值为 null，core 调用点仍需自行判空走社区分支。
 */
public interface EnterpriseAccess {

    /** 资源权限判定；无法判定时拒绝。 */
    default boolean check(BusiPerCheckDTO permission) {
        return false;
    }

    /** 系统管理权；缺失即无权限。 */
    default boolean canManageSystem() {
        return false;
    }

    /** 内部数据集权限模式开关；旧实现视为关闭，core 回落上游行为。 */
    default boolean usesInternalDatasetPermissions() {
        return false;
    }

    /** 有效内部账号；无法确认即视为无效。 */
    default boolean isActiveUser(Long uid) {
        return false;
    }

    /** 数据集管理员；无法确认即非管理员。 */
    default boolean isDatasetAdministrator(Long uid) {
        return false;
    }
}
