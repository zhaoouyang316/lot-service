package cn.iocoder.yudao.module.guard;

import cn.iocoder.yudao.module.guard.api.integration.GuardIntegrationApiImpl;
import cn.iocoder.yudao.module.guard.controller.admin.integration.GuardIntegrationController;
import cn.iocoder.yudao.module.guard.service.integration.GuardIntegrationService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class GuardDiagnosticsExposureTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(GuardIntegrationService.class, () -> mock(GuardIntegrationService.class))
            .withUserConfiguration(DiagnosticsConfiguration.class);

    @Test void diagnosticHttpAndRpcControllersAreAbsentByDefault() {
        runner.run(context -> {
            assertThat(context).doesNotHaveBean(GuardIntegrationController.class);
            assertThat(context).doesNotHaveBean(GuardIntegrationApiImpl.class);
            verifyNoInteractions(context.getBean(GuardIntegrationService.class));
        });
    }

    @Test void futureHttpAccessRequiresAnExplicitOptIn() {
        runner.withPropertyValues("guard.diagnostics.http-enabled=true").run(context -> {
            assertThat(context).hasSingleBean(GuardIntegrationController.class);
            assertThat(context).hasSingleBean(GuardIntegrationApiImpl.class);
            verifyNoInteractions(context.getBean(GuardIntegrationService.class));
        });
    }

    @TestConfiguration(proxyBeanMethods = false)
    @Import({GuardIntegrationController.class, GuardIntegrationApiImpl.class})
    static class DiagnosticsConfiguration { }
}
