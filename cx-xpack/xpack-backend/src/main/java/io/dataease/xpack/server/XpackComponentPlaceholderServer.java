package io.dataease.xpack.server;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 官方插件目录在本增强包中没有对应实现，返回安全空值，
 * 避免上游 UI 壳请求这些端点时弹“资源不存在或已被删除”。
 * 官方二进制/脚本分发（contentPlugin、pluginStaticInfo）不在这里实现。
 */
@RestController
@RequestMapping("/xpackComponent")
public class XpackComponentPlaceholderServer {

    @GetMapping("/dsPlugins")
    public List<Void> dsPlugins() {
        return List.of();
    }

    @GetMapping("/viewPlugins")
    public List<Void> viewPlugins() {
        return List.of();
    }

    @GetMapping("/dfPlugins")
    public List<Void> dfPlugins() {
        return List.of();
    }

    @GetMapping("/syncPlugins")
    public List<Void> syncPlugins() {
        return List.of();
    }

    @GetMapping("/dfPlugin/{type}")
    public Void dfPlugin(@PathVariable String type) {
        return null;
    }
}
