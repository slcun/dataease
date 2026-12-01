package io.dataease.login;

import io.dataease.api.dingtalk.api.DingtalkApi;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class InternalAuthenticationStatusServer {

    private final DingtalkApi dingtalk;

    public InternalAuthenticationStatusServer(DingtalkApi dingtalk) {
        this.dingtalk = dingtalk;
    }

    @GetMapping("/setting/authentication/status")
    public List<AuthenticationStatus> status() {
        var settings = dingtalk.qrinfo();
        boolean available = Boolean.TRUE.equals(settings.getEnable()) && Boolean.TRUE.equals(settings.getValid());
        return List.of(new AuthenticationStatus("qrcode", available),
                new AuthenticationStatus("dingtalk", available));
    }

    public record AuthenticationStatus(String name, boolean enable) {
    }
}
