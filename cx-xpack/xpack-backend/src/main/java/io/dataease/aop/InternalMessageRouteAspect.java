package io.dataease.aop;

import io.dataease.api.menu.vo.MenuVO;
import org.aspectj.lang.annotation.AfterReturning;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;

import java.util.List;

@Aspect
@Component
public class InternalMessageRouteAspect {
    @AfterReturning(pointcut = "execution(* io.dataease.menu.manage.MenuManage.query(..))",
            returning = "menus", argNames = "menus")
    public void mapMessagePage(List<MenuVO> menus) {
        for (MenuVO root : menus) {
            if (!"/msg".equals(root.getPath()) || root.getChildren() == null) continue;
            root.setRedirect("/msg/msg-fill");
            for (MenuVO child : root.getChildren()) {
                if ("msg-fill".equals(child.getName())) child.setPlugin(true);
            }
        }
    }
}
