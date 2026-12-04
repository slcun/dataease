package io.dataease.xpack.server;

import io.dataease.api.permissions.user.api.PlatformBindApi;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 第三方账号自助绑定的能力声明。CX 当前不支持自助绑定（钉钉仅支持首次登录自动开户），
 * 因此如实返回 UNAVAILABLE，让上游个人中心不展示绑定入口，而不是返回假数据。
 */
@RestController
@RequestMapping("/platform/bind")
public class InternalPlatformBindServer {

    @GetMapping("/verificationMethod")
    public PlatformBindApi.VerificationMethod verificationMethod() {
        return PlatformBindApi.VerificationMethod.UNAVAILABLE;
    }
}
