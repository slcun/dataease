package io.dataease.xpack.server;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 阈值告警尚未实现。上游图表编辑器在加载图表时会探测是否存在规则，
 * 因此暂时提供状态查询接口并返回 false，以免缺少接口导致编辑器弹出 404 提示。
 * 此接口不读取或保存告警规则，也不执行告警检测或通知。实现告警后应改为查询实际状态。
 */
@RestController
@RequestMapping("/threshold")
public class InternalThresholdStatusServer {
    @GetMapping("/anyThreshold/{chartId}/{resourceTable}")
    public boolean anyThreshold(@PathVariable("chartId") Long chartId,
                                @PathVariable("resourceTable") String resourceTable) {
        return false;
    }
}
