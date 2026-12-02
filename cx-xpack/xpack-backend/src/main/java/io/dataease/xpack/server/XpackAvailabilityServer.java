package io.dataease.xpack.server;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 自研增强包可用性探测。前端用它区分"自研入口"与"官方 X-Pack 入口"：
 * /xpackModel 只表示官方 X-Pack 是否挂载（保持上游 null 语义），
 * 本端点存在即表示增强包已挂载。
 */
@RestController
public class XpackAvailabilityServer {

    @GetMapping("/cxXpackAvailable")
    public boolean available() {
        return true;
    }
}
