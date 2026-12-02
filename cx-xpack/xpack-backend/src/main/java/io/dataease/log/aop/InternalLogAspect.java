package io.dataease.log.aop;

import io.dataease.log.DeLog;
import io.dataease.log.manage.InternalLogManage;
import jakarta.annotation.Resource;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.stereotype.Component;

import java.lang.reflect.Method;

/** 为已有 @DeLog 标注补上社区模式下的审计落库。 */
@Aspect
@Component
public class InternalLogAspect {

    @Resource
    private InternalLogManage logManage;

    @Around("@annotation(io.dataease.log.DeLog)")
    public Object around(ProceedingJoinPoint point) throws Throwable {
        MethodSignature signature = (MethodSignature) point.getSignature();
        Method method = signature.getMethod();
        DeLog deLog = method.getAnnotation(DeLog.class);
        if (deLog == null) {
            return point.proceed();
        }
        boolean success = true;
        String msg = null;
        try {
            return point.proceed();
        } catch (Throwable e) {
            success = false;
            msg = e.getMessage();
            throw e;
        } finally {
            logManage.record(deLog.ot(), point.getSignature().toShortString(), success, msg);
        }
    }
}
