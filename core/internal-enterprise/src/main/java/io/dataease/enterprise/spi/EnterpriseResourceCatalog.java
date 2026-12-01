package io.dataease.enterprise.spi;

import java.util.List;

public interface EnterpriseResourceCatalog {
    List<Visualization> visualizations();

    record Visualization(String id, String name, String type) {
    }
}
