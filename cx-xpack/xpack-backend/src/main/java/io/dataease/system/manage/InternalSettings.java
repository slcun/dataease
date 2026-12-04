package io.dataease.system.manage;

import io.dataease.api.system.vo.SettingItemVO;
import io.dataease.system.dao.auto.entity.SysSetting;
import io.dataease.system.dao.auto.mapper.SysSettingRepository;
import io.dataease.utils.IDUtils;
import io.dataease.utils.SystemSettingUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * 插件内部设置服务：按键读取与 JSON 保存，读写上游 core_sys_setting 表。
 * 语义与原 core 适配器一致——保存沿用已有行的主键，缺失时按 snowID 新建 json 类型行。
 */
@Component
public class InternalSettings {

    private final SysSettingRepository settings;

    public InternalSettings(SysSettingRepository settings) {
        this.settings = settings;
    }

    public Optional<String> find(String key) {
        return settings.findByPkey(key).map(SysSetting::getPval);
    }

    @Transactional
    public void saveJson(String key, String value) {
        SysSetting setting = settings.findByPkey(key)
                .orElseGet(() -> new SysSetting());
        if (setting.getId() == null) {
            setting.setId(IDUtils.snowID());
            setting.setPkey(key);
            setting.setType("json");
            setting.setSort(0);
        }
        setting.setPval(value);
        settings.save(setting);
    }

    /**
     * 上游 saveGroup 会过滤掉 X-Pack 设置键，这里补存企业版的基础设置。
     */
    @Transactional
    public void saveBasic(List<SettingItemVO> items) {
        if (items == null) return;
        for (SettingItemVO item : items) {
            if (item == null || !SystemSettingUtils.xpackSetting(item.getPkey())) continue;
            SysSetting setting = settings.findByPkey(item.getPkey()).orElseGet(SysSetting::new);
            if (setting.getId() == null) {
                setting.setId(IDUtils.snowID());
                setting.setPkey(item.getPkey());
                setting.setType("text");
                setting.setSort(item.getSort() == null ? 0 : item.getSort());
            }
            setting.setPval(item.getPval());
            settings.save(setting);
        }
    }
}
