package io.dataease.system.manage;

import io.dataease.api.system.vo.SettingItemVO;
import io.dataease.constant.XpackSettingConstants;
import io.dataease.exception.DEException;
import io.dataease.exception.ErrorCategory;
import io.dataease.i18n.DynamicI18nUtils;
import io.dataease.system.dao.auto.mapper.InternalPermissionRepository;
import io.dataease.system.dao.auto.mapper.SysSettingRepository;
import org.springframework.stereotype.Component;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.ApplicationArguments;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class InternalPlatformProvisioning implements ApplicationRunner {
    public static final long DEFAULT_ORG = 1L;
    private static final Set<String> KEYS = Set.of(XpackSettingConstants.AUTO_CREATE_USER,
            XpackSettingConstants.PLATFORM_OID, XpackSettingConstants.PLATFORM_RID);
    private static final Set<Long> ELIGIBLE_ROLES = Set.of(InternalBuiltInRoles.MEMBER, InternalBuiltInRoles.ANALYST);
    private final SysSettingRepository settings;
    private final InternalPermissionRepository roles;

    public InternalPlatformProvisioning(SysSettingRepository settings, InternalPermissionRepository roles) {
        this.settings = settings;
        this.roles = roles;
    }

    @Override
    public void run(ApplicationArguments args) {
        DynamicI18nUtils.addOrUpdate("classpath:i18n/cx_platform");
    }

    public boolean isEligibleRole(Long roleId) {
        return roleId != null && ELIGIBLE_ROLES.contains(roleId);
    }

    public void validateChanges(List<SettingItemVO> items) {
        if (items.stream().noneMatch(item -> KEYS.contains(item.getPkey()))) return;
        var values = read();
        items.stream().filter(item -> KEYS.contains(item.getPkey()))
                .forEach(item -> values.put(item.getPkey(), item.getPval()));
        parse(values);
    }

    public Assignment requireAssignment() {
        var values = read();
        if (!enabled(values)) {
            throw DEException.of(ErrorCategory.FORBIDDEN, "i18n_cx_platform_auto_creation_disabled");
        }
        return parse(values);
    }

    private Map<String, String> read() {
        Map<String, String> values = new LinkedHashMap<>();
        settings.findByPkeyIn(KEYS).forEach(row -> values.put(row.getPkey(), row.getPval()));
        return values;
    }

    private Assignment parse(Map<String, String> values) {
        enabled(values);
        String oid = value(values, XpackSettingConstants.PLATFORM_OID);
        if (!oid.isEmpty() && !Long.toString(DEFAULT_ORG).equals(oid)) throw invalid();
        String configured = value(values, XpackSettingConstants.PLATFORM_RID);
        if (configured.length() > 80) throw invalid();
        Set<Long> ids = new LinkedHashSet<>();
        if (configured.isEmpty()) {
            ids.add(InternalBuiltInRoles.MEMBER);
        } else {
            for (String id : configured.split(",", -1)) {
                if (!id.strip().matches("[1-9][0-9]{0,18}")) throw invalid();
                try {
                    ids.add(Long.parseLong(id.strip()));
                } catch (NumberFormatException e) {
                    throw invalid();
                }
            }
        }
        for (Long id : ids) {
            if (!isEligibleRole(id) || roles.findByIdAndDeleteFlagFalse(id).isEmpty()) throw invalid();
        }
        return new Assignment(DEFAULT_ORG, List.copyOf(ids));
    }

    private boolean enabled(Map<String, String> values) {
        String active = value(values, XpackSettingConstants.AUTO_CREATE_USER);
        if (active.isEmpty() || "false".equalsIgnoreCase(active)) return false;
        if ("true".equalsIgnoreCase(active)) return true;
        throw invalid();
    }

    private String value(Map<String, String> values, String key) {
        return values.getOrDefault(key, "").strip();
    }

    private DEException invalid() {
        return DEException.of(ErrorCategory.VALIDATION, "i18n_cx_platform_assignment_invalid");
    }

    public record Assignment(long orgId, List<Long> roleIds) { }
}
