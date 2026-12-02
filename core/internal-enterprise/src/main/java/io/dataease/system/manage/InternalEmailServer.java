package io.dataease.system.manage;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.dataease.api.email.EmailApi;
import io.dataease.api.system.vo.SettingItemVO;
import io.dataease.enterprise.spi.EnterpriseSettings;
import io.dataease.exception.DEException;
import io.dataease.exception.ErrorCategory;
import io.dataease.utils.ConfigurationCredentials;
import io.dataease.utils.EncryptUtils;
import jakarta.mail.Message;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

@RestController
@RequestMapping("/email")
public class InternalEmailServer implements EmailApi {
    private static final String STORAGE_KEY = "internal.email.settings";
    private static final String PASSWORD = "email.pwd";
    private static final Set<String> KEYS = Set.of("email.host", "email.port", "email.account",
            PASSWORD, "email.from", "email.reci", "email.ssl", "email.tsl");
    private final EnterpriseSettings settings;
    private final InternalManagementAccess access;
    private final ObjectMapper mapper;

    public InternalEmailServer(EnterpriseSettings settings, InternalManagementAccess access, ObjectMapper mapper) {
        this.settings = settings;
        this.access = access;
        this.mapper = mapper;
    }

    @Override
    public List<SettingItemVO> queryEmailSetting() {
        access.requireAdministrator();
        return stored().values().stream().peek(item -> {
            if (PASSWORD.equals(item.getPkey()) && item.getPval() != null && !item.getPval().isBlank()) {
                item.setPval(ConfigurationCredentials.MASK);
            }
        }).toList();
    }

    @Override
    public void saveEmailSetting(List<SettingItemVO> items) {
        access.requireAdministrator();
        Map<String, SettingItemVO> merged = merge(items);
        validateConfig(merged);
        try {
            settings.saveJson(STORAGE_KEY, mapper.writeValueAsString(merged));
        } catch (IOException e) {
            throw DEException.of(ErrorCategory.INTERNAL, "i18n_error_internal");
        }
    }

    @Override
    public void validate(List<SettingItemVO> items) {
        access.requireAdministrator();
        Map<String, SettingItemVO> config = merge(items);
        int port = validateConfig(config);
        String account = value(config, "email.account");
        String encrypted = value(config, PASSWORD);
        Properties properties = new Properties();
        properties.setProperty("mail.smtp.ssl.enable", value(config, "email.ssl"));
        properties.setProperty("mail.smtp.starttls.enable", value(config, "email.tsl"));
        properties.setProperty("mail.smtp.starttls.required", value(config, "email.tsl"));
        properties.setProperty("mail.smtp.ssl.checkserveridentity", "true");
        properties.setProperty("mail.smtp.auth", Boolean.toString(!account.isBlank()));
        properties.setProperty("mail.smtp.connectiontimeout", "5000");
        properties.setProperty("mail.smtp.timeout", "10000");
        properties.setProperty("mail.smtp.writetimeout", "10000");
        Session session = Session.getInstance(properties);
        try {
            MimeMessage message = new MimeMessage(session);
            message.setFrom(new InternetAddress(value(config, "email.from"), true));
            message.setRecipients(Message.RecipientType.TO, InternetAddress.parse(value(config, "email.reci"), true));
            message.setSubject("DataEase SMTP test", "UTF-8");
            message.setText("DataEase SMTP configuration check.", "UTF-8");
            message.saveChanges();
            try (Transport transport = session.getTransport("smtp")) {
                String password = encrypted.isEmpty() ? null : EncryptUtils.tryDecryptWithCurrentKey(encrypted);
                if (!encrypted.isEmpty() && password == null) throw invalid();
                transport.connect(value(config, "email.host"), port, account.isBlank() ? null : account, password);
                transport.sendMessage(message, message.getAllRecipients());
            }
        } catch (Exception e) {
            throw DEException.of(ErrorCategory.UPSTREAM, "i18n_error_internal");
        }
    }

    private Map<String, SettingItemVO> stored() {
        try {
            var raw = settings.find(STORAGE_KEY);
            return raw.isEmpty() ? new LinkedHashMap<>()
                    : mapper.readValue(raw.get(), new TypeReference<LinkedHashMap<String, SettingItemVO>>() {});
        } catch (IOException e) {
            throw DEException.of(ErrorCategory.INTERNAL, "i18n_error_internal");
        }
    }

    private Map<String, SettingItemVO> merge(List<SettingItemVO> items) {
        Map<String, SettingItemVO> result = stored();
        if (items == null) return result;
        for (SettingItemVO item : items) {
            if (item == null || !KEYS.contains(item.getPkey())) throw invalid();
            if (PASSWORD.equals(item.getPkey())) {
                if (ConfigurationCredentials.MASK.equals(item.getPval())) continue;
                if (item.getPval() != null && !item.getPval().isEmpty()) {
                    item.setPval((String) EncryptUtils.aesEncrypt(item.getPval()));
                }
            }
            result.put(item.getPkey(), item);
        }
        return result;
    }

    private int validateConfig(Map<String, SettingItemVO> config) {
        try {
            int port = Integer.parseInt(value(config, "email.port"));
            if (port < 1 || port > 65535 || value(config, "email.host").isBlank()
                    || Boolean.parseBoolean(value(config, "email.ssl")) && Boolean.parseBoolean(value(config, "email.tsl"))
                    || InternetAddress.parse(value(config, "email.reci"), true).length == 0) {
                throw invalid();
            }
            new InternetAddress(value(config, "email.from"), true).validate();
            return port;
        } catch (jakarta.mail.internet.AddressException | NumberFormatException invalid) {
            throw invalid();
        }
    }

    private String value(Map<String, SettingItemVO> values, String key) {
        SettingItemVO item = values.get(key);
        return item == null || item.getPval() == null ? "" : item.getPval();
    }

    private DEException invalid() {
        return DEException.of(ErrorCategory.VALIDATION, "i18n_error_invalid_parameter");
    }
}
