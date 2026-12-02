package io.dataease.aop;

import io.dataease.api.permissions.auth.dto.BusiPerCheckDTO;
import io.dataease.constant.AuthEnum;
import io.dataease.constant.BusiResourceEnum;
import io.dataease.exception.DEException;
import io.dataease.exception.ErrorCategory;
import io.dataease.permission.util.V3UserUtil;
import io.dataease.system.manage.InternalPermissionManage;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;

/**
 * 数据集预览鉴权：上游 DatasetTreeServer.get 没有 @DePermit 也没有 @XpackInteract，
 * 无法通过官方扩展点接管，因此用 AOP 在入口处补齐。
 * 未启用内部数据集权限时直接放行，保持上游行为。
 */
@Aspect
@Component
public class DatasetPreviewAccessAspect {

    private final InternalPermissionManage internalPermissions;

    public DatasetPreviewAccessAspect(InternalPermissionManage internalPermissions) {
        this.internalPermissions = internalPermissions;
    }

    @Around("execution(* io.dataease.dataset.server.DatasetTreeServer.get(..)) && args(id)")
    public Object around(ProceedingJoinPoint point, Long id) throws Throwable {
        if (!internalPermissions.usesInternalDatasetPermissions()) {
            return point.proceed();
        }
        Long uid = V3UserUtil.getUid();
        if (V3UserUtil.getLink() != null || !internalPermissions.isActiveUser(uid)
                || (!internalPermissions.check(new BusiPerCheckDTO(id, BusiResourceEnum.DATASET, AuthEnum.READ))
                && !internalPermissions.isDatasetAdministrator(uid))) {
            throw DEException.of(ErrorCategory.FORBIDDEN, "i18n_error_forbidden");
        }
        return point.proceed();
    }
}
