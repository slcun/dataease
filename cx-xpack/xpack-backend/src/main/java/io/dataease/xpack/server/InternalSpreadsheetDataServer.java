package io.dataease.xpack.server;

import io.dataease.api.spreadsheet.SpreadsheetDataApi;
import io.dataease.api.spreadsheet.dto.PluginFieldValuesRequest;
import io.dataease.api.spreadsheet.dto.PluginQueryRequest;
import io.dataease.api.spreadsheet.vo.PluginQueryResponse;
import io.dataease.constant.XpackSettingConstants;
import io.dataease.exception.DEException;
import io.dataease.exception.ErrorCategory;
import io.dataease.permission.util.V3UserUtil;
import io.dataease.system.manage.InternalPermissionManage;
import io.dataease.system.manage.InternalSettings;
import io.dataease.utils.SpreadsheetQueryLimitUtils;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/spreadsheetData")
public class InternalSpreadsheetDataServer implements SpreadsheetDataApi {
    private final InternalSettings settings;
    private final InternalPermissionManage permissions;

    public InternalSpreadsheetDataServer(InternalSettings settings, InternalPermissionManage permissions) {
        this.settings = settings;
        this.permissions = permissions;
    }

    @Override
    public Long queryLimit() {
        requireUser();
        return SpreadsheetQueryLimitUtils.resolveConfiguredLimit(
                settings.find(XpackSettingConstants.SPREADSHEET_QUERY_LIMIT).orElse(null));
    }

    @Override
    public PluginQueryResponse queryData(PluginQueryRequest request) {
        requireUser();
        throw DEException.getException("电子表格暂未接入数据集查询");
    }

    @Override
    public List<String> queryFieldValues(PluginFieldValuesRequest request) {
        requireUser();
        throw DEException.getException("电子表格暂未接入数据集字段候选值查询");
    }

    private void requireUser() {
        if (!permissions.isActiveUser(V3UserUtil.getUid()) || V3UserUtil.getLink() != null) {
            throw DEException.of(ErrorCategory.FORBIDDEN, "i18n_error_forbidden");
        }
    }
}
