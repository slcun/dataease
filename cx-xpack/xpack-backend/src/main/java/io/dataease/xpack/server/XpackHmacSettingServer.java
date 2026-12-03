package io.dataease.xpack.server;

import io.dataease.api.permissions.setting.vo.HmacInfoVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * HMAC 安全默认端点。
 *
 * <p>上游前端在 /xpackModel 返回 true 时会请求 /perSetting/hmac/info 初始化请求签名能力。
 * 官方实现位于闭源 X-Pack；增强包未实现 HMAC 签名，故返回 enabled=false 的安全默认，
 * 使前端跳过签名初始化，避免 "HMAC 初始化失败" 报错。</p>
 *
 * <p>不 implements PerSettingApi：该接口含 11 个端点，多数与企业安全设置相关且本增强包不提供。
 * 这里只映射启动链路必须的 info 端点，其余保持上游 404（用到时再补）。</p>
 */
@RestController
@RequestMapping("/perSetting/hmac")
public class XpackHmacSettingServer {

    @GetMapping("/info")
    public HmacInfoVO info() {
        // ResultResponseBodyAdvice 会包成 {code:0, data:{version:2, enabled:false}}
        return new HmacInfoVO();
    }
}
