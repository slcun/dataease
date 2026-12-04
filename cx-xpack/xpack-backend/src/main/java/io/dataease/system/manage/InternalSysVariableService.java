package io.dataease.system.manage;

import io.dataease.api.permissions.variable.dto.SysVariableDto;
import io.dataease.api.permissions.variable.dto.SysVariableValueDto;
import io.dataease.api.permissions.variable.dto.SysVariableValueItem;
import io.dataease.result.PageResult;
import io.dataease.system.dao.auto.entity.SysVariable;
import io.dataease.system.dao.auto.entity.SysVariableUserValue;
import io.dataease.system.dao.auto.entity.SysVariableValue;
import io.dataease.system.dao.auto.mapper.SysVariableRepository;
import io.dataease.system.dao.auto.mapper.SysVariableUserValueRepository;
import io.dataease.system.dao.auto.mapper.SysVariableValueRepository;
import io.dataease.utils.IDUtils;
import jakarta.annotation.Resource;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 系统变量定义、可选值与用户配置的读写服务。
 * 装配出的 SysVariableValueItem 严格匹配 core 的 DeSqlparserUtils / PermissionManage 读取逻辑。
 */
@Component
public class InternalSysVariableService {

    @Resource
    private SysVariableRepository variables;
    @Resource
    private SysVariableValueRepository values;
    @Resource
    private SysVariableUserValueRepository userValues;

    // ---------------- 变量定义 ----------------

    public List<SysVariableDto> query() {
        return variables.findAllByRootFalse().stream().map(this::toDto).toList();
    }

    @Transactional
    public SysVariableDto create(SysVariableDto dto) {
        SysVariable entity = new SysVariable();
        apply(entity, dto);
        entity.setId(IDUtils.snowID());
        entity.setRoot(false);
        return toDto(variables.save(entity));
    }

    @Transactional
    public SysVariableDto edit(SysVariableDto dto) {
        if (dto == null || dto.getId() == null) return null;
        SysVariable entity = variables.findById(dto.getId()).orElse(null);
        if (entity == null || Boolean.TRUE.equals(entity.getRoot())) return null;
        apply(entity, dto);
        return toDto(variables.save(entity));
    }

    public SysVariableDto detail(Long id) {
        if (id == null) return null;
        return variables.findById(id).map(this::toDto).orElse(null);
    }

    @Transactional
    public void delete(Long id) {
        if (id == null) return;
        variables.findById(id).filter(v -> !Boolean.TRUE.equals(v.getRoot())).ifPresent(v -> {
            values.deleteBySysVariableId(id);
            userValues.deleteByVariableId(id);
            variables.delete(v);
        });
    }

    // ---------------- 变量值 ----------------

    @Transactional
    public SysVariableValueDto createValue(SysVariableValueDto dto) {
        if (dto == null || dto.getSysVariableId() == null) return null;
        SysVariableValue entity = new SysVariableValue();
        applyValue(entity, dto);
        entity.setId(IDUtils.snowID());
        return toValueDto(values.save(entity));
    }

    @Transactional
    public SysVariableValueDto editValue(SysVariableValueDto dto) {
        if (dto == null || dto.getId() == null) return null;
        SysVariableValue entity = values.findById(dto.getId()).orElse(null);
        if (entity == null) return null;
        applyValue(entity, dto);
        return toValueDto(values.save(entity));
    }

    @Transactional
    public void deleteValue(Long id) {
        if (id != null) values.deleteById(id);
    }

    public List<SysVariableValueDto> selectVariableValue(Long id) {
        if (id == null) return List.of();
        return values.findBySysVariableId(id).stream().map(this::toValueDto).toList();
    }

    public PageResult<SysVariableValueDto> selectPage(int goPage, int pageSize, SysVariableValueDto dto) {
        String keyword = dto == null ? null : dto.getValue();
        Long variableId = dto == null ? null : dto.getSysVariableId();
        List<SysVariableValueDto> all = values.findAll().stream()
                .filter(e -> variableId == null || variableId.equals(e.getSysVariableId()))
                .filter(e -> !StringUtils.hasText(keyword)
                        || (e.getValue() != null && e.getValue().contains(keyword))
                        || (e.getValueDesc() != null && e.getValueDesc().contains(keyword)))
                .map(this::toValueDto)
                .collect(Collectors.toCollection(ArrayList::new));
        int from = Math.max(0, (goPage - 1) * pageSize);
        List<SysVariableValueDto> page = from >= all.size()
                ? Collections.emptyList() : all.subList(from, Math.min(from + pageSize, all.size()));
        return new PageResult<>(new ArrayList<>(page), (long) all.size(), PageRequest.of(Math.max(0, goPage - 1), pageSize));
    }

    @Transactional
    public void batchDel(List<Long> ids) {
        if (ids == null || ids.isEmpty()) return;
        values.deleteAllById(ids);
    }

    // ---------------- 用户变量配置 ----------------

    @Transactional
    public void saveUserVariables(Long uid, List<SysVariableValueItem> items) {
        if (uid == null) return;
        userValues.deleteByUserId(uid);
        if (items == null || items.isEmpty()) return;
        for (SysVariableValueItem item : items) {
            if (item == null || item.getVariableId() == null) continue;
            SysVariableUserValue row = new SysVariableUserValue();
            row.setId(IDUtils.snowID());
            row.setUserId(uid);
            row.setVariableId(item.getVariableId());
            row.setVariableValue(item.getVariableValue() == null ? null : String.valueOf(item.getVariableValue()));
            List<String> ids = item.getVariableValueIds();
            row.setVariableValueIds(join(ids));
            Long single = item.getVariableValueId();
            if (single == null && ids != null && !ids.isEmpty()) {
                single = parseId(ids.get(0));
            }
            row.setVariableValueId(single);
            userValues.save(row);
        }
    }

    /** 按用户装配变量，供 SQL 条件、行权限以及用户表单回显使用。 */
    public List<SysVariableValueItem> variablesForUser(Long uid) {
        if (uid == null) return new ArrayList<>();
        List<SysVariableUserValue> rows = userValues.findByUserId(uid);
        if (rows.isEmpty()) return new ArrayList<>();
        Set<Long> variableIds = rows.stream().map(SysVariableUserValue::getVariableId).collect(Collectors.toSet());
        Map<Long, SysVariable> defs = variables.findAllById(variableIds).stream()
                .collect(Collectors.toMap(SysVariable::getId, Function.identity(), (a, b) -> a, HashMap::new));
        List<SysVariableValueItem> result = new ArrayList<>();
        for (SysVariableUserValue row : rows) {
            SysVariable def = defs.get(row.getVariableId());
            if (def == null) continue;
            SysVariableValueItem item = new SysVariableValueItem();
            item.setVariableId(def.getId());
            item.setVariableName(def.getName());
            item.setVariableType(def.getType());
            item.setVariableValue(row.getVariableValue());
            item.setVariableValueIds(split(row.getVariableValueIds()));
            item.setVariableValueId(row.getVariableValueId());
            item.setSysVariableDto(toDto(def));
            if (def.getType() != null && def.getType().equalsIgnoreCase("text")) {
                item.setValueList(values.findBySysVariableId(def.getId()).stream().map(this::toValueDto).toList());
            } else {
                item.setValueList(new ArrayList<>());
            }
            item.setValid(!Boolean.TRUE.equals(def.getDisabled()));
            result.add(item);
        }
        return result;
    }

    public Map<Long, Map<String, String>> queryBatchSysVariable(List<Long> uids) {
        Map<Long, Map<String, String>> result = new HashMap<>();
        if (uids == null || uids.isEmpty()) return result;
        for (Long uid : uids) {
            Map<String, String> valuesByName = new HashMap<>();
            for (SysVariableValueItem item : variablesForUser(uid)) {
                if (!item.isValid() || item.getSysVariableDto() == null
                        || item.getSysVariableDto().getName() == null) continue;
                String resolved = resolveValue(item);
                if (resolved != null) valuesByName.put(item.getSysVariableDto().getName(), resolved);
            }
            result.put(uid, valuesByName);
        }
        return result;
    }

    private String resolveValue(SysVariableValueItem item) {
        String type = item.getSysVariableDto().getType();
        if (type != null && type.equalsIgnoreCase("text")) {
            Set<String> selected = new HashSet<>(item.getVariableValueIds());
            String joined = item.getValueList() == null ? null : item.getValueList().stream()
                    .filter(dto -> selected.contains(String.valueOf(dto.getId())))
                    .map(SysVariableValueDto::getValue)
                    .filter(StringUtils::hasText)
                    .collect(Collectors.joining(","));
            return StringUtils.hasText(joined) ? joined : null;
        }
        return StringUtils.hasText(item.getVariableValue()) ? item.getVariableValue() : null;
    }

    // ---------------- 转换工具 ----------------

    private void apply(SysVariable entity, SysVariableDto dto) {
        entity.setType(dto.getType());
        entity.setName(dto.getName());
        entity.setMin(dto.getMin());
        entity.setMax(dto.getMax());
        entity.setStartTime(dto.getStartTime());
        entity.setEndTime(dto.getEndTime());
        entity.setDisabled(dto.isDisabled());
    }

    private void applyValue(SysVariableValue entity, SysVariableValueDto dto) {
        entity.setSysVariableId(dto.getSysVariableId());
        entity.setValue(dto.getValue());
        entity.setValueDesc(dto.getValueDesc());
        entity.setBegin(dto.getBegin());
        entity.setEnd(dto.getEnd());
    }

    private SysVariableDto toDto(SysVariable entity) {
        SysVariableDto dto = new SysVariableDto();
        dto.setId(entity.getId());
        dto.setType(entity.getType());
        dto.setName(entity.getName());
        dto.setMin(entity.getMin());
        dto.setMax(entity.getMax());
        dto.setStartTime(entity.getStartTime());
        dto.setEndTime(entity.getEndTime());
        dto.setRoot(Boolean.TRUE.equals(entity.getRoot()));
        dto.setDisabled(Boolean.TRUE.equals(entity.getDisabled()));
        return dto;
    }

    private SysVariableValueDto toValueDto(SysVariableValue entity) {
        SysVariableValueDto dto = new SysVariableValueDto();
        dto.setId(entity.getId());
        dto.setSysVariableId(entity.getSysVariableId());
        dto.setValue(entity.getValue());
        dto.setValueDesc(entity.getValueDesc());
        dto.setBegin(entity.getBegin());
        dto.setEnd(entity.getEnd());
        return dto;
    }

    private static List<String> split(String joined) {
        if (!StringUtils.hasText(joined)) return new ArrayList<>();
        return Arrays.stream(joined.split(",")).map(String::trim)
                .filter(StringUtils::hasText).toList();
    }

    private static String join(List<String> ids) {
        if (ids == null || ids.isEmpty()) return null;
        return ids.stream().filter(StringUtils::hasText).collect(Collectors.joining(","));
    }

    private static Long parseId(String value) {
        try {
            return Long.valueOf(value.trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
