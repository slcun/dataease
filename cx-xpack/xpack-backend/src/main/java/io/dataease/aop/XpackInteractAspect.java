package io.dataease.aop;

import io.dataease.api.permissions.auth.dto.BusiPerCheckDTO;
import io.dataease.api.system.vo.SettingItemVO;
import io.dataease.api.menu.vo.MenuVO;
import io.dataease.i18n.Translator;
import io.dataease.model.ExportTaskDTO;
import io.dataease.permission.util.V3UserUtil;
import io.dataease.system.manage.InternalAccessPolicy;
import io.dataease.system.manage.InternalAccessPolicyServer;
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

    @Resource
    private InternalAccessPolicy accessPolicy;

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
                    // 管理员使用系统设置下的 9003「权限配置」；顶层 9019 是给无系统设置
                    // 入口但有转授权能力的非管理员用的，管理员可见会造成两个重复入口。
                    Object[] args = point.getArgs();
                    if (args != null && args.length > 0 && args[0] instanceof List<?> raw
                            && raw.stream().anyMatch(menu -> menu instanceof MenuVO m
                            && m.getId() != null && m.getId() == InternalAccessPolicyServer.DELEGATION_MENU)) {
                        args[0] = raw.stream().filter(menu -> !(menu instanceof MenuVO m)
                                || m.getId() == null
                                || m.getId() != InternalAccessPolicyServer.DELEGATION_MENU).toList();
                        return point.proceed(args);
                    }
                    return point.proceed();
                }
                Object[] args = point.getArgs();
                if (args.length == 0 || !(args[0] instanceof List<?> menus)) {
                    return point.proceed();
                }
                args[0] = menus.stream().filter(menu -> !isRootSysSetting(menu)).toList();
                Object filtered = point.proceed(args);
                Long uid = V3UserUtil.getUid();
                if (uid == null || !internalPermissionManage.isActiveUser(uid)
                        || !(filtered instanceof List<?> routes)) return filtered;
                var roles = internalPermissionManage.roleIds(uid);
                var allowed = accessPolicy.allowedMenus(uid, roles, InternalAccessPolicyServer.PERSONAL_MENUS);
                boolean delegate = V3UserUtil.getLink() == null && !V3UserUtil.getProxy().isProxy()
                        && !io.dataease.utils.ServletUtils.isEmbeddedRequest() && accessPolicy.canDelegateAny(uid, roles);
                return routes.stream().filter(route -> !(route instanceof MenuVO menu)
                        || menu.getId() == null || (menu.getId() == InternalAccessPolicyServer.DELEGATION_MENU
                        ? delegate : !InternalAccessPolicyServer.PERSONAL_MENUS.contains(menu.getId())
                            || allowed.contains(menu.getId()))).toList();
            }
            case "perSetting": {
                if ("saveBasic".equals(method.getName()) && point.getArgs().length == 1) {
                    managementAccess.requireAdministrator();
                    @SuppressWarnings("unchecked")
                    List<SettingItemVO> items = (List<SettingItemVO>) point.getArgs()[0];
                    internalSettings.saveBasic(items, () -> point.proceed());
                    return null;
                }
                return point.proceed();
            }
            case "exportCenter": {
                Object result = point.proceed();
                if ("setOrg".equals(method.getName()) && point.getArgs().length == 1
                        && point.getArgs()[0] instanceof ExportTaskDTO task) {
                    task.setOrgName(Translator.get("i18n_default_org"));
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
