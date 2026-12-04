package io.dataease.xpack.server;

import io.dataease.exception.DEException;
import io.dataease.exception.ErrorCategory;
import io.dataease.permission.util.V3UserUtil;
import io.dataease.result.PageResult;
import io.dataease.system.manage.InternalPermissionManage;
import io.dataease.utils.ServletUtils;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class InternalMessageTaskServer {
    private final InternalPermissionManage permissions;

    public InternalMessageTaskServer(InternalPermissionManage permissions) {
        this.permissions = permissions;
    }

    @PostMapping("/data-filling/user-task/page/{goPage}/{pageSize}")
    public PageResult<Object> page(@PathVariable int goPage, @PathVariable int pageSize) {
        if (!permissions.isActiveUser(V3UserUtil.getUid()) || V3UserUtil.getLink() != null
                || V3UserUtil.getProxy().isProxy() || ServletUtils.isEmbeddedRequest()) {
            throw DEException.of(ErrorCategory.FORBIDDEN, "i18n_error_forbidden");
        }
        if (goPage < 1 || pageSize < 1 || pageSize > 100) {
            throw DEException.of(ErrorCategory.VALIDATION, "i18n_error_invalid_parameter");
        }
        // This CX build has no data-filling task producer.
        return new PageResult<>(List.of(), 0L, PageRequest.of(goPage - 1, pageSize));
    }
}
