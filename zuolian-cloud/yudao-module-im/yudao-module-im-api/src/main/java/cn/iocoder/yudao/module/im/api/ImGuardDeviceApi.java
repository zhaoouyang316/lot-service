package cn.iocoder.yudao.module.im.api;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.im.enums.ApiConstants;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestBody;

/** [IOT-DEPLOY] IM-owned serializable contract for Guard device messaging (14 design: hub text/voice
 * messages, member↔control-hub). Local implementation in integrated mode; Feign transport in Guard
 * standalone mode. Service key is internal, never sent to App. Tenant comes from the tenant-id
 * header — Guard knows it from X-Hub-Id resolution / bind context; IM never reads iot_device. */
public interface ImGuardDeviceApi {

    String PREFIX = ApiConstants.PREFIX + "/guard-device";

    /** Guard bind hook (14 design §3.3 + 15/28 design §5): ensure the hub shadow member exists and
     * auto-establish the member↔shadow friend pair. Idempotent — safe to replay on every bind call; a
     * failed hook must NOT block Guard binding (repairable by re-binding). displayName = subject name
     * of the guarded elder: written once on first befriend (member-side remark) and single-side
     * refreshed on later replays when the subject is renamed; null/blank never overwrites. */
    @PostMapping(PREFIX + "/bind-friend")
    CommonResult<DeviceFriend> bindFriend(@RequestHeader("X-Guard-Service-Key") String key,
                                          @RequestHeader("tenant-id") Long tenant,
                                          @RequestBody BindFriendQuery query);
    record BindFriendQuery(Long memberUserId, String deviceName, String displayName) { }
    record DeviceFriend(Long deviceMemberId, String deviceName) { }

    /** Control-hub WS token (14 design §2.2): resolves the shadow member and issues a MEMBER
     * accessToken for /infra/ws. Refresh is re-calling this endpoint — devices get no refreshToken;
     * token expiresTime is echoed for re-fetch scheduling. */
    @PostMapping(PREFIX + "/device-token")
    CommonResult<DeviceToken> deviceToken(@RequestHeader("X-Guard-Service-Key") String key,
                                          @RequestHeader("tenant-id") Long tenant,
                                          @RequestBody DeviceTokenQuery query);
    record DeviceTokenQuery(String deviceName) { }
    record DeviceToken(Long memberId, String accessToken, Long expiresTime) { }

    /** Shadow member lookup (14 design §5 admin overview): resolve the shadow member WITHOUT creating
     * it and WITHOUT issuing a token — strictly read-only. Mobile key mirrors createDeviceMember
     * ("hub-" + md5Hex(deviceName) first 7 chars) so the lookup hits the same idempotent row.
     * Returns null data when the shadow does not exist yet (bind hook never ran AND the hub never
     * fetched a token) — callers decide whether that means "not onboarded" or "feature off". */
    @PostMapping(PREFIX + "/device-member")
    CommonResult<DeviceMember> deviceMember(@RequestHeader("X-Guard-Service-Key") String key,
                                            @RequestHeader("tenant-id") Long tenant,
                                            @RequestBody DeviceMemberQuery query);
    record DeviceMemberQuery(String deviceName) { }
    record DeviceMember(Long memberId, String nickname, String mobile) { }
}
