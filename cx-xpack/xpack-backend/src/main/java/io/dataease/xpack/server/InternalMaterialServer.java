package io.dataease.xpack.server;

import io.dataease.api.material.MaterialApi;
import io.dataease.api.material.MaterialLifecycle;
import io.dataease.api.material.MaterialResourceAccess;
import io.dataease.api.material.dto.MaterialBundleRequest;
import io.dataease.api.material.dto.MaterialCategoryRequest;
import io.dataease.api.material.dto.MaterialContext;
import io.dataease.api.material.dto.MaterialQuery;
import io.dataease.api.material.dto.MaterialUpdateRequest;
import io.dataease.api.material.vo.MaterialBundle;
import io.dataease.api.material.vo.MaterialBundleEntry;
import io.dataease.api.material.vo.MaterialCapabilities;
import io.dataease.api.material.vo.MaterialCategoryVO;
import io.dataease.api.material.vo.MaterialVO;
import io.dataease.exception.DEException;
import io.dataease.exception.ErrorCategory;
import io.dataease.exception.ErrorResponses;
import io.dataease.permission.util.V3UserUtil;
import io.dataease.result.PageResult;
import io.dataease.system.manage.InternalManagementAccess;
import io.dataease.system.manage.InternalPermissionManage;
import io.dataease.utils.IDUtils;
import io.dataease.utils.ImageContentGuard;
import io.dataease.utils.MaterialReferences;
import io.dataease.utils.ServletUtils;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@RestController
@RequestMapping("/material")
@Transactional(readOnly = true)
public class InternalMaterialServer implements MaterialApi, MaterialLifecycle {
    private static final Set<String> FORMATS = Set.of("png", "jpg", "gif", "svg");
    private static final String FIELDS = "id, name, format, byte_size, category_id";
    private static final long MAX_EXPORT_BYTES = 200L * 1024 * 1024;
    private final JdbcTemplate jdbc;
    private final InternalManagementAccess management;
    private final InternalPermissionManage permissions;
    private final MaterialResourceAccess resources;

    public InternalMaterialServer(JdbcTemplate jdbc, InternalManagementAccess management,
                                  InternalPermissionManage permissions, MaterialResourceAccess resources) {
        this.jdbc = jdbc;
        this.management = management;
        this.permissions = permissions;
        this.resources = resources;
    }

    @Override
    public MaterialCapabilities capabilities() {
        return new MaterialCapabilities(management.canManageSystem(), isLibraryUser());
    }

    @Override
    public PageResult<MaterialVO> pager(int page, int size, MaterialQuery request) {
        requireManager();
        return page(page, size, request);
    }

    @Override
    public PageResult<MaterialVO> select(int page, int size, MaterialQuery request) {
        requireEditor(request);
        return page(page, size, request);
    }

    private PageResult<MaterialVO> page(int page, int size, MaterialQuery query) {
        if (page < 1 || size < 1 || size > 100) throw invalid();
        var pageable = PageRequest.of(page - 1, size);
        var filter = filter(query, true);
        Long total = jdbc.queryForObject("select count(*) from cx_material_asset" + filter.where(),
                Long.class, filter.args().toArray());
        if (total == null || pageable.getOffset() >= total) {
            return new PageResult<>(List.of(), total == null ? 0L : total, pageable);
        }
        List<Object> pageArgs = new ArrayList<>(filter.args());
        pageArgs.add(pageable.getOffset());
        pageArgs.add(pageable.getOffset() + size);
        var rows = jdbc.query("select " + FIELDS + " from (select " + FIELDS
                        + ", row_number() over (order by id desc) as asset_rank from cx_material_asset"
                        + filter.where() + ") ranked where asset_rank > ? and asset_rank <= ? order by asset_rank",
                (rs, row) -> material(rs.getLong(1), rs.getString(2), rs.getString(3),
                        rs.getLong(4), rs.getLong(5)), pageArgs.toArray());
        return new PageResult<>(rows, total, pageable);
    }

    @Override
    public List<MaterialCategoryVO> categories(MaterialQuery request) {
        if (request.isManagement()) requireManager();
        else requireEditor(request);
        var filter = filter(request, false);
        return jdbc.query("select c.id, c.name, coalesce(a.total, 0) as total from cx_material_category c "
                        + "left join (select category_id, count(*) as total from cx_material_asset"
                        + filter.where() + " group by category_id) a on c.id = a.category_id order by c.id",
                (rs, row) -> new MaterialCategoryVO(rs.getLong("id"), rs.getString("name"), rs.getLong("total")),
                filter.args().toArray());
    }

    @Override
    @Transactional
    public void saveCategory(MaterialCategoryRequest request) {
        requireManager();
        String name = name(request.getName());
        lockCatalog();
        Long id = request.getId();
        var matches = jdbc.queryForList("select id from cx_material_category where lower(name) = ?",
                Long.class, name.toLowerCase(Locale.ROOT));
        if (matches.stream().anyMatch(existing -> !existing.equals(id))) throw invalid();
        if (id == null) {
            jdbc.update("insert into cx_material_category (id, name) values (?, ?)", IDUtils.snowID(), name);
        } else {
            if (id <= 0 || jdbc.update("update cx_material_category set name = ? where id = ?", name, id) != 1) {
                throw invalid();
            }
        }
    }

    @Override
    @Transactional
    public void deleteCategory(Long id) {
        requireManager();
        if (id == null || id <= 0) throw invalid();
        lockCatalog();
        jdbc.update("update cx_material_asset set category_id = 0 where category_id = ?", id);
        if (jdbc.update("delete from cx_material_category where id = ?", id) != 1) throw missing();
    }

    @Override
    @Transactional
    public MaterialVO upload(MultipartFile file, Long categoryId, String name) {
        requireManager();
        if (file == null || file.isEmpty() || file.getSize() > ImageContentGuard.MAX_BYTES) throw invalid();
        String filename = file.getOriginalFilename();
        if (!ImageContentGuard.allowedExtension(filename)) throw invalid();
        String format = filename.substring(filename.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        if ("jpeg".equals(format)) format = "jpg";
        String label = name(name == null || name.isBlank() ? filename : name);
        byte[] content;
        try {
            content = file.getBytes();
            ImageContentGuard.validateMaterial(filename, content);
        } catch (Exception e) {
            throw invalid();
        }
        lockCatalog();
        long category = category(categoryId);
        long id = IDUtils.snowID();
        jdbc.update("insert into cx_material_asset (id, name, format, byte_size, category_id, retired, image_bytes)"
                + " values (?, ?, ?, ?, ?, ?, ?)", id, label, format, (long) content.length, category, false, content);
        return material(id, label, format, content.length, category);
    }

    @Override
    @Transactional
    public void update(MaterialUpdateRequest request) {
        requireManager();
        lockCatalog();
        var existing = metadata(request.getId());
        String label = request.getName() == null ? existing.getName() : name(request.getName());
        long category = request.isMoveCategory() ? category(request.getCategoryId()) : existing.getCategoryId();
        if (jdbc.update("update cx_material_asset set name = ?, category_id = ? where id = ? and retired = false",
                label, category, request.getId()) != 1) throw missing();
    }

    @Override
    @Transactional
    public void delete(Long id) {
        requireManager();
        lockCatalog();
        metadata(id);
        if (resources.isReferenced(id)) {
            throw DEException.of(ErrorCategory.CONFLICT, "i18n_menu.cx-material-in-use");
        }
        // Keep the bytes available to a dashboard saved concurrently with retirement.
        jdbc.update("update cx_material_asset set retired = true where id = ?", id);
    }

    @Override
    public ResponseEntity<ByteArrayResource> content(Long id, MaterialContext context) {
        requireContentAccess(id, context);
        return response(metadata(id), bytes(id), false);
    }

    @Override
    public ResponseEntity<ByteArrayResource> download(Long id) {
        requireManager();
        return response(metadata(id), bytes(id), true);
    }

    @Override
    public MaterialBundle export(MaterialBundleRequest request) {
        requireResourceIdentity(request);
        Set<Long> allowed = resources.authorizeExport(request);
        Set<Long> ids;
        try {
            ids = MaterialReferences.collect(request.getCanvasStyleData(), request.getComponentData());
        } catch (IllegalArgumentException e) {
            throw invalid();
        }
        if (ids.size() > 200) throw invalid();
        if (!allowed.containsAll(ids)) requireEditor(request);
        var bundle = new MaterialBundle();
        long totalBytes = 0;
        for (Long id : ids) {
            var material = metadata(id);
            totalBytes += material.getSize();
            if (totalBytes > MAX_EXPORT_BYTES) throw invalid();
            String reference = "material-file://" + (bundle.getFiles().size() + 1);
            var entry = new MaterialBundleEntry();
            entry.setReference(reference);
            entry.setName(material.getName());
            entry.setFormat(material.getFormat());
            entry.setContent(Base64.getEncoder().encodeToString(bytes(id)));
            bundle.getReferenceMap().put(material.getReference(), reference);
            bundle.getFiles().add(entry);
        }
        return bundle;
    }

    @Override
    public void lock() {
        // Reference checks acquire the catalogue lock only when a save contains material IDs.
    }

    @Override
    public void reconcile(String ownerType, String ownerId, Set<Long> ids) {
        if (ids.isEmpty()) return;
        lockCatalog();
        for (Long id : ids) metadata(id);
    }

    @Override
    public void release(String ownerType, String ownerId) {
        // References are read from persisted resource documents.
    }

    @Override
    public void inherit(Set<Long> ids, Runnable action) {
        // The library is shared by authorized designers, without per-user pending uploads.
        action.run();
    }

    private void requireContentAccess(Long id, MaterialContext context) {
        requireResourceIdentity(context);
        if (isLibraryUser()) {
            if (management.canManageSystem() && context.getResourceId() == null
                    && context.getTemplateId() == null) return;
            try {
                requireEditor(context);
                return;
            } catch (DEException e) {
                if (ErrorResponses.category(e) != ErrorCategory.FORBIDDEN) throw e;
            }
        }
        if (!resources.authorize(context, false).contains(id)) throw denied();
    }

    private void requireResourceIdentity(MaterialContext context) {
        if (context == null || ServletUtils.isEmbeddedRequest()
                || (V3UserUtil.getLink() == null && !isLibraryUser())) throw denied();
    }

    private void requireEditor(MaterialContext context) {
        if (!isLibraryUser() || context == null) throw denied();
        resources.authorize(context, true);
    }

    private boolean isLibraryUser() {
        return V3UserUtil.getLink() == null && !ServletUtils.isEmbeddedRequest()
                && permissions.isActiveUser(V3UserUtil.getUid());
    }

    private void requireManager() {
        if (!isLibraryUser()) throw denied();
        management.requireAdministrator();
    }

    private void lockCatalog() {
        jdbc.queryForObject("select id from cx_material_category where id = 0 for update", Long.class);
    }

    private long category(Long id) {
        long value = id == null ? 0L : id;
        if (jdbc.queryForList("select id from cx_material_category where id = ?", Long.class, value).isEmpty()) {
            throw invalid();
        }
        return value;
    }

    private MaterialVO metadata(Long id) {
        return jdbc.query("select " + FIELDS + " from cx_material_asset where id = ?",
                        (rs, row) -> material(rs.getLong(1), rs.getString(2), rs.getString(3),
                                rs.getLong(4), rs.getLong(5)), id)
                .stream().findFirst().orElseThrow(this::missing);
    }

    private byte[] bytes(Long id) {
        return jdbc.query("select image_bytes from cx_material_asset where id = ?",
                        (rs, row) -> rs.getBytes(1), id).stream().findFirst().orElseThrow(this::missing);
    }

    private MaterialVO material(long id, String name, String format, long size, long category) {
        var result = new MaterialVO();
        result.setId(id);
        result.setName(name);
        result.setFormat(format);
        result.setSize(size);
        result.setCategoryId(category);
        result.setReference(MaterialReferences.PREFIX + id);
        return result;
    }

    private Filter filter(MaterialQuery request, boolean byCategory) {
        List<String> clauses = new ArrayList<>();
        clauses.add("retired = false");
        List<Object> args = new ArrayList<>();
        if (request.isPreset() && !request.isAllSources()) clauses.add("1 = 0");
        String keyword = request.getKeyword();
        if (keyword != null && !keyword.isBlank()) {
            if (keyword.length() > 255) throw invalid();
            clauses.add("lower(name) like ? escape '!'");
            args.add("%" + keyword.strip().toLowerCase(Locale.ROOT)
                    .replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%");
        }
        String format = request.getFormat();
        if (format != null && !format.isBlank()) {
            if (!FORMATS.contains(format)) throw invalid();
            clauses.add("format = ?");
            args.add(format);
        }
        if (byCategory && request.getCategoryId() != null) {
            clauses.add("category_id = ?");
            args.add(request.getCategoryId());
        }
        return new Filter(" where " + String.join(" and ", clauses), args);
    }

    private ResponseEntity<ByteArrayResource> response(MaterialVO material, byte[] bytes, boolean download) {
        String mediaType = switch (material.getFormat()) {
            case "jpg" -> "image/jpeg";
            case "svg" -> "image/svg+xml";
            default -> "image/" + material.getFormat();
        };
        var builder = ResponseEntity.ok().contentType(MediaType.parseMediaType(mediaType))
                .contentLength(bytes.length).cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "sandbox; default-src 'none'");
        if (download) {
            String filename = material.getName();
            if (!ImageContentGuard.allowedExtension(filename)) filename += "." + material.getFormat();
            builder.header(HttpHeaders.CONTENT_DISPOSITION,
                    ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString());
        }
        return builder.body(new ByteArrayResource(bytes));
    }

    private String name(String input) {
        if (input == null) throw invalid();
        String value = input.strip();
        if (value.isEmpty() || value.length() > 255 || value.contains("..")
                || value.contains("/") || value.contains("\\") || value.chars().anyMatch(Character::isISOControl)) {
            throw invalid();
        }
        return value;
    }

    private DEException denied() {
        return DEException.of(ErrorCategory.FORBIDDEN, "i18n_error_forbidden");
    }

    private DEException invalid() {
        return DEException.of(ErrorCategory.VALIDATION, "i18n_error_invalid_parameter");
    }

    private DEException missing() {
        return DEException.of(ErrorCategory.NOT_FOUND, "i18n_error_not_found");
    }

    private record Filter(String where, List<Object> args) { }
}
