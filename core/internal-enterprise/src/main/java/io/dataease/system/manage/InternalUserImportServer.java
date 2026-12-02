package io.dataease.system.manage;

import io.dataease.api.permissions.user.dto.UserCreator;
import io.dataease.api.permissions.user.vo.UserImportVO;
import io.dataease.exception.DEException;
import io.dataease.exception.ErrorCategory;
import io.dataease.permission.util.V3UserUtil;
import jakarta.mail.internet.InternetAddress;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@RestController
@RequestMapping("/user")
public class InternalUserImportServer {
    private static final List<String> COLUMNS = List.of("账号", "姓名", "邮箱", "手机号", "手机区号");
    private static final int MAX_ROWS = 1000;
    private static final int MAX_REPORTS = 32;
    private static final long REPORT_TTL = Duration.ofMinutes(30).toMillis();
    private final Map<String, Report> reports = new LinkedHashMap<>();
    private final InternalManagementAccess access;
    private final InternalUserServer users;

    public InternalUserImportServer(InternalManagementAccess access, InternalUserServer users) {
        this.access = access;
        this.users = users;
    }

    @PostMapping("/excelTemplate")
    public void template(HttpServletResponse response) throws IOException {
        access.requireAdministrator();
        writeWorkbook(response, "user.xlsx", "用户", COLUMNS, List.of());
    }

    @PostMapping("/batchImport")
    public UserImportVO importUsers(@RequestPart("file") MultipartFile file) {
        access.requireAdministrator();
        if (file.isEmpty() || file.getSize() > 10 * 1024 * 1024) throw invalid();
        List<ImportRow> rows = readRows(file);
        List<List<String>> errors = new ArrayList<>();
        int success = 0;
        for (ImportRow row : rows) {
            if (row.creator() == null) {
                errors.add(List.of(Integer.toString(row.number()), "账号、姓名、邮箱或手机号格式无效"));
                continue;
            }
            try {
                users.create(row.creator());
                success++;
            } catch (DEException | DataIntegrityViolationException e) {
                errors.add(List.of(Integer.toString(row.number()), "账号已存在或无法创建"));
            }
        }
        String key = errors.isEmpty() ? null : saveReport(errors);
        return new UserImportVO(key, success, errors.size());
    }

    @GetMapping("/errorRecord/{key}")
    public void errorReport(@PathVariable String key, HttpServletResponse response) throws IOException {
        access.requireAdministrator();
        Report report;
        synchronized (reports) {
            cleanupReports();
            report = reports.get(key);
            if (report == null || !Objects.equals(report.owner(), V3UserUtil.getUid())) {
                throw DEException.of(ErrorCategory.NOT_FOUND, "i18n_error_not_found");
            }
        }
        writeWorkbook(response, "error.xlsx", "失败行", List.of("行号", "原因"), report.rows());
    }

    @GetMapping("/clearErrorRecord/{key}")
    public void clearErrorReport(@PathVariable String key) {
        access.requireAdministrator();
        synchronized (reports) {
            Report report = reports.get(key);
            if (report != null && Objects.equals(report.owner(), V3UserUtil.getUid())) reports.remove(key);
        }
    }

    private List<ImportRow> readRows(MultipartFile file) {
        try (var input = file.getInputStream(); Workbook book = WorkbookFactory.create(input)) {
            var sheet = book.getSheetAt(0);
            var formatter = new DataFormatter();
            if (sheet.getLastRowNum() > MAX_ROWS
                    || !COLUMNS.equals(values(sheet.getRow(0), formatter))) throw invalid();
            List<ImportRow> rows = new ArrayList<>();
            for (int index = 1; index <= sheet.getLastRowNum(); index++) {
                List<String> values = values(sheet.getRow(index), formatter);
                if (values.stream().allMatch(String::isEmpty)) continue;
                rows.add(new ImportRow(index + 1, creator(values)));
            }
            if (rows.isEmpty()) throw invalid();
            return rows;
        } catch (IOException | IllegalArgumentException malformed) {
            throw invalid();
        }
    }

    private List<String> values(Row row, DataFormatter formatter) {
        return java.util.stream.IntStream.range(0, COLUMNS.size())
                .mapToObj(index -> row == null ? "" : formatter.formatCellValue(row.getCell(index)).trim())
                .toList();
    }

    private UserCreator creator(List<String> row) {
        String account = row.get(0);
        String name = row.get(1);
        String email = row.get(2);
        String phone = row.get(3);
        String prefix = row.get(4);
        if (!account.matches("[A-Za-z0-9][A-Za-z0-9._@-]{0,24}") || name.isBlank() || name.length() > 128
                || email.isBlank() || email.length() > 255 || !phone.matches("[0-9]{0,20}")
                || !prefix.matches("(?:\\+[0-9]{1,5})?")) return null;
        try {
            new InternetAddress(email, true).validate();
        } catch (jakarta.mail.internet.AddressException invalid) {
            return null;
        }
        UserCreator creator = new UserCreator();
        creator.setAccount(account);
        creator.setName(name);
        creator.setEmail(email);
        creator.setPhone(phone);
        creator.setPhonePrefix(prefix.isEmpty() ? "+86" : prefix);
        creator.setRoleIds(List.of(InternalBuiltInRoles.MEMBER));
        return creator;
    }

    private String saveReport(List<List<String>> rows) {
        synchronized (reports) {
            cleanupReports();
            if (reports.size() >= MAX_REPORTS) reports.remove(reports.keySet().iterator().next());
            String key = UUID.randomUUID().toString();
            reports.put(key, new Report(V3UserUtil.getUid(), System.currentTimeMillis() + REPORT_TTL, rows));
            return key;
        }
    }

    private void cleanupReports() {
        long now = System.currentTimeMillis();
        reports.values().removeIf(report -> report.expiresAt() <= now);
    }

    private void writeWorkbook(HttpServletResponse response, String filename, String sheetName,
                               List<String> header, List<List<String>> rows) throws IOException {
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setHeader("Content-Disposition", "attachment; filename=\"" + filename + "\"");
        try (Workbook book = new XSSFWorkbook()) {
            var sheet = book.createSheet(sheetName);
            writeRow(sheet.createRow(0), header);
            for (int index = 0; index < rows.size(); index++) writeRow(sheet.createRow(index + 1), rows.get(index));
            book.write(response.getOutputStream());
        }
    }

    private void writeRow(Row row, List<String> values) {
        for (int index = 0; index < values.size(); index++) row.createCell(index).setCellValue(values.get(index));
    }

    private DEException invalid() {
        return DEException.of(ErrorCategory.VALIDATION, "i18n_error_invalid_parameter");
    }

    private record ImportRow(int number, UserCreator creator) {}
    private record Report(Long owner, long expiresAt, List<List<String>> rows) {}
}
