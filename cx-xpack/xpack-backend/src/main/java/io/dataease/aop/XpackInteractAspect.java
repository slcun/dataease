package io.dataease.aop;

import io.dataease.api.permissions.auth.dto.BusiPerCheckDTO;
import io.dataease.api.system.vo.SettingItemVO;
import io.dataease.license.config.XpackInteract;
import io.dataease.system.manage.InternalManagementAccess;
import io.dataease.system.manage.InternalPermissionManage;
import io.dataease.system.manage.InternalSettings;
import jakarta.annotation.Resource;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.stereotype.Component;

import java.lang.reflect.Method;
import java.util.List;

/**
 * 实现上游 @XpackInteract 扩展点契约。仅接管本增强包已实现的 value，
 * 其余一律保持上游行为（直接 proceed），避免误改社区版逻辑。
 */
@Aspect
@Component
public class XpackInteractAspect {

    @Resource
    private InternalManagementAccess managementAccess;

    @Resource
    private InternalPermissionManage internalPermissionManage;

    @Resource
    private InternalSettings internalSettings;

    @Around("@annotation(io.dataease.license.config.XpackInteract) && execution(public * io.dataease..*(..))")
    public Object around(ProceedingJoinPoint point) throws Throwable {
        MethodSignature signature = (MethodSignature) point.getSignature();
        Method method = signature.getMethod();
        XpackInteract interact = method.getAnnotation(XpackInteract.class);
        if (interact == null) {
            return point.proceed();
        }
        switch (interact.value()) {
            // deIndexManage 表示官方 X-Pack 可用：返回 true 让上游企业版 UI 壳启用。
            // 企业端点按"用到再补"逐步实现：当前仅 HMAC info 返回安全默认，
            // 其余官方能力（阈值/素材/填报等）暂为 404。
            case "deIndexManage":
                return Boolean.TRUE;
            case "corePermissionManage": {
                Object[] args = point.getArgs();
                if (args.length > 0 && args[0] instanceof BusiPerCheckDTO dto) {
                    return internalPermissionManage.check(dto);
                }
                return point.proceed();
            }
            case "menuApi": {
                if (managementAccess.canManageSystem()) {
                    return point.proceed();
                }
                Object[] args = point.getArgs();
                if (args.length == 0 || !(args[0] instanceof List<?> menus)) {
                    return point.proceed();
                }
                args[0] = menus.stream().filter(menu -> !isRootSysSetting(menu)).toList();
                return point.proceed(args);
            }
            case "perSetting": {
                Object result = point.proceed();
                // 上游 saveGroup 会过滤 X-Pack 设置键，这里补存企业版基础设置。
                if ("saveBasic".equals(method.getName()) && point.getArgs().length > 0
                        && point.getArgs()[0] instanceof List<?> raw) {
                    internalSettings.saveBasic(raw.stream().filter(SettingItemVO.class::isInstance)
                            .map(SettingItemVO.class::cast).toList());
                }
                return result;
            }
            default:
                return point.proceed();
        }
    }

    private boolean isRootSysSetting(Object menu) {
        try {
            Object pid = menu.getClass().getMethod("getPid").invoke(menu);
            Object path = menu.getClass().getMethod("getPath").invoke(menu);
            boolean root = pid instanceof Number number && number.longValue() == 0L;
            return root && "/sys-setting".equals(path);
        } catch (ReflectiveOperationException ignored) {
            return false;
        }
    }
}
