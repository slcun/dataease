package io.dataease.enterprise.spi;

import java.util.Optional;

public interface EnterpriseSettings {
    Optional<String> find(String key);

    void saveJson(String key, String value);
}
