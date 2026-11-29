package com.campus.trade.identity;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;

import javax.crypto.*;
import javax.crypto.spec.*;

/** 随机 IV 分开每次加密；学号使用独立用途的 HMAC 索引，支持唯一性和等值查询。 */
@Component
public class PrivateFields {
    private final SecretKeySpec aes;
    private final SecretKeySpec indexKey;
    private final SecureRandom random = new SecureRandom();

    public PrivateFields(@Value("${app.identity-key}") String encoded)
            throws GeneralSecurityException {
        byte[] root = Base64.getDecoder().decode(encoded);
        if (root.length != 32) throw new IllegalArgumentException("身份字段密钥须为 32 字节");
        Mac derive = Mac.getInstance("HmacSHA256");
        derive.init(new SecretKeySpec(root, "HmacSHA256"));
        aes = new SecretKeySpec(derive.doFinal(bytes("campus-private-fields-v1")), "AES");
        indexKey =
                new SecretKeySpec(derive.doFinal(bytes("campus-student-index-v1")), "HmacSHA256");
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    public String index(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(indexKey);
            return HexFormat.of().formatHex(mac.doFinal(bytes(value)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    public String encrypt(String value) {
        if (value == null) return null;
        try {
            byte[] iv = new byte[12];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, aes, new GCMParameterSpec(128, iv));
            return Base64.getEncoder().encodeToString(iv)
                    + "."
                    + Base64.getEncoder().encodeToString(cipher.doFinal(bytes(value)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    public String decrypt(String value) {
        if (value == null) return null;
        try {
            String[] parts = value.split("\\.", 2);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(
                    Cipher.DECRYPT_MODE,
                    aes,
                    new GCMParameterSpec(128, Base64.getDecoder().decode(parts[0])));
            return new String(
                    cipher.doFinal(Base64.getDecoder().decode(parts[1])), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | RuntimeException e) {
            throw new IllegalStateException("身份字段解密失败", e);
        }
    }
}
