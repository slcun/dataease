package io.dataease.xpack.server;

import io.dataease.i18n.DynamicI18nUtils;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class InternalMaterialMessages implements ApplicationRunner {
    @Override
    public void run(ApplicationArguments args) {
        DynamicI18nUtils.addOrUpdate("classpath:i18n/cx_material");
    }
}
