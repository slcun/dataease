package io.dataease.system.manage;

import io.dataease.enterprise.spi.EnterpriseSettings;
import io.dataease.system.dao.auto.entity.CoreSysSetting;
import io.dataease.system.dao.auto.mapper.CoreSysSettingRepository;
import io.dataease.utils.IDUtils;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class CoreEnterpriseSettings implements EnterpriseSettings {
    private final CoreSysSettingRepository settings;

    public CoreEnterpriseSettings(CoreSysSettingRepository settings) {
        this.settings = settings;
    }

    @Override
    public Optional<String> find(String key) {
        return settings.findByPkey(key).map(CoreSysSetting::getPval);
    }

    @Override
    public void saveJson(String key, String value) {
        CoreSysSetting setting = settings.findByPkey(key)
                .orElseGet(() -> new CoreSysSetting(IDUtils.snowID(), key, value, "json", 0));
        setting.setPval(value);
        settings.save(setting);
    }
}
