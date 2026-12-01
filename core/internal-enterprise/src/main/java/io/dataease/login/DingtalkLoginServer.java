package io.dataease.login;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTCreator;
import com.auth0.jwt.algorithms.Algorithm;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import io.dataease.api.dingtalk.api.DingtalkApi;
import io.dataease.api.dingtalk.dto.DingtalkChatCheckRequest;
import io.dataease.api.dingtalk.dto.DingtalkEnableEditor;
import io.dataease.api.dingtalk.dto.DingtalkSettingCreator;
import io.dataease.api.dingtalk.dto.DingtalkSignatureInfo;
import io.dataease.api.dingtalk.dto.DingtalkTokenRequest;
import io.dataease.api.dingtalk.dto.SignatureRequest;
import io.dataease.api.dingtalk.vo.DingtalkInfoVO;
import io.dataease.api.lark.vo.LarkGroupVO;
import io.dataease.auth.vo.TokenVO;
import io.dataease.exception.DEException;
import io.dataease.enterprise.spi.EnterpriseSettings;
import io.dataease.system.dao.auto.mapper.SysUserRepository;
import io.dataease.system.dao.auto.entity.SysUser;
import io.dataease.system.manage.InternalUserServer;
import io.dataease.utils.ConfigurationCredentials;
import io.dataease.utils.IDUtils;
import jakarta.annotation.Resource;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/** 钉钉扫码登录与设置。前端链路已存在，这里只补后端实现。 */
@RestController
@RequestMapping("/dingtalk")
public class DingtalkLoginServer implements DingtalkApi {

    private static final String SETTINGS_KEY = "internal.dingtalk.settings";
    private static final String DEFAULT_OAUTH_URL = "https://oapi.dingtalk.com/connect/oauth2/sns_access_token";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Resource
    private EnterpriseSettings enterpriseSettings;

    @Resource
    private InternalUserServer userServer;

    @Resource
    private SysUserRepository userRepository;

    @Resource
    private InternalLoginServer loginServer;

    @Resource
    private InternalPlatformTokenVerifier verifier;

    @Resource
    private InternalAuthConfig internalAuthConfig;

    @Resource
    private Environment environment;

    @Override
    @GetMapping("/info")
    public DingtalkInfoVO info() {
        return maskedInfo();
    }

    @Override
    @GetMapping("/qrinfo")
    public DingtalkInfoVO qrinfo() {
        return maskedInfo();
    }

    @Override
    @PostMapping("/create")
    public void save(@RequestBody DingtalkSettingCreator creator) {
        if (creator == null || creator.getAppKey() == null || creator.getAppSecret() == null
                || creator.getCallBack() == null) {
            DEException.throwException("钉钉配置不完整");
        }
        String stored = enterpriseSettings.find(SETTINGS_KEY).orElse(null);
        JsonNode requested = objectMapper.valueToTree(creator);
        String resolved = stored == null ? requested.toString()
                : ConfigurationCredentials.restore(requested.toString(), stored);
        enterpriseSettings.saveJson(SETTINGS_KEY, resolved);
    }

    @Override
    @PostMapping("/switchEnable")
    public void switchEnable(@RequestBody DingtalkEnableEditor editor) {
        DingtalkSettingCreator creator = rawSettings();
        creator.setEnable(editor.isEnable());
        save(creator);
    }

    @Override
    @PostMapping("/validate")
    public void validate(@RequestBody DingtalkSettingCreator creator) {
        if (creator == null || creator.getAppKey() == null || creator.getAppSecret() == null) {
            DEException.throwException("钉钉 appKey 或 appSecret 为空");
        }
    }

    @Override
    @PostMapping("/token")
    public String dingtalkToken(@RequestBody DingtalkTokenRequest request) {
        String nonce = requestNonce();
        if (request == null || request.getCode() == null || request.getCode().isBlank()) {
            DEException.throwException("钉钉登录 code 为空");
        }
        if (nonce == null || !nonce.matches("[A-Za-z0-9_-]{43}")) {
            DEException.throwException("缺少合法的登录绑定随机数");
        }
        String state = request.getState();
        DingtalkProfile profile = state != null && state.matches("fit2cloud-dingtalk-oauth-[a-f0-9]{48}")
                ? exchangeOAuthCode(request.getCode())
                : new DingtalkProfile(exchangeCode(request.getCode()), null, null, null);
        String userid = profile.userid();
        if (userid == null || userid.isBlank()) {
            DEException.throwException("无法获取钉钉用户身份");
        }
        String nonceHash = sha256Hex(nonce);
        long now = System.currentTimeMillis();
        Algorithm algorithm = Algorithm.HMAC256(internalAuthConfig.tokenSecret());
        JWTCreator.Builder builder = JWT.create()
                .withClaim("purpose", InternalPlatformTokenVerifier.PURPOSE)
                .withClaim("origin", 5)
                .withClaim("sub", userid)
                .withClaim("profile_name", profile.name())
                .withClaim("profile_phone", profile.phone())
                .withClaim("profile_email", profile.email())
                .withClaim("nonce", nonceHash)
                .withIssuedAt(new java.util.Date(now))
                .withExpiresAt(new java.util.Date(now + TimeUnit.MINUTES.toMillis(6)));
        return builder.sign(algorithm);
    }

    @Override
    @PostMapping("/bind")
    public void bind(@RequestBody DingtalkTokenRequest request) {
        DEException.throwException("绑定钉钉账号暂未开放");
    }

    @Override
    @GetMapping("/getGroup")
    public LarkGroupVO getGroup() {
        LarkGroupVO vo = new LarkGroupVO();
        vo.setValid(false);
        return vo;
    }

    @Override
    @PostMapping("/getSignatureInfo")
    public DingtalkSignatureInfo getSignatureInfo(@RequestBody SignatureRequest request) {
        DingtalkSettingCreator settings = rawSettings();
        DingtalkSignatureInfo info = new DingtalkSignatureInfo();
        info.setCorpId(settings.getCorpId());
        info.setAgentId(settings.getAgentId());
        info.setTimeStamp(String.valueOf(System.currentTimeMillis()));
        info.setNonceStr(Base64.getEncoder().encodeToString(IDUtils.snowID().toString().getBytes(StandardCharsets.UTF_8)));
        info.setSignature("");
        return info;
    }

    @Override
    @PostMapping("/checkChat")
    public void checkChat(@RequestBody DingtalkChatCheckRequest request) {
        // 群聊选择不在本次内部改造范围内，保留空实现以维持前端调用链。
    }

    private DingtalkInfoVO maskedInfo() {
        DingtalkSettingCreator settings = rawSettings();
        DingtalkInfoVO vo = new DingtalkInfoVO();
        vo.setCorpId(settings.getCorpId());
        vo.setAgentId(settings.getAgentId());
        vo.setAppKey(settings.getAppKey());
        vo.setAppSecret(ConfigurationCredentials.MASK);
        vo.setCallBack(settings.getCallBack());
        vo.setEnable(Boolean.TRUE.equals(settings.getEnable()));
        vo.setValid(Boolean.TRUE.equals(settings.getValid()));
        vo.setRobotCode(settings.getRobotCode());
        vo.setChatList(settings.getChatList());
        return vo;
    }

    private DingtalkSettingCreator rawSettings() {
        Optional<String> stored = enterpriseSettings.find(SETTINGS_KEY);
        if (stored.isEmpty()) {
            return new DingtalkSettingCreator();
        }
        try {
            return objectMapper.readValue(stored.get(), DingtalkSettingCreator.class);
        } catch (Exception e) {
            return new DingtalkSettingCreator();
        }
    }

    record DingtalkProfile(String userid, String name, String phone, String email) {
    }

    private DingtalkProfile exchangeOAuthCode(String code) {
        DingtalkSettingCreator settings = rawSettings();
        if (!Boolean.TRUE.equals(settings.getEnable()) || !Boolean.TRUE.equals(settings.getValid())) {
            throw DEException.getException("钉钉登录未启用");
        }
        try {
            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
            JsonNode userToken = oauthRequest(client, "https://api.dingtalk.com/v1.0/oauth2/userAccessToken",
                    Map.of("clientId", settings.getAppKey(), "clientSecret", settings.getAppSecret(),
                            "code", code, "grantType", "authorization_code"), null);
            JsonNode user = oauthRequest(client, "https://api.dingtalk.com/v1.0/contact/users/me",
                    null, requiredText(userToken, "accessToken"));
            String unionId = requiredText(user, "unionId");
            String appTokenUrl = "https://oapi.dingtalk.com/gettoken?appkey=" + encode(settings.getAppKey())
                    + "&appsecret=" + encode(settings.getAppSecret());
            String appToken = requiredText(oauthRequest(client, appTokenUrl, null, null), "access_token");
            JsonNode result = oauthRequest(client, "https://oapi.dingtalk.com/topapi/user/getbyunionid?access_token="
                    + encode(appToken), Map.of("unionid", unionId), null);
            String userid = requiredText(result.path("result"), "userid");
            JsonNode directory = MissingNode.getInstance();
            try {
                directory = oauthRequest(client, "https://oapi.dingtalk.com/topapi/v2/user/get?access_token="
                        + encode(appToken), Map.of("userid", userid), null).path("result");
            } catch (java.io.IOException | DEException unavailable) {
                // Directory permissions can limit profile fields without blocking authentication.
            }
            return new DingtalkProfile(userid, profileText(directory.path("name"), user.path("nick")),
                    profileText(directory.path("mobile"), user.path("mobile")),
                    profileText(directory.path("email"), directory.path("org_email"), user.path("email")));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw DEException.getException("钉钉授权请求已中断");
        } catch (Exception failure) {
            throw DEException.getException("钉钉授权验证失败，无法确认企业用户身份");
        }
    }

    private String profileText(JsonNode... fields) {
        for (JsonNode field : fields) {
            String value = field.asText("").trim();
            if (!value.isEmpty()) return value;
        }
        return null;
    }

    private JsonNode oauthRequest(HttpClient client, String url, Map<String, String> body, String token)
            throws java.io.IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10));
        if (token != null) {
            request.header("x-acs-dingtalk-access-token", token);
        }
        if (body != null) {
            request.header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)));
        }
        HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        JsonNode result = objectMapper.readTree(response.body());
        if (response.statusCode() != 200 || result == null || result.path("errcode").asInt(0) != 0) {
            throw DEException.getException("钉钉授权接口请求失败");
        }
        return result;
    }

    private String requiredText(JsonNode result, String field) {
        String value = result.path(field).asText("");
        if (value.isBlank()) {
            throw DEException.getException("钉钉授权响应缺少必要字段");
        }
        return value;
    }

    private String exchangeCode(String code) {
        DingtalkSettingCreator settings = rawSettings();
        String base = environment.getProperty("internal.dingtalk.oauth-url", DEFAULT_OAUTH_URL);
        String url = base + "?appid=" + encode(settings.getAppKey())
                + "&appsecret=" + encode(settings.getAppSecret())
                + "&code=" + encode(code);
        try {
            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
            HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10)).GET().build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            JsonNode body = objectMapper.readTree(response.body());
            String userid = body.path("userid").asText(null);
            if (userid == null || userid.isBlank()) {
                userid = body.path("userInfo").path("userid").asText(null);
            }
            if (userid == null || userid.isBlank()) {
                DEException.throwException("钉钉返回中未包含 userid: " + body.path("errmsg").asText(""));
            }
            return userid;
        } catch (DEException e) {
            throw e;
        } catch (Exception e) {
            DEException.throwException("钉钉身份验证请求失败");
            return null;
        }
    }

    private String requestNonce() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            return attributes.getRequest().getHeader("X-DE-Platform-Nonce");
        }
        return null;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private static String sha256Hex(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("无法计算随机数摘要", e);
        }
    }
}
