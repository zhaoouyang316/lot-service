package cn.iocoder.yudao.module.iot.service.thirdparty;

import cn.iocoder.yudao.module.iot.api.guard.*;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import cn.iocoder.yudao.module.iot.service.device.property.IotDevicePropertyService;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import org.junit.jupiter.api.*;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Actual Spring MVC interface mapping + service-key/tenant boundary, no live infrastructure. */
class IotGuardDeviceApiTest {
    MockMvc mvc;IotDeviceMapper devices;IotThirdPartySubscriptionService subscriptions;final String key="test-only-internal-key-with-32-chars";
    @RestControllerAdvice static class Errors {
        @ExceptionHandler(RuntimeException.class) CommonResult<?> error(RuntimeException failure) {
            // Same direct/nested ServiceException behavior as framework GlobalExceptionHandler.
            Throwable cause=failure instanceof ServiceException?failure:failure.getCause();
            if(cause instanceof ServiceException ex) return CommonResult.error(ex.getCode(),ex.getMessage());
            throw failure;
        }
    }
    @BeforeEach void setup() {
        var api=new IotGuardDeviceApiImpl();devices=mock(IotDeviceMapper.class);
        ReflectionTestUtils.setField(api,"devices",devices);
        subscriptions=mock(IotThirdPartySubscriptionService.class);
        ReflectionTestUtils.setField(api,"subscriptions",subscriptions);
        ReflectionTestUtils.setField(api,"properties",mock(IotDevicePropertyService.class));
        ReflectionTestUtils.setField(api,"monitoring",mock(IotThirdPartyMonitoringService.class));
        ReflectionTestUtils.setField(api,"environment",new MockEnvironment().withProperty("yudao.iot.guard-service-key",key));
        mvc=MockMvcBuilders.standaloneSetup(api).setControllerAdvice(new Errors()).build();
        TenantContextHolder.clear();
    }
    @AfterEach void clear() {TenantContextHolder.clear();}
    @Test void subscriptionUsesSameTenantAndKeyBoundaryOverHttp() throws Exception {
        when(subscriptions.ensure(99L)).thenAnswer(call->{
            assertThat(TenantContextHolder.getRequiredTenantId()).isEqualTo(1L);
            return new IotGuardDeviceApi.Subscription(99L,5L,true,"PENDING");
        });
        mvc.perform(post(IotGuardDeviceApi.PREFIX+"/ensure-subscription").header("X-Guard-Service-Key",key)
            .header("tenant-id","1").contentType("application/json").content("99"))
            .andExpect(jsonPath("$.code").value(0)).andExpect(jsonPath("$.data.state").value("PENDING"));
        assertThat(TenantContextHolder.getTenantId()).isNull();
        mvc.perform(post(IotGuardDeviceApi.PREFIX+"/ensure-subscription").header("X-Guard-Service-Key","wrong")
            .header("tenant-id","1").contentType("application/json").content("99"))
            .andExpect(jsonPath("$.code").value(403));
        verify(subscriptions,times(1)).ensure(99L);
    }
    @Test void wrongServiceKeyCannotReadEvenWithTenantHeader() throws Exception {
        mvc.perform(post(IotGuardDeviceApi.PREFIX+"/snapshots").header("X-Guard-Service-Key","wrong").header("tenant-id","1").contentType("application/json").content("[90]"))
            .andExpect(jsonPath("$.code").value(403));
        verifyNoInteractions(devices);
    }
    @Test void trustedBackgroundCallSetsAndRestoresTenantContext() throws Exception {
        mvc.perform(post(IotGuardDeviceApi.PREFIX+"/snapshots").header("X-Guard-Service-Key",key).header("tenant-id","1").contentType("application/json").content("[]"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0)).andExpect(jsonPath("$.data").isEmpty());
        assertThat(TenantContextHolder.getTenantId()).isNull();
    }
    @Test void mismatchedExistingTenantIsRejectedAndPreserved() throws Exception {
        TenantContextHolder.setTenantId(2L);
        mvc.perform(post(IotGuardDeviceApi.PREFIX+"/snapshots").header("X-Guard-Service-Key",key).header("tenant-id","1").contentType("application/json").content("[]"))
            .andExpect(jsonPath("$.code").value(403));
        assertThat(TenantContextHolder.getTenantId()).isEqualTo(2L);
    }
    @Test void batchLimitIsEnforcedBeforeStorage() throws Exception {
        String ids="["+String.join(",",Collections.nCopies(101,"90"))+"]";
        mvc.perform(post(IotGuardDeviceApi.PREFIX+"/snapshots").header("X-Guard-Service-Key",key).header("tenant-id","1").contentType("application/json").content(ids))
            .andExpect(jsonPath("$.code").value(400));verifyNoInteractions(devices);
    }
}
