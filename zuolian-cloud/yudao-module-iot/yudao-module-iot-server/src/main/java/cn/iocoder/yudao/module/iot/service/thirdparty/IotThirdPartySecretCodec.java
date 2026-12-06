package cn.iocoder.yudao.module.iot.service.thirdparty;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.*;

@Component
public class IotThirdPartySecretCodec {
    @Value("${yudao.iot.third-party.encryption-key:}")
    private String key;

    public String encrypt(String plain) {
        try {
            byte[] iv = new byte[12];
            new SecureRandom().nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key(), new GCMParameterSpec(128, iv));
            return Base64.getEncoder().encodeToString(iv)
                    + ":"
                    + Base64.getEncoder()
                            .encodeToString(
                                    cipher.doFinal(
                                            plain.getBytes(
                                                    java.nio.charset.StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("三方连接加密失败，请检查私有加密主密钥配置");
        }
    }

    public String decrypt(String value) {
        try {
            String[] parts = value.split(":", 2);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(
                    Cipher.DECRYPT_MODE,
                    key(),
                    new GCMParameterSpec(128, Base64.getDecoder().decode(parts[0])));
            return new String(
                    cipher.doFinal(Base64.getDecoder().decode(parts[1])),
                    java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("三方连接解密失败，请检查加密主密钥是否匹配");
        }
    }

    private SecretKeySpec key() {
        byte[] b = Base64.getDecoder().decode(key);
        if (b.length != 32) throw new IllegalStateException();
        return new SecretKeySpec(b, "AES");
    }
}
