package cn.iocoder.yudao.module.guard.api.integration.dto;

import java.time.Instant;

/** 仅返回脱敏诊断。网络连通不等于中物云业务签名通过。 */
public record GuardConnectivityRespDTO(Instant checkedAt, ProbeResult http, ProbeResult mqtt,
                                           String httpAuthentication) {
    public enum State { REACHABLE, AUTHENTICATED, FAILED, DISABLED, NOT_CONFIGURED }
    public record ProbeResult(State state, Integer remoteCode, String detail) { }
}
