package io.dataease.aop;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.dataease.api.visualization.request.VisualizationWatermarkRequest;
import io.dataease.exception.DEException;
import io.dataease.exception.ErrorCategory;
import io.dataease.i18n.DynamicI18nUtils;
import io.dataease.permission.util.V3UserUtil;
import io.dataease.system.manage.InternalManagementAccess;
import io.dataease.utils.ServletUtils;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.Set;

@Aspect
@Component
public class InternalWatermarkAccessAspect implements ApplicationRunner {
    private static final Set<String> TYPES = Set.of("custom", "userName", "nickName", "ip", "time");
    private final InternalManagementAccess access;
    private final ObjectMapper mapper;

    public InternalWatermarkAccessAspect(InternalManagementAccess access, ObjectMapper mapper) {
        this.access = access;
        this.mapper = mapper;
    }

    @Override
    public void run(ApplicationArguments args) {
        DynamicI18nUtils.addOrUpdate("classpath:i18n/cx_watermark");
    }

    @Before(value = "execution(* io.dataease.visualization.server.VisualizationWatermarkService.saveWatermarkInfo(..))"
            + " && args(request)", argNames = "request")
    public void validateSave(VisualizationWatermarkRequest request) {
        if (ServletUtils.isEmbeddedRequest() || V3UserUtil.getProxy().isProxy()) {
            throw DEException.of(ErrorCategory.FORBIDDEN, "i18n_error_forbidden");
        }
        access.requireAdministrator();
        String json = request == null ? null : request.getSettingContent();
        if (json == null || json.isBlank() || json.length() > 8192) throw invalid();
        JsonNode config;
        try {
            config = mapper.readerFor(JsonNode.class).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .readValue(json);
        } catch (JsonProcessingException e) {
            throw invalid();
        }
        if (config == null || !config.isObject() || !config.path("enable").isBoolean()
                || !optionalBoolean(config, "excelEnable") || !optionalBoolean(config, "enablePanelCustom")) {
            throw invalid();
        }
        var type = config.path("type");
        var content = config.path("content");
        var color = config.path("watermark_color");
        if (!type.isTextual() || !TYPES.contains(type.textValue())
                || !content.isTextual() || content.textValue().length() > 1000
                || !color.isTextual() || !color.textValue().matches("#[0-9a-fA-F]{6}")
                || !inRange(config.path("watermark_fontsize"), 10, 32)
                || !inRange(config.path("watermark_x_space"), 10, 400)
                || !inRange(config.path("watermark_y_space"), 10, 400)) {
            throw invalid();
        }
        request.setVersion("1.0");
        request.setCreateBy(String.valueOf(V3UserUtil.getUid()));
        request.setCreateTime(System.currentTimeMillis());
    }

    private static boolean optionalBoolean(JsonNode config, String name) {
        return !config.has(name) || config.path(name).isBoolean();
    }

    private static boolean inRange(JsonNode value, int min, int max) {
        return value.isIntegralNumber() && value.canConvertToInt()
                && value.intValue() >= min && value.intValue() <= max;
    }

    private DEException invalid() {
        return DEException.of(ErrorCategory.VALIDATION, "i18n_watermark_config_invalid");
    }
}
