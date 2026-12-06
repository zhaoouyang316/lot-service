package cn.iocoder.yudao.module.iot.controller.pass.ota;

import cn.iocoder.yudao.module.iot.dal.dataobject.ota.IotOtaFirmwareDO;
import cn.iocoder.yudao.module.iot.service.ota.IotOtaFirmwareService;
import cn.iocoder.yudao.module.iot.service.ota.android.IotOtaDownloadTokenService;
import cn.iocoder.yudao.module.iot.service.ota.android.IotOtaProperties;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.net.InetSocketAddress;
import java.util.Arrays;
import java.util.Random;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.OTA_DOWNLOAD_TOKEN_INVALID;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@link IotOtaDownloadController} 的单元测试类
 *
 * 用 MockMvc standalone 验证 v2-pass 下载接口的真实 HTTP 行为（路由/参数/响应头/状态码）；
 * 上游固件文件服务用 JDK 内置 HttpServer 模拟，覆盖：全量 200、Range 断点 206、
 * redirect 302、token 无效 403、固件不存在 404、上游拉取失败 502。
 */
class IotOtaDownloadControllerTest {

    private static final String TOKEN = "valid-token-32-hex";
    private static final String FILE_DIGEST = "5d41402abc4b2a76b9719d911017c592";

    private IotOtaDownloadController controller;
    private IotOtaDownloadTokenService tokenService;
    private IotOtaFirmwareService otaFirmwareService;
    private IotOtaProperties properties;
    private MockMvc mvc;

    private HttpServer server;
    private String fileUrl;
    private byte[] fileData;

    @BeforeEach
    void setUp() throws Exception {
        controller = new IotOtaDownloadController();
        tokenService = mock(IotOtaDownloadTokenService.class);
        otaFirmwareService = mock(IotOtaFirmwareService.class);
        properties = new IotOtaProperties();
        ReflectionTestUtils.setField(controller, "tokenService", tokenService);
        ReflectionTestUtils.setField(controller, "otaFirmwareService", otaFirmwareService);
        ReflectionTestUtils.setField(controller, "properties", properties);
        mvc = MockMvcBuilders.standaloneSetup(controller).build();

        // 模拟上游文件服务：支持全量与 Range 分片（bytes=offset-），未注册路径 404
        fileData = new byte[4096];
        new Random(42).nextBytes(fileData);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/fw.apk", exchange -> {
            String range = exchange.getRequestHeaders().getFirst("Range");
            if (range != null && range.startsWith("bytes=")) {
                int start = Integer.parseInt(range.substring("bytes=".length(), range.indexOf('-')));
                byte[] part = Arrays.copyOfRange(fileData, start, fileData.length);
                exchange.getResponseHeaders().set("Content-Type", "application/octet-stream");
                exchange.getResponseHeaders().set("Content-Range",
                        "bytes " + start + "-" + (fileData.length - 1) + "/" + fileData.length);
                exchange.sendResponseHeaders(206, part.length);
                exchange.getResponseBody().write(part);
            } else {
                exchange.getResponseHeaders().set("Content-Type", "application/octet-stream");
                exchange.sendResponseHeaders(200, fileData.length);
                exchange.getResponseBody().write(fileData);
            }
            exchange.close();
        });
        server.start();
        fileUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/fw.apk";
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    private void mockValidTokenAndFirmware() {
        when(tokenService.validateToken(TOKEN))
                .thenReturn(new IotOtaDownloadTokenService.DownloadTokenPayload(1L, 2L, 3L, 4L));
        IotOtaFirmwareDO firmware = new IotOtaFirmwareDO();
        firmware.setId(2L);
        firmware.setFileUrl(fileUrl);
        firmware.setFileDigestValue(FILE_DIGEST);
        when(otaFirmwareService.getOtaFirmware(2L)).thenReturn(firmware);
    }

    @Test
    void testDownload_invalidToken_403() throws Exception {
        when(tokenService.validateToken("bad-token")).thenThrow(exception(OTA_DOWNLOAD_TOKEN_INVALID));
        mvc.perform(get("/v2-pass/iot/ota/download").param("token", "bad-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    void testDownload_firmwareNotExists_404() throws Exception {
        when(tokenService.validateToken(TOKEN))
                .thenReturn(new IotOtaDownloadTokenService.DownloadTokenPayload(1L, 2L, 3L, 4L));
        when(otaFirmwareService.getOtaFirmware(2L)).thenReturn(null);
        mvc.perform(get("/v2-pass/iot/ota/download").param("token", TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404));
    }

    @Test
    void testDownload_redirectMode_302() throws Exception {
        mockValidTokenAndFirmware();
        properties.getDownload().setMode(IotOtaProperties.DownloadMode.REDIRECT);
        mvc.perform(get("/v2-pass/iot/ota/download").param("token", TOKEN))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl(fileUrl));
    }

    @Test
    void testDownload_proxyFull_200() throws Exception {
        mockValidTokenAndFirmware();
        mvc.perform(get("/v2-pass/iot/ota/download").param("token", TOKEN))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/octet-stream"))
                .andExpect(header().string("Content-Length", String.valueOf(fileData.length)))
                .andExpect(header().string("Content-MD5", FILE_DIGEST))
                .andExpect(content().bytes(fileData));
    }

    @Test
    void testDownload_proxyRange_206() throws Exception {
        mockValidTokenAndFirmware();
        int offset = 1024;
        byte[] expectedPart = Arrays.copyOfRange(fileData, offset, fileData.length);
        mvc.perform(get("/v2-pass/iot/ota/download").param("token", TOKEN)
                        .header("Range", "bytes=" + offset + "-"))
                .andExpect(status().isPartialContent())
                .andExpect(header().string("Content-Range",
                        "bytes " + offset + "-" + (fileData.length - 1) + "/" + fileData.length))
                .andExpect(header().string("Content-MD5", FILE_DIGEST))
                .andExpect(content().bytes(expectedPart));
    }

    @Test
    void testDownload_proxyUpstreamMissing_502() throws Exception {
        when(tokenService.validateToken(TOKEN))
                .thenReturn(new IotOtaDownloadTokenService.DownloadTokenPayload(1L, 2L, 3L, 4L));
        IotOtaFirmwareDO firmware = new IotOtaFirmwareDO();
        firmware.setId(2L);
        // 指向上游不存在的路径（HttpServer 对未注册 context 返回 404）
        firmware.setFileUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/missing.apk");
        when(otaFirmwareService.getOtaFirmware(2L)).thenReturn(firmware);
        mvc.perform(get("/v2-pass/iot/ota/download").param("token", TOKEN))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value(502));
    }

}
