package cn.iocoder.yudao.module.iot.controller.pass.ota;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.iot.dal.dataobject.ota.IotOtaFirmwareDO;
import cn.iocoder.yudao.module.iot.service.ota.IotOtaFirmwareService;
import cn.iocoder.yudao.module.iot.service.ota.android.IotOtaDownloadTokenService;
import cn.iocoder.yudao.module.iot.service.ota.android.IotOtaProperties;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.annotation.security.PermitAll;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.OTA_DOWNLOAD_FIRMWARE_NOT_EXISTS;

/**
 * Android OTA 固件下载 Controller（免登录 v2-pass 端点）
 *
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone.
 * GET /v2-pass/iot/ota/download?token=：校验一次性 downloadToken 后输出固件文件。
 * 无登录、无租户头（tenant.ignore-urls 放行），租户从令牌内容恢复；
 * 支持 Range 断点续传（proxy 流式转发透传 Range/206/Content-Range）；
 * 输出 Content-MD5 头供设备校验。
 *
 * 模式：proxy（默认，服务端流式转发）| redirect（302 到固件 fileUrl，要求文件服务公网可达）。
 *
 * @author 芋道源码
 */
@Tag(name = "v2-pass - Android OTA 固件下载")
@RestController
@RequestMapping("/v2-pass/iot/ota")
@Slf4j
public class IotOtaDownloadController {

    /**
     * APK 文件较大，读超时放宽到 5 分钟；连接超时 10 秒
     */
    private static final OkHttpClient HTTP_CLIENT = new OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.MINUTES)
            .build();

    private static final int BUFFER_SIZE = 8192;

    @Resource
    private IotOtaDownloadTokenService tokenService;
    @Resource
    private IotOtaFirmwareService otaFirmwareService;
    @Resource
    private IotOtaProperties properties;

    @GetMapping("/download")
    @Operation(summary = "下载固件文件", description = "免登录端点，凭 downloadToken 下载，支持 Range 断点续传")
    @PermitAll
    public void download(@RequestParam("token") String token,
                         HttpServletRequest request, HttpServletResponse response) throws IOException {
        // 1. 校验令牌（无效/过期抛业务异常，此处统一转 HTTP 403 返回 JSON）
        IotOtaDownloadTokenService.DownloadTokenPayload payload;
        try {
            payload = tokenService.validateToken(token);
        } catch (Exception e) {
            log.warn("[download][downloadToken({}) 校验失败 message({})]", token, e.getMessage());
            writeErrorResponse(response, HttpServletResponse.SC_FORBIDDEN, e.getMessage());
            return;
        }
        // 2. 恢复租户上下文查询固件
        IotOtaFirmwareDO firmware = TenantUtils.execute(payload.tenantId(),
                () -> otaFirmwareService.getOtaFirmware(payload.firmwareId()));
        if (firmware == null || StrUtil.isBlank(firmware.getFileUrl())) {
            writeErrorResponse(response, HttpServletResponse.SC_NOT_FOUND,
                    exception(OTA_DOWNLOAD_FIRMWARE_NOT_EXISTS).getMessage());
            return;
        }
        // 3. 按模式分发
        if (properties.getDownload().getMode() == IotOtaProperties.DownloadMode.REDIRECT) {
            response.setHeader("Location", firmware.getFileUrl());
            response.setStatus(HttpServletResponse.SC_FOUND); // 302
            return;
        }
        proxyDownload(firmware, request, response);
    }

    /**
     * 服务端流式转发固件文件，透传 Range 断点续传请求
     */
    private void proxyDownload(IotOtaFirmwareDO firmware, HttpServletRequest request,
                               HttpServletResponse response) throws IOException {
        String range = request.getHeader("Range");
        Request.Builder requestBuilder = new Request.Builder().url(firmware.getFileUrl()).get();
        if (StrUtil.isNotBlank(range)) {
            requestBuilder.header("Range", range);
        }
        try (Response upstream = HTTP_CLIENT.newCall(requestBuilder.build()).execute()) {
            if (!upstream.isSuccessful()) {
                log.error("[proxyDownload][固件({}) 拉取失败 status({}) fileUrl({})]",
                        firmware.getId(), upstream.code(), firmware.getFileUrl());
                writeErrorResponse(response, HttpServletResponse.SC_BAD_GATEWAY, "固件文件拉取失败");
                return;
            }
            // 透传状态码与断点续传相关响应头
            response.setStatus(upstream.code()); // 200 或 206（Range 命中）
            copyHeaderIfPresent(upstream, response, "Content-Type");
            copyHeaderIfPresent(upstream, response, "Content-Length");
            copyHeaderIfPresent(upstream, response, "Content-Range");
            copyHeaderIfPresent(upstream, response, "Accept-Ranges");
            // Content-MD5：全量包摘要（Range 分片时仅供参考，设备应下载完成后校验）
            if (StrUtil.isNotBlank(firmware.getFileDigestValue())) {
                response.setHeader("Content-MD5", firmware.getFileDigestValue());
            }
            // 流式拷贝，避免大文件占内存
            ResponseBody body = upstream.body();
            if (body == null) {
                writeErrorResponse(response, HttpServletResponse.SC_BAD_GATEWAY, "固件文件为空");
                return;
            }
            try (InputStream input = body.byteStream(); OutputStream output = response.getOutputStream()) {
                byte[] buffer = new byte[BUFFER_SIZE];
                int len;
                while ((len = input.read(buffer)) != -1) {
                    output.write(buffer, 0, len);
                }
                output.flush();
            }
        } catch (IOException e) {
            // 客户端中断（断点续传常见）或上游 IO 异常，记录完整信息便于排查
            log.error("[proxyDownload][固件({}) 转发失败 Range({}) message({})]",
                    firmware.getId(), range, e.getMessage(), e);
        }
    }

    private void copyHeaderIfPresent(Response upstream, HttpServletResponse response, String header) {
        String value = upstream.header(header);
        if (StrUtil.isNotBlank(value)) {
            response.setHeader(header, value);
        }
    }

    /**
     * v2-pass 端点无登录上下文，业务异常统一转 HTTP 状态码 + CommonResult JSON，便于设备端按状态码处理
     */
    private void writeErrorResponse(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(Objects.requireNonNull(JsonUtils.toJsonString(
                CommonResult.error(status, StrUtil.blankToDefault(message, "下载失败")))));
    }

}
