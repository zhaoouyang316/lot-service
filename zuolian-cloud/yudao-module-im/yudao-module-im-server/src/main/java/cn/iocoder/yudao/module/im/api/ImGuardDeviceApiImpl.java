package cn.iocoder.yudao.module.im.api;

import cn.hutool.crypto.digest.DigestUtil;
import cn.iocoder.yudao.framework.common.biz.system.oauth2.OAuth2TokenCommonApi;
import cn.iocoder.yudao.framework.common.biz.system.oauth2.dto.OAuth2AccessTokenCreateReqDTO;
import cn.iocoder.yudao.framework.common.biz.system.oauth2.dto.OAuth2AccessTokenRespDTO;
import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.im.dal.dataobject.friend.ImFriendRequestDO;
import cn.iocoder.yudao.module.im.enums.friend.ImFriendAddSourceEnum;
import cn.iocoder.yudao.module.im.enums.friend.ImFriendStateEnum;
import cn.iocoder.yudao.module.im.service.friend.ImFriendService;
import cn.iocoder.yudao.module.member.api.user.MemberUserApi;
import cn.iocoder.yudao.module.member.api.user.dto.MemberUserRespDTO;
import cn.iocoder.yudao.module.system.enums.oauth2.OAuth2ClientConstants;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.RestController;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

/**
 * [IOT-DEPLOY] IM 设备通道 API 实现类（14 设计：家属小程序文字/语音留言 ↔ 中控设备）
 * <p>
 * 仅供 Guard 内部调用（X-Guard-Service-Key 凭据，不落到 App）；租户由 guard 从 X-Hub-Id 解析后
 * 通过 tenant-id 头显式传递，这里用 {@link TenantUtils#execute} 强制设置，不依赖 Web 过滤器行为。
 */
@RestController
@Validated
public class ImGuardDeviceApiImpl implements ImGuardDeviceApi {

    /** 与 guard.device.iot-service-key 同模式：IM 侧独立凭据，长度 ≥32 才启用；未配置即拒绝服务 */
    @Value("${yudao.im.device.service-key:}")
    private String serviceKey;

    @Resource
    private MemberUserApi memberUserApi;
    @Resource
    private OAuth2TokenCommonApi oauth2TokenApi;
    @Resource
    private ImFriendService friendService;

    @Override
    public CommonResult<DeviceFriend> bindFriend(String key, Long tenant, BindFriendQuery query) {
        checkKey(key);
        if (query == null || query.memberUserId() == null || query.deviceName() == null || query.deviceName().isBlank()) {
            throw new ServiceException(400, "memberUserId 与 deviceName 必填");
        }
        return success(TenantUtils.execute(tenant, () -> {
            // 1. 影子会员幂等获取/创建（member 侧幂等键：mobile = hub- + md5(deviceName) 前 7 位）
            Long deviceMemberId = memberUserApi.createDeviceMember(query.deviceName()).getCheckedData();
            // 2. 好友自动建立：非 FRIEND 状态才走 becomeFriends（幂等；已好友跳过避免重复 TIP 气泡）；
            //    displayName=守护对象名写入家属侧备注（28 设计 §五：会话卡片/聊天页标题取它而非设备编号）
            if (!ImFriendStateEnum.isFriend(friendService.getFriendState(query.memberUserId(), deviceMemberId))) {
                friendService.becomeFriends(ImFriendRequestDO.builder()
                        .fromUserId(query.memberUserId()).toUserId(deviceMemberId)
                        .displayName(query.displayName())
                        .addSource(ImFriendAddSourceEnum.DEVICE_BIND.getSource()).build());
            } else if (query.displayName() != null && !query.displayName().isBlank()) {
                // 已好友（重绑/换 token 自愈重放）：守护对象改名时单向刷新家属侧备注，中控侧行不动
                friendService.updateDeviceFriendDisplayName(query.memberUserId(), deviceMemberId, query.displayName());
            }
            return new DeviceFriend(deviceMemberId, query.deviceName());
        }));
    }

    @Override
    public CommonResult<DeviceToken> deviceToken(String key, Long tenant, DeviceTokenQuery query) {
        checkKey(key);
        if (query == null || query.deviceName() == null || query.deviceName().isBlank()) {
            throw new ServiceException(400, "deviceName 必填");
        }
        return success(TenantUtils.execute(tenant, () -> {
            // 1. 影子会员幂等获取/创建
            Long deviceMemberId = memberUserApi.createDeviceMember(query.deviceName()).getCheckedData();
            // 2. 签发 MEMBER accessToken（中控连 /infra/ws 用）；设备无 refreshToken，过期重调本接口；
            //    expiresTime 转 epoch millis（对齐 Guard app 约定：string ids, epoch millis）
            OAuth2AccessTokenRespDTO token = oauth2TokenApi.createAccessToken(new OAuth2AccessTokenCreateReqDTO()
                    .setUserId(deviceMemberId).setUserType(UserTypeEnum.MEMBER.getValue())
                    .setClientId(OAuth2ClientConstants.CLIENT_ID_DEFAULT)).getCheckedData();
            Long expiresTime = token.getExpiresTime() == null ? null
                    : token.getExpiresTime().atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
            return new DeviceToken(deviceMemberId, token.getAccessToken(), expiresTime);
        }));
    }

    @Override
    public CommonResult<DeviceMember> deviceMember(String key, Long tenant, DeviceMemberQuery query) {
        checkKey(key);
        if (query == null || query.deviceName() == null || query.deviceName().isBlank()) {
            throw new ServiceException(400, "deviceName 必填");
        }
        return success(TenantUtils.execute(tenant, () -> {
            // 幂等键与 createDeviceMember 完全同规则；总览只查不建，无写副作用
            String mobile = "hub-" + DigestUtil.md5Hex(query.deviceName()).substring(0, 7);
            MemberUserRespDTO user = memberUserApi.getUserByMobile(mobile).getCheckedData();
            return user == null ? null
                    : new DeviceMember(user.getId(), user.getNickname(), user.getMobile());
        }));
    }

    private void checkKey(String key) {
        if (serviceKey == null || serviceKey.length() < 32) {
            throw new ServiceException(503, "尚未配置 IM 设备通道凭据");
        }
        if (!serviceKey.equals(key)) {
            throw new ServiceException(401, "IM 设备通道凭据无效");
        }
    }

}
