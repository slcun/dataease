package io.dataease.system.manage;

import io.dataease.api.permissions.apikey.api.ApiKeyApi;
import io.dataease.api.permissions.apikey.dto.ApikeyEnableEditor;
import io.dataease.api.permissions.apikey.vo.ApiKeyVO;
import io.dataease.exception.DEException;
import io.dataease.exception.ErrorCategory;
import io.dataease.permission.util.V3UserUtil;
import io.dataease.system.dao.auto.entity.SysApiKey;
import io.dataease.system.dao.auto.mapper.SysApiKeyRepository;
import io.dataease.utils.IDUtils;
import jakarta.annotation.Resource;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.List;

/**
 * 系统 API Key 管理。API Key 具有当前账户的完全权限，仅限本人查看和操作。
 * accessKey 为 16 字节（AES IV），accessSecret 为 32 字节（AES key），与官方文档示例一致。
 */
@RestController
@RequestMapping("/apikey")
public class InternalApiKeyServer implements ApiKeyApi {

    private static final int MAX_KEYS = 5;
    private static final SecureRandom RANDOM = new SecureRandom();

    @Resource
    private SysApiKeyRepository keys;

    @Override
    @Transactional
    public void generate() {
        Long uid = currentUid();
        if (keys.countByUid(uid) >= MAX_KEYS) {
            // 前端 createLimit() 同样限制 5 个；这里用已有公共 key，避免显示未翻译的 key。
            throw DEException.of(ErrorCategory.VALIDATION, "i18n_error_invalid_parameter");
        }
        SysApiKey entity = new SysApiKey();
        entity.setId(IDUtils.snowID());
        entity.setUid(uid);
        // 8 字节 -> 16 位 hex（AES IV 必须 16 字节）
        entity.setAccessKey(randomHex(8));
        // 16 字节 -> 32 位 hex（AES key 必须 16/24/32 字节）
        entity.setAccessSecret(randomHex(16));
        entity.setEnable(true);
        entity.setCreateTime(System.currentTimeMillis());
        keys.save(entity);
    }

    @Override
    public List<ApiKeyVO> query() {
        return keys.findAllByUidOrderByCreateTimeDesc(currentUid()).stream().map(this::toVO).toList();
    }

    @Override
    @Transactional
    public void switchEnable(ApikeyEnableEditor editor) {
        if (editor == null || editor.getId() == null) return;
        SysApiKey entity = owned(editor.getId());
        if (editor.getEnable() != null) entity.setEnable(editor.getEnable());
        keys.save(entity);
    }

    @Override
    @Transactional
    public void delete(Long id) {
        keys.delete(owned(id));
    }

    private SysApiKey owned(Long id) {
        Long uid = currentUid();
        SysApiKey entity = keys.findById(id).orElseThrow(() ->
                DEException.of(ErrorCategory.VALIDATION, "i18n_error_invalid_parameter"));
        if (!uid.equals(entity.getUid())) throw InternalManagementAccess.forbidden();
        return entity;
    }

    private Long currentUid() {
        Long uid = V3UserUtil.getUid();
        if (uid == null) throw InternalManagementAccess.forbidden();
        return uid;
    }

    private ApiKeyVO toVO(SysApiKey entity) {
        ApiKeyVO vo = new ApiKeyVO();
        vo.setId(entity.getId());
        vo.setAccessKey(entity.getAccessKey());
        vo.setAccessSecret(entity.getAccessSecret());
        vo.setEnable(entity.getEnable());
        vo.setCreateTime(entity.getCreateTime());
        return vo;
    }

    private static String randomHex(int bytes) {
        byte[] buffer = new byte[bytes];
        RANDOM.nextBytes(buffer);
        return HexFormat.of().formatHex(buffer);
    }
}
