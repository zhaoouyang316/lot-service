package cn.iocoder.yudao.module.guard.controller.app.hub;

import cn.iocoder.yudao.module.guard.service.device.GuardDeviceService;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** [IOT-DEPLOY] Standalone MockMvc routing tests for the control-hub screen (11 design §2):
 * every endpoint resolves identity from the X-Hub-Id header only (missing header -> 400 by the
 * required @RequestHeader), forwards to the service with a HubContext, and wraps responses in
 * CommonResult. Business rules (401/403/409) are covered by GuardHubFlowTest at the service level. */
class AppGuardHubControllerTest {
    GuardDeviceService service;MockMvc mvc;
    static final String HUB="XXSH2026110001";
    GuardDeviceService.HubContext ctx;

    @BeforeEach void setup() {
        service=mock(GuardDeviceService.class);
        ctx=new GuardDeviceService.HubContext(HUB,80L,1L);
        when(service.hub(HUB)).thenReturn(ctx);
        var controller=new AppGuardHubController();
        ReflectionTestUtils.setField(controller,"service",service);
        mvc=MockMvcBuilders.standaloneSetup(controller).build();
    }
    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder withHub(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder builder) {
        return builder.header("X-Hub-Id",HUB);
    }
    @Test void devicesRequiresHeaderAndReturnsCommonResult() throws Exception {
        mvc.perform(get("/guard/hub/devices")).andExpect(status().isBadRequest());
        when(service.hubDevices(ctx)).thenReturn(Map.of("hub",HUB,"subjects",List.of()));
        mvc.perform(withHub(get("/guard/hub/devices")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(0))
            .andExpect(jsonPath("$.data.hub").value(HUB));
    }
    @Test void subjectsForwardsHubContext() throws Exception {
        when(service.hubSubjectsView(ctx)).thenReturn(Map.of("hub",HUB,"subjects",List.of()));
        mvc.perform(withHub(get("/guard/hub/subjects")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.hub").value(HUB));
    }
    @Test void historyBindsQueryParams() throws Exception {
        when(service.hubHistoryView(ctx,90L,1,20)).thenReturn(Map.of("list",List.of(),"total",0L));
        mvc.perform(withHub(get("/guard/hub/history").param("deviceId","90")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(withHub(get("/guard/hub/history"))).andExpect(status().isBadRequest());
    }
    @Test void startBindsBodyRequestIdAndDefaults() throws Exception {
        when(service.hubStart(ctx,90L,"req-1")).thenReturn(Map.of("sessionId","abc"));
        mvc.perform(withHub(post("/guard/hub/quick-check/start").header("X-Request-Id","req-1"))
                .contentType("application/json").content("{\"deviceId\":90}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.sessionId").value("abc"));
        // Missing X-Request-Id or invalid body -> 400 before the service is touched.
        mvc.perform(withHub(post("/guard/hub/quick-check/start"))
                .contentType("application/json").content("{\"deviceId\":90}"))
            .andExpect(status().isBadRequest());
        mvc.perform(withHub(post("/guard/hub/quick-check/start").header("X-Request-Id","req-2"))
                .contentType("application/json").content("{}"))
            .andExpect(status().isBadRequest());
    }
    @Test void statusBindsSessionParam() throws Exception {
        when(service.hubStatus(ctx,"abc")).thenReturn(Map.of("sessionId","abc"));
        mvc.perform(withHub(get("/guard/hub/quick-check/status").param("sessionId","abc")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.sessionId").value("abc"));
    }
    @Test void stopValidatesSessionPatternAndVersion() throws Exception {
        String session="a".repeat(32);
        when(service.hubStop(ctx,session,1)).thenReturn(Map.of("lifecycleStatus","STOPPED"));
        mvc.perform(withHub(post("/guard/hub/quick-check/stop"))
                .contentType("application/json").content("{\"sessionId\":\""+session+"\",\"version\":1}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.lifecycleStatus").value("STOPPED"));
        // Session ids must be 32 lowercase hex chars (same rule as the member endpoint).
        mvc.perform(withHub(post("/guard/hub/quick-check/stop"))
                .contentType("application/json").content("{\"sessionId\":\"short\",\"version\":1}"))
            .andExpect(status().isBadRequest());
    }
    @Test void imTokenForwardsHubContextAndRequiresHeader() throws Exception {
        when(service.hubImToken(ctx)).thenReturn(Map.of("memberId",555L,"accessToken","shadow-token","expiresTime",1793343408451L));
        mvc.perform(withHub(post("/guard/hub/im/token")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(0))
            .andExpect(jsonPath("$.data.memberId").value(555))
            .andExpect(jsonPath("$.data.accessToken").value("shadow-token"));
        // H7 same rule as H1–H6: identity is the X-Hub-Id header only; missing -> 400.
        mvc.perform(post("/guard/hub/im/token")).andExpect(status().isBadRequest());
    }
}
