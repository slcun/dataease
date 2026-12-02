package io.dataease.aop;

import io.dataease.api.permissions.auth.api.InteractiveAuthApi;
import io.dataease.constant.BusiResourceEnum;
import io.dataease.exception.DEException;
import io.dataease.exception.ErrorCategory;
import io.dataease.permission.util.V3UserUtil;
import io.dataease.system.manage.InternalPermissionManage;
import io.dataease.utils.CommonBeanFactory;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * 根目录/文件夹内新建数据集的目标校验。
 * 上游 check() 在 InteractiveAuthApi 缺失时只放行替补单用户模式，其余拒绝；
 * 内部权限模式下改由数据集管理员判定。前置校验与上游 RootFolderCreatePermissionManage
 * 保持一致（pid<0 参数校验、未登录/分享链接拒绝），顺序不可调整。
 */
@Aspect
@Component
public class RootFolderCreateAccessAspect {

    private final InternalPermissionManage internalPermissions;

    public RootFolderCreateAccessAspect(InternalPermissionManage internalPermissions) {
        this.internalPermissions = internalPermissions;
    }

    @Around("execution(* io.dataease.resource.RootFolderCreatePermissionManage.check(..)) && args(pid, resourceType)")
    public Object around(ProceedingJoinPoint point, Long pid, BusiResourceEnum resourceType) throws Throwable {
        if (!internalPermissions.usesInternalDatasetPermissions()
                || resourceType != BusiResourceEnum.DATASET
                || CommonBeanFactory.getBean(InteractiveAuthApi.class) != null) {
            return point.proceed();
        }
        if (pid != null && pid < 0) {
            throw DEException.of(ErrorCategory.VALIDATION, "i18n_error_invalid_parameter");
        }
        Long uid = V3UserUtil.getUid();
        if (uid == null || V3UserUtil.getLink() != null) {
            throw denied();
        }
        if (!V3UserUtil.getProxy().isProxy() && internalPermissions.isDatasetAdministrator(uid)) {
            return null;
        }
        throw denied();
    }

    private DEException denied() {
        return DEException.of(ErrorCategory.FORBIDDEN, "i18n_error_forbidden");
    }
}
