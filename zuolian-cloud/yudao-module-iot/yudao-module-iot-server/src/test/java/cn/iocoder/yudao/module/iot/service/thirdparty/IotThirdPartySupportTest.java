package cn.iocoder.yudao.module.iot.service.thirdparty;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.*;

class IotThirdPartySupportTest {
    @Test
    void passwordUsesRandomizedAuthenticatedEncryption() {
        var c = new IotThirdPartySecretCodec();
        ReflectionTestUtils.setField(c, "key", Base64.getEncoder().encodeToString(new byte[32]));
        String a = c.encrypt("private-password"), b = c.encrypt("private-password");
        assertThat(a).isNotEqualTo(b).doesNotContain("private-password");
        assertThat(c.decrypt(a)).isEqualTo("private-password");
        ReflectionTestUtils.setField(c, "key", Base64.getEncoder().encodeToString(new byte[24]));
        assertThatThrownBy(() -> c.decrypt(a)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void explicitDeviceScopeRejectsWildcardAndAcceptsNewlines() {
        assertThat(
                        IotThirdPartyConnectionService.devices(
                                "612219200275,612219200223\n612219200275"))
                .containsExactly("612219200275", "612219200223");
        assertThatThrownBy(() -> IotThirdPartyConnectionService.devices("#"))
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> IotThirdPartyConnectionService.devices("a/+"))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    void missingKeyCannotSilentlyStorePlaintext() {
        assertThatThrownBy(() -> new IotThirdPartySecretCodec().encrypt("secret"))
                .isInstanceOf(IllegalStateException.class);
    }
}
