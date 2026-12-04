package io.dataease.xpack.server;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 个人中心所需的全局 MFA 策略状态。
 *
 * <p>上游语义：0=不强制，1=全局强制启用，2=仅管理员强制。CX 当前没有全局强制策略，
 * 因此返回 0——个人是否已绑定 MFA 由 /user/mfabound 单独报告，两者互不混淆：
 * 全局不强制时，用户已绑定的 MFA 仍正常显示和执行。</p>
 */
@RestController
@RequestMapping("/perSetting")
public class InternalPerSettingServer {

    @GetMapping("/mfaStatus")
    public Integer mfaStatus() {
        return 0;
    }
}
