package io.dataease.aop;

import io.dataease.utils.CommonBeanFactory;

/**
 * 自研增强包权限访问辅助类。
 * core 端不能直接依赖 cx-xpack 的 InternalPermissionManage 类，因此通过反射调用。
 * 未挂载增强包时所有方法返回 false，保持社区版原有行为。
 */
public class EnterpriseAccessHelper {

    private EnterpriseAccessHelper() {
    }

    public static boolean isDatasetAdministrator(Long uid) {
        Object enterpriseAccess = CommonBeanFactory.getBean("internalPermissionManage");
        if (enterpriseAccess == null) {
            return false;
        }
        try {
            java.lang.reflect.Method method = enterpriseAccess.getClass().getMethod("isDatasetAdministrator", Long.class);
            return (Boolean) method.invoke(enterpriseAccess, uid);
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    public static boolean usesInternalDatasetPermissions() {
        Object enterpriseAccess = CommonBeanFactory.getBean("internalPermissionManage");
        if (enterpriseAccess == null) {
            return false;
        }
        try {
            java.lang.reflect.Method method = enterpriseAccess.getClass().getMethod("usesInternalDatasetPermissions");
            return (Boolean) method.invoke(enterpriseAccess);
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }
}
