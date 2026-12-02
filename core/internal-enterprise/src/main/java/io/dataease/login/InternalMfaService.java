package io.dataease.login;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import io.dataease.api.permissions.login.vo.MfaQrVO;
import io.dataease.auth.vo.MfaItem;
import io.dataease.auth.vo.TokenVO;
import io.dataease.enterprise.spi.EnterpriseSettings;
import io.dataease.exception.DEException;
import io.dataease.exception.ErrorCategory;
import io.dataease.system.dao.auto.entity.SysUser;
import io.dataease.utils.EncryptUtils;
import org.apache.commons.codec.binary.Base32;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

@Service
public class InternalMfaService {
    private static final Duration LIFETIME = Duration.ofMinutes(5);
    private static final int MAX_PENDING = 4096;
    private static final int MAX_ATTEMPTS = 5;
    private final EnterpriseSettings settings;
    private final ObjectMapper mapper;
    private final SecureRandom random = new SecureRandom();
    private final Base32 base32 = new Base32();
    private final Map<String, Challenge> challenges = new HashMap<>();
    private final Map<Long, Enrollment> enrollments = new HashMap<>();
    private final Map<Long, AttemptWindow> loginAttempts = new HashMap<>();

    public InternalMfaService(EnterpriseSettings settings, ObjectMapper mapper) {
        this.settings = settings;
        this.mapper = mapper;
    }

    public synchronized boolean isBound(Long uid) {
        return read(uid).secret() != null;
    }

    public synchronized TokenVO challenge(Long uid) {
        if (!isBound(uid)) return null;
        Instant now = Instant.now();
        challenges.values().removeIf(challenge -> !challenge.expires().isAfter(now));
        if (challenges.size() >= MAX_PENDING) throw invalid();
        String key = Base64.getUrlEncoder().withoutPadding().encodeToString(random.generateSeed(32));
        challenges.put(key, new Challenge(uid, now.plus(LIFETIME), MAX_ATTEMPTS));
        MfaItem mfa = new MfaItem();
        mfa.setUid(uid);
        mfa.setChallenge(key);
        mfa.setEnabled(true);
        mfa.setReady(true);
        TokenVO response = new TokenVO();
        response.setMfa(mfa);
        return response;
    }

    public synchronized void verifyChallenge(Long uid, String key, String code) {
        Challenge challenge = challenges.get(key);
        if (challenge == null || !Objects.equals(uid, challenge.uid()) || !challenge.expires().isAfter(Instant.now())) {
            throw invalid();
        }
        Instant now = Instant.now();
        loginAttempts.values().removeIf(window -> !window.expires().isAfter(now));
        AttemptWindow window = loginAttempts.getOrDefault(uid, new AttemptWindow(now.plus(LIFETIME), 0));
        if (window.count() >= MAX_ATTEMPTS) throw invalid();
        loginAttempts.put(uid, new AttemptWindow(window.expires(), window.count() + 1));
        if (challenge.attempts() <= 1) challenges.remove(key);
        else challenges.put(key, new Challenge(uid, challenge.expires(), challenge.attempts() - 1));
        Secret state = read(uid);
        long counter = verify(state.secret(), code, state.lastCounter());
        write(uid, new Secret(state.secret(), counter));
        challenges.remove(key);
        loginAttempts.remove(uid);
    }

    public synchronized MfaQrVO enroll(SysUser user) {
        Long uid = user.getId();
        if (isBound(uid)) throw invalid();
        Instant now = Instant.now();
        enrollments.values().removeIf(enrollment -> !enrollment.expires().isAfter(now));
        if (enrollments.size() >= MAX_PENDING && !enrollments.containsKey(uid)) throw invalid();
        String secret = base32.encodeToString(random.generateSeed(20)).replace("=", "");
        enrollments.put(uid, new Enrollment(secret, now.plus(LIFETIME), MAX_ATTEMPTS));
        String label = URLEncoder.encode("DataEase:" + user.getAccount(), StandardCharsets.UTF_8).replace("+", "%20");
        String url = "otpauth://totp/" + label + "?secret=" + secret + "&issuer=DataEase";
        try (var image = new ByteArrayOutputStream()) {
            var matrix = new MultiFormatWriter().encode(url, BarcodeFormat.QR_CODE, 240, 240);
            MatrixToImageWriter.writeToStream(matrix, "PNG", image);
            MfaQrVO qr = new MfaQrVO();
            qr.setImg("data:image/png;base64," + Base64.getEncoder().encodeToString(image.toByteArray()));
            return qr;
        } catch (Exception failure) {
            enrollments.remove(uid);
            throw DEException.of(ErrorCategory.INTERNAL, "i18n_error_internal");
        }
    }

    public synchronized void bind(Long uid, String code) {
        Enrollment pending = enrollments.get(uid);
        if (isBound(uid) || pending == null || !pending.expires().isAfter(Instant.now())) throw invalid();
        if (pending.attempts() <= 1) enrollments.remove(uid);
        else enrollments.put(uid, new Enrollment(pending.secret(), pending.expires(), pending.attempts() - 1));
        long counter = verify(pending.secret(), code, -1);
        write(uid, new Secret(pending.secret(), counter));
        enrollments.remove(uid);
    }

    public synchronized void unbind(Long uid, String code) {
        Secret state = read(uid);
        verify(state.secret(), code, state.lastCounter());
        reset(uid);
    }

    public synchronized void reset(Long uid) {
        write(uid, new Secret(null, -1));
        enrollments.remove(uid);
        challenges.values().removeIf(challenge -> Objects.equals(uid, challenge.uid()));
        loginAttempts.remove(uid);
    }

    private Secret read(Long uid) {
        try {
            var stored = settings.find("internal.mfa." + uid);
            if (stored.isEmpty()) return new Secret(null, -1);
            Secret encoded = mapper.readValue(stored.get(), Secret.class);
            if (encoded.secret() == null) return encoded;
            String secret = EncryptUtils.tryDecryptWithCurrentKey(encoded.secret());
            if (secret == null) throw DEException.of(ErrorCategory.INTERNAL, "i18n_error_internal");
            return new Secret(secret, encoded.lastCounter());
        } catch (JsonProcessingException e) {
            throw DEException.of(ErrorCategory.INTERNAL, "i18n_error_internal");
        }
    }

    private void write(Long uid, Secret state) {
        try {
            String cipher = state.secret() == null ? null : (String) EncryptUtils.aesEncrypt(state.secret());
            settings.saveJson("internal.mfa." + uid, mapper.writeValueAsString(new Secret(cipher, state.lastCounter())));
        } catch (JsonProcessingException e) {
            throw DEException.of(ErrorCategory.INTERNAL, "i18n_error_internal");
        }
    }

    private long verify(String secret, String code, long lastCounter) {
        if (secret == null || code == null || !code.matches("[0-9]{6}")) throw invalid();
        long now = Instant.now().getEpochSecond() / 30;
        for (long counter = now - 1; counter <= now + 1; counter++) {
            if (counter > lastCounter && MessageDigest.isEqual(code.getBytes(StandardCharsets.US_ASCII),
                    totp(secret, counter).getBytes(StandardCharsets.US_ASCII))) return counter;
        }
        throw invalid();
    }

    private String totp(String secret, long counter) {
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(base32.decode(secret), "HmacSHA1"));
            byte[] result = mac.doFinal(ByteBuffer.allocate(Long.BYTES).putLong(counter).array());
            int offset = result[result.length - 1] & 15;
            int binary = ByteBuffer.wrap(result, offset, Integer.BYTES).getInt() & Integer.MAX_VALUE;
            return String.format(java.util.Locale.ROOT, "%06d", binary % 1_000_000);
        } catch (java.security.GeneralSecurityException e) {
            throw DEException.of(ErrorCategory.INTERNAL, "i18n_error_internal");
        }
    }

    private DEException invalid() {
        return DEException.of(ErrorCategory.VALIDATION, "i18n_error_invalid_parameter");
    }

    private record Secret(String secret, long lastCounter) {}
    private record Challenge(Long uid, Instant expires, int attempts) {}
    private record Enrollment(String secret, Instant expires, int attempts) {}
    private record AttemptWindow(Instant expires, int count) {}
}
