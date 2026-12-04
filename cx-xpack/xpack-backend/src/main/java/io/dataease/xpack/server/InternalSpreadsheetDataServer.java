package io.dataease.xpack.server;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.dataease.api.chart.ChartDataApi;
import io.dataease.api.chart.ChartViewApi;
import io.dataease.api.permissions.auth.dto.BusiPerCheckDTO;
import io.dataease.api.spreadsheet.SpreadsheetDataApi;
import io.dataease.api.spreadsheet.dto.PluginFieldValuesRequest;
import io.dataease.api.spreadsheet.dto.PluginQueryDataConfig;
import io.dataease.api.spreadsheet.dto.PluginQueryRequest;
import io.dataease.api.spreadsheet.vo.PluginQueryDataResponse;
import io.dataease.api.spreadsheet.vo.PluginQueryResponse;
import io.dataease.api.spreadsheet.vo.SummaryQueryDataResponse;
import io.dataease.constant.AuthEnum;
import io.dataease.constant.BusiResourceEnum;
import io.dataease.constant.XpackSettingConstants;
import io.dataease.exception.DEException;
import io.dataease.exception.ErrorCategory;
import io.dataease.extensions.view.dto.ChartExtFilterDTO;
import io.dataease.extensions.view.dto.ChartExtRequest;
import io.dataease.extensions.view.dto.ChartViewDTO;
import io.dataease.extensions.view.dto.ChartViewFieldDTO;
import io.dataease.extensions.view.filter.FilterTreeItem;
import io.dataease.extensions.view.filter.FilterTreeObj;
import io.dataease.permission.util.V3UserUtil;
import io.dataease.system.manage.InternalPermissionManage;
import io.dataease.system.manage.InternalSettings;
import io.dataease.utils.LogUtil;
import io.dataease.utils.ServletUtils;
import io.dataease.utils.SpreadsheetQueryLimitUtils;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

@RestController
@RequestMapping("/spreadsheetData")
public class InternalSpreadsheetDataServer implements SpreadsheetDataApi {
    private static final Set<String> AGGREGATIONS = Set.of("sum", "avg", "min", "max", "count", "count_distinct");
    private static final Set<String> OPERATORS = Set.of("eq", "not_eq", "lt", "le", "gt", "ge", "in", "not in",
            "like", "not like", "null", "not_null", "empty", "not_empty", "between", "start_with", "end_with");
    private static final Set<String> DATE_STYLES = Set.of("y", "y_Q", "y_M", "y_W", "y_M_d", "H_m_s",
            "y_M_d_H", "y_M_d_H_m", "y_M_d_H_m_s");
    private static final Pattern COPIED_FIELD = Pattern.compile("\\[([1-9][0-9]{0,18})\\]");

    private final InternalSettings settings;
    private final InternalPermissionManage permissions;
    private final ChartViewApi chartViews;
    private final ChartDataApi chartData;
    private final ObjectMapper mapper;

    public InternalSpreadsheetDataServer(InternalSettings settings, InternalPermissionManage permissions,
                                         ChartViewApi chartViews, ChartDataApi chartData, ObjectMapper mapper) {
        this.settings = settings;
        this.permissions = permissions;
        this.chartViews = chartViews;
        this.chartData = chartData;
        this.mapper = mapper;
    }

    @Override
    public Long queryLimit() {
        requireUser();
        return SpreadsheetQueryLimitUtils.resolveConfiguredLimit(configuredLimit());
    }

    @Override
    public PluginQueryResponse queryData(PluginQueryRequest request) {
        PluginQueryDataConfig config = requireConfig(request);
        Map<Long, ChartViewFieldDTO> fields = datasetFields(config.getDatasetId(), request.getFieldOwnerId());
        boolean pivot = "pivot".equals(request.getType());
        var zones = config.getZones();
        if (zones == null) throw invalid("请配置查询字段");
        var rows = bind(zones.get(pivot ? "rows" : "fields"), fields, pivot);
        var columns = pivot ? bind(zones.get("columns"), fields, true) : List.<ChartViewFieldDTO>of();
        var selected = Stream.concat(rows.stream(), columns.stream()).toList();
        if (selected.isEmpty()) throw invalid("请配置查询字段");
        if (selected.stream().map(ChartViewFieldDTO::getDataeaseName).distinct().count() != selected.size()) {
            throw invalid("同一数据集字段只能添加一次");
        }

        var metrics = pivot ? selected.stream().filter(field -> "q".equals(field.getGroupType())).toList()
                : List.<ChartViewFieldDTO>of();
        var dimensions = selected.stream().filter(field -> !metrics.contains(field)).toList();
        long limit = SpreadsheetQueryLimitUtils.normalize(config.getResultLimit(), configuredLimit());
        var records = fetch(config, fields, dimensions, metrics, pivot, limit, request.getFieldOwnerId());
        PluginQueryDataResponse data;
        if (pivot) {
            var summary = new SummaryQueryDataResponse();
            summary.setRowFields(rows.stream().filter(field -> !"q".equals(field.getGroupType())).map(this::displayField).toList());
            summary.setColumnFields(columns.stream().filter(field -> !"q".equals(field.getGroupType())).map(this::displayField).toList());
            summary.setQuotaFields(metrics.stream().map(this::displayField).toList());
            data = summary;
        } else {
            data = new PluginQueryDataResponse();
        }
        data.setFields(selected.stream().map(this::displayField).toList());
        data.setRowData(records);
        data.setTotal((long) records.size());
        var response = new PluginQueryResponse();
        response.setData(data);
        return response;
    }

    @Override
    public List<String> queryFieldValues(PluginFieldValuesRequest request) {
        PluginQueryDataConfig config = requireConfig(request);
        var fields = datasetFields(config.getDatasetId(), request.getFieldOwnerId());
        if (request.getField() == null) throw invalid("请选择字段");
        filterField(fields, request.getField().getId());
        var field = bind(List.of(request.getField()), fields, false).getFirst();
        field.setGroupType("d");
        field.setSort("asc");
        long limit = Math.min(1_000L, queryLimit());
        return fetch(config, fields, List.of(field), List.of(), true, limit, request.getFieldOwnerId()).stream()
                .map(row -> row.path(field.getDataeaseName()).asText(""))
                .distinct()
                .toList();
    }

    private PluginQueryDataConfig requireConfig(PluginQueryRequest request) {
        requireUser();
        if (request == null || request.getData() == null || request.getData().getDatasetId() == null
                || (!"detail".equals(request.getType()) && !"pivot".equals(request.getType()))) {
            throw invalid("电子表格查询配置无效");
        }
        return request.getData();
    }

    private Map<Long, ChartViewFieldDTO> datasetFields(Long datasetId, Long ownerId) {
        if (!permissions.check(new BusiPerCheckDTO(datasetId, BusiResourceEnum.DATASET, AuthEnum.READ))) {
            throw DEException.of(ErrorCategory.FORBIDDEN, "i18n_error_forbidden");
        }
        var result = new HashMap<Long, ChartViewFieldDTO>();
        chartViews.listByDQ(datasetId, 0L, new ChartViewDTO()).values()
                .forEach(group -> group.forEach(field -> result.putIfAbsent(field.getId(), field)));
        if (ownerId == null || ownerId <= 0) return result;
        var sourceFields = Map.copyOf(result);
        chartViews.listByDQ(datasetId, ownerId, new ChartViewDTO()).values().stream()
                .flatMap(List::stream)
                .filter(field -> Objects.equals(field.getChartId(), ownerId)
                        && Objects.equals(field.getDatasetGroupId(), datasetId))
                .filter(field -> isReadableCopy(field, sourceFields))
                .forEach(field -> result.putIfAbsent(field.getId(), field));
        return result;
    }

    private boolean isReadableCopy(ChartViewFieldDTO field, Map<Long, ChartViewFieldDTO> sourceFields) {
        if (!Objects.equals(field.getExtField(), 2) || field.getOriginName() == null
                || Boolean.TRUE.equals(field.getDesensitized())) return false;
        try {
            String expression = new String(Base64.getDecoder().decode(field.getOriginName()), StandardCharsets.UTF_8);
            var reference = COPIED_FIELD.matcher(expression);
            if (!reference.matches()) return false;
            var source = sourceFields.get(Long.valueOf(reference.group(1)));
            return source != null && !Boolean.TRUE.equals(source.getDesensitized());
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private List<ChartViewFieldDTO> bind(List<ChartViewFieldDTO> requested, Map<Long, ChartViewFieldDTO> fields,
                                        boolean pivot) {
        if (requested == null) return List.of();
        return requested.stream().map(input -> {
            var trusted = input == null ? null : fields.get(input.getId());
            if (trusted == null || (Boolean.TRUE.equals(trusted.getDesensitized()) && pivot)
                    || (trusted.getId() == -1L && (!pivot || !"q".equals(input.getGroupType())))) {
                throw invalid("数据集字段不存在或无权使用");
            }
            // Keep the dataset metadata, including encoded calculated expressions, from the existing API.
            var field = mapper.convertValue(trusted, ChartViewFieldDTO.class);
            field.setGroupType("q".equals(input.getGroupType()) ? "q" : "d");
            field.setChartShowName(input.getChartShowName());
            field.setDateStyle(DATE_STYLES.contains(Objects.toString(input.getDateStyle(), "")) ? input.getDateStyle() : "y_M_d");
            field.setDatePattern("date_split".equals(input.getDatePattern()) ? "date_split" : "date_sub");
            field.setSort(switch (Objects.toString(input.getSort(), "")) {
                case "asc", "desc" -> input.getSort();
                case "custom", "custom_sort" -> "custom_sort";
                default -> "none";
            });
            field.setCustomSort(input.getCustomSort());
            if (pivot && "q".equals(field.getGroupType())) {
                String summary = Objects.toString(input.getSummary(), "sum");
                if (!AGGREGATIONS.contains(summary)) throw invalid("不支持该聚合方式");
                if (!field.isAgg() && !Set.of(2, 3, 4).contains(field.getDeType())
                        && !Set.of("count", "count_distinct", "min", "max").contains(summary)) {
                    throw invalid("该字段不支持所选聚合方式");
                }
                field.setSummary(field.isAgg() ? "" : summary);
            }
            return field;
        }).toList();
    }

    private List<ObjectNode> fetch(PluginQueryDataConfig config, Map<Long, ChartViewFieldDTO> fields,
                                   List<ChartViewFieldDTO> dimensions, List<ChartViewFieldDTO> metrics,
                                   boolean grouped, long limit, Long ownerId) {
        var view = new ChartViewDTO();
        view.setTableId(config.getDatasetId());
        view.setId(ownerId != null && ownerId > 0 ? ownerId : 0L);
        view.setSceneId(0L);
        view.setType(grouped ? "table-normal" : "table-info");
        view.setRender("antv");
        view.setResultMode("custom");
        view.setResultCount((int) Math.min(limit, Integer.MAX_VALUE));
        view.setCustomAttr(Map.of("basicStyle", Map.of("tablePageMode", "pull")));
        view.setXAxis(new ArrayList<>(dimensions));
        view.setYAxis(new ArrayList<>(metrics));
        view.setDrillFields(new ArrayList<>());
        var ext = new ChartExtRequest();
        ext.setCache(false);
        view.setChartExtRequest(ext);
        applyFilters(config, fields, view, ext);

        try {
            var data = chartData.getData(view).getData();
            var resultFields = mapper.valueToTree(data.get("fields"));
            var returnedNames = new HashSet<String>();
            resultFields.forEach(field -> returnedNames.add(field.path("dataeaseName").asText()));
            if (!Stream.concat(dimensions.stream(), metrics.stream())
                    .map(ChartViewFieldDTO::getDataeaseName).allMatch(returnedNames::contains)) {
                throw DEException.of(ErrorCategory.FORBIDDEN, "数据集字段无权查询");
            }
            var rows = mapper.valueToTree(data.get("tableRow"));
            if (!rows.isArray()) throw new IllegalStateException("Missing chart table rows");
            var result = new ArrayList<ObjectNode>(rows.size());
            rows.forEach(row -> result.add((ObjectNode) row));
            return result;
        } catch (Exception e) {
            // ChartDataServer can attach a stack trace with SQL details to its error message.
            LogUtil.error(e);
            throw DEException.getException("电子表格取数失败，请检查数据集与查询配置");
        }
    }

    private void applyFilters(PluginQueryDataConfig config, Map<Long, ChartViewFieldDTO> fields,
                              ChartViewDTO view, ChartExtRequest ext) {
        var flat = new ArrayList<ChartExtFilterDTO>();
        var nested = new ArrayList<FilterTreeItem>();
        addTree(nested, config.getCustomFilter(), fields);
        for (var filters : List.of(orEmpty(config.getQueryFilter()), orEmpty(config.getLinkageFilters()),
                orEmpty(config.getOuterParamsFilter()))) {
            for (var input : filters) {
                if (input == null) throw invalid("查询条件无效");
                if (input.getCustomFilter() != null) {
                    addTree(nested, input.getCustomFilter(), fields);
                } else {
                    var field = filterField(fields, fieldId(input.getFieldId()));
                    var filter = new ChartExtFilterDTO();
                    filter.setFieldId(field.getId().toString());
                    filter.setOperator(operator(input.getOperator()));
                    filter.setValue(values(input.getValue(), filter.getOperator()));
                    filter.setTimeZone(input.getTimeZone());
                    flat.add(filter);
                }
            }
        }
        ext.setFilter(flat);
        if (!nested.isEmpty()) {
            var tree = new FilterTreeObj();
            tree.setLogic("and");
            tree.setItems(nested);
            view.setCustomFilter(tree);
        }
    }

    private void addTree(List<FilterTreeItem> result, FilterTreeObj input, Map<Long, ChartViewFieldDTO> fields) {
        if (input == null || input.getItems() == null || input.getItems().isEmpty()) return;
        var item = new FilterTreeItem();
        item.setType("tree");
        item.setSubTree(filterTree(input, fields, 0));
        result.add(item);
    }

    private FilterTreeObj filterTree(FilterTreeObj input, Map<Long, ChartViewFieldDTO> fields, int depth) {
        if (depth >= 12 || input.getItems() == null || input.getItems().size() > 200) throw invalid("查询条件过多");
        var result = new FilterTreeObj();
        result.setLogic("or".equals(input.getLogic()) ? "or" : "and");
        var items = new ArrayList<FilterTreeItem>();
        for (var source : input.getItems()) {
            if (source == null) throw invalid("查询条件无效");
            var item = new FilterTreeItem();
            if ("tree".equals(source.getType()) && source.getSubTree() != null) {
                item.setType("tree");
                item.setSubTree(filterTree(source.getSubTree(), fields, depth + 1));
            } else {
                item.setType("item");
                item.setFieldId(filterField(fields, source.getFieldId()).getId());
                item.setTerm(operator(source.getTerm()));
                item.setFilterType("enum".equals(source.getFilterType()) ? "enum" : "logic");
                item.setValue(source.getValue());
                item.setFilterTypeTime(source.getFilterTypeTime());
                item.setDynamicTimeSetting(source.getDynamicTimeSetting());
                if ("enum".equals(item.getFilterType())) item.setEnumValue(values(source.getEnumValue(), item.getTerm()));
            }
            items.add(item);
        }
        result.setItems(items);
        return result;
    }

    private ChartViewFieldDTO filterField(Map<Long, ChartViewFieldDTO> fields, Long id) {
        var field = fields.get(id);
        if (field == null || field.getId() <= 0 || Boolean.TRUE.equals(field.getDesensitized())) {
            throw invalid("查询条件使用了不存在或无权访问的字段");
        }
        return field;
    }

    private ChartViewFieldDTO displayField(ChartViewFieldDTO field) {
        var display = new ChartViewFieldDTO();
        display.setId(field.getId());
        display.setName(field.getName());
        display.setChartShowName(field.getChartShowName());
        display.setDataeaseName(field.getDataeaseName());
        display.setGroupType(field.getGroupType());
        display.setDeType(field.getDeType());
        display.setDateStyle(field.getDateStyle());
        display.setDatePattern(field.getDatePattern());
        display.setSort(field.getSort());
        display.setCustomSort(field.getCustomSort());
        return display;
    }

    private static Long fieldId(String id) {
        try {
            return Long.valueOf(id);
        } catch (NumberFormatException e) {
            throw invalid("查询条件字段无效");
        }
    }

    private static String operator(String term) {
        if (term == null || !OPERATORS.contains(term)) throw invalid("不支持该查询条件");
        return term;
    }

    private static List<String> values(List<String> values, String operator) {
        if (values == null || values.size() > 1000 || values.stream().anyMatch(Objects::isNull)
                || ("between".equals(operator) && values.size() != 2)) throw invalid("查询条件取值无效");
        return new ArrayList<>(values);
    }

    private static List<ChartExtFilterDTO> orEmpty(List<ChartExtFilterDTO> filters) {
        return filters == null ? List.of() : filters;
    }

    private String configuredLimit() {
        return settings.find(XpackSettingConstants.SPREADSHEET_QUERY_LIMIT).orElse(null);
    }

    private void requireUser() {
        if (!permissions.isActiveUser(V3UserUtil.getUid()) || V3UserUtil.getLink() != null
                || V3UserUtil.getProxy().isProxy() || ServletUtils.isEmbeddedRequest()) {
            throw DEException.of(ErrorCategory.FORBIDDEN, "i18n_error_forbidden");
        }
    }

    private static DEException invalid(String message) {
        return DEException.of(ErrorCategory.VALIDATION, message);
    }
}
