package io.dataease.system.manage;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.dataease.api.chart.ChartDataApi;
import io.dataease.api.chart.ChartViewApi;
import io.dataease.api.spreadsheet.dto.PluginQueryDataConfig;
import io.dataease.api.spreadsheet.dto.PluginQueryRequest;
import io.dataease.api.spreadsheet.vo.SummaryQueryDataResponse;
import io.dataease.exception.DEException;
import io.dataease.extensions.view.dto.ChartExtFilterDTO;
import io.dataease.extensions.view.dto.ChartViewDTO;
import io.dataease.extensions.view.dto.ChartViewFieldDTO;
import io.dataease.i18n.Translator;
import io.dataease.permission.util.V3UserUtil;
import io.dataease.utils.ServletUtils;
import io.dataease.xpack.server.InternalSpreadsheetDataServer;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class InternalSpreadsheetDataTest {
    private final ChartViewApi chartViews = mock(ChartViewApi.class);
    private final ChartDataApi chartData = mock(ChartDataApi.class);
    private final InternalPermissionManage permissions = mock(InternalPermissionManage.class);
    private final InternalSettings settings = mock(InternalSettings.class);
    private final InternalSpreadsheetDataServer server = new InternalSpreadsheetDataServer(
            settings, permissions, chartViews, chartData, new ObjectMapper());

    @Test
    void pivotUsesCanonicalFieldNamesAndAppliesLinkedCondition() throws Exception {
        var department = field(11L, "department", "d");
        var amount = field(12L, "amount", "q");
        var requestedAmount = field(12L, "untrusted_name", "q");
        requestedAmount.setSummary("sum");
        var request = request("pivot", Map.of("rows", List.of(department), "columns", List.of(requestedAmount)));
        var condition = new ChartExtFilterDTO();
        condition.setFieldId("11");
        condition.setOperator("in");
        condition.setValue(List.of("Sales"));
        request.getData().setQueryFilter(List.of(condition));
        when(permissions.isActiveUser(42L)).thenReturn(true);
        when(permissions.check(any())).thenReturn(true);
        when(chartViews.listByDQ(eq(100L), eq(0L), any()))
                .thenReturn(Map.of("dimensionList", List.of(department), "quotaList", List.of(amount)));
        when(settings.find(any())).thenReturn(Optional.of("25"));
        var chartResult = new ChartViewDTO();
        chartResult.setData(Map.of("fields", List.of(department, amount),
                "tableRow", List.of(Map.of("department", "Sales", "amount", 20))));
        when(chartData.getData(any())).thenReturn(chartResult);

        try (var users = mockStatic(V3UserUtil.class, RETURNS_DEEP_STUBS);
             var servlet = mockStatic(ServletUtils.class)) {
            users.when(V3UserUtil::getUid).thenReturn(42L);
            users.when(V3UserUtil::getLink).thenReturn(null);
            var result = (SummaryQueryDataResponse) server.queryData(request).getData();
            assertEquals("department", result.getRowFields().getFirst().getDataeaseName());
            assertEquals("amount", result.getQuotaFields().getFirst().getDataeaseName());
            assertEquals(20, result.getRowData().getFirst().path("amount").asInt());
        }

        var sent = ArgumentCaptor.forClass(ChartViewDTO.class);
        verify(chartData).getData(sent.capture());
        assertEquals("table-normal", sent.getValue().getType());
        assertEquals(25, sent.getValue().getResultCount());
        assertEquals("amount", sent.getValue().getYAxis().getFirst().getDataeaseName());
        assertEquals("11", sent.getValue().getChartExtRequest().getFilter().getFirst().getFieldId());
    }

    @Test
    void usesOnlyCopiesFromTheRequestedFieldOwnerAndReadableDataset() throws Exception {
        var source = field(11L, "department", "d");
        var copied = field(21L, "department_copy", "d");
        copied.setChartId(91L);
        copied.setDatasetGroupId(100L);
        copied.setExtField(2);
        copied.setOriginName(Base64.getEncoder().encodeToString("[11]".getBytes(StandardCharsets.UTF_8)));
        var request = request("detail", Map.of("fields", List.of(copied)));
        request.setFieldOwnerId(91L);
        when(permissions.isActiveUser(42L)).thenReturn(true);
        when(permissions.check(any())).thenReturn(true);
        when(chartViews.listByDQ(eq(100L), eq(0L), any())).thenReturn(Map.of("dimensionList", List.of(source)));
        when(chartViews.listByDQ(eq(100L), eq(91L), any())).thenReturn(Map.of("dimensionList", List.of(source, copied)));
        var result = new ChartViewDTO();
        result.setData(Map.of("fields", List.of(copied), "tableRow", List.of(Map.of("department_copy", "Sales"))));
        when(chartData.getData(any())).thenReturn(result);

        try (var users = mockStatic(V3UserUtil.class, RETURNS_DEEP_STUBS);
             var servlet = mockStatic(ServletUtils.class);
             var translator = mockStatic(Translator.class)) {
            users.when(V3UserUtil::getUid).thenReturn(42L);
            users.when(V3UserUtil::getLink).thenReturn(null);
            assertEquals("Sales", server.queryData(request).getData().getRowData().getFirst().path("department_copy").asText());

            source.setDesensitized(true);
            assertThrows(DEException.class, () -> server.queryData(request));
        }
        var sent = ArgumentCaptor.forClass(ChartViewDTO.class);
        verify(chartData).getData(sent.capture());
        assertEquals(91L, sent.getValue().getId());
        assertEquals(21L, sent.getValue().getXAxis().getFirst().getId());
    }

    @Test
    void rejectsFilterFieldFromAnotherDatasetBeforeQuerying() {
        var department = field(11L, "department", "d");
        var request = request("detail", Map.of("fields", List.of(department)));
        var condition = new ChartExtFilterDTO();
        condition.setFieldId("99");
        condition.setOperator("in");
        condition.setValue(List.of("Sales"));
        request.getData().setQueryFilter(List.of(condition));
        when(permissions.isActiveUser(42L)).thenReturn(true);
        when(permissions.check(any())).thenReturn(true);
        when(chartViews.listByDQ(eq(100L), eq(0L), any()))
                .thenReturn(Map.of("dimensionList", List.of(department)));

        try (var users = mockStatic(V3UserUtil.class, RETURNS_DEEP_STUBS);
             var servlet = mockStatic(ServletUtils.class);
             var translator = mockStatic(Translator.class)) {
            users.when(V3UserUtil::getUid).thenReturn(42L);
            users.when(V3UserUtil::getLink).thenReturn(null);
            assertThrows(DEException.class, () -> server.queryData(request));
        }
        verifyNoInteractions(chartData);
    }

    private static PluginQueryRequest request(String type, Map<String, List<ChartViewFieldDTO>> zones) {
        var config = new PluginQueryDataConfig();
        config.setDatasetId(100L);
        config.setResultLimit(100L);
        config.setZones(zones);
        var request = new PluginQueryRequest();
        request.setType(type);
        request.setData(config);
        return request;
    }

    private static ChartViewFieldDTO field(Long id, String name, String group) {
        var field = new ChartViewFieldDTO();
        field.setId(id);
        field.setName(name);
        field.setDataeaseName(name);
        field.setGroupType(group);
        field.setDeType("q".equals(group) ? 2 : 0);
        return field;
    }
}
