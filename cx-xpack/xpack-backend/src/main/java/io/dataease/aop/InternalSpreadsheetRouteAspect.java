package io.dataease.aop;

import io.dataease.api.menu.vo.MenuVO;
import org.aspectj.lang.annotation.AfterReturning;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;

import java.util.List;

@Aspect
@Component
public class InternalSpreadsheetRouteAspect {
    @AfterReturning(pointcut = "execution(* io.dataease.menu.manage.MenuManage.query(..))",
            returning = "menus", argNames = "menus")
    public void mapEditor(List<MenuVO> menus) {
        for (MenuVO menu : menus) {
            if ("spreadsheet-editor".equals(menu.getName()) && "/spreadsheet-editor".equals(menu.getPath())) {
                // This upstream page is editor.vue, rather than a directory with index.vue.
                menu.setPlugin(true);
            }
        }
    }
}
