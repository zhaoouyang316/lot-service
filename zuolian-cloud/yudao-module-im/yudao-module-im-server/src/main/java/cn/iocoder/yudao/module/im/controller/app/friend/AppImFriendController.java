package cn.iocoder.yudao.module.im.controller.app.friend;

import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.util.collection.CollectionUtils;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.im.dal.dataobject.friend.ImFriendDO;
import cn.iocoder.yudao.module.im.service.friend.ImFriendService;
import cn.iocoder.yudao.module.member.api.user.MemberUserApi;
import cn.iocoder.yudao.module.member.api.user.dto.MemberUserRespDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

/**
 * [IOT-DEPLOY] 小程序端 - IM 好友列表（14 设计：家属视角会话联系人）
 * <p>
 * 一期好友来源 = 绑定中控设备时自动建立（device=true 标记设备影子会员，mobile 以 hub- 前缀识别），
 * 前端据此渲染「设备留言」入口；member↔member 好友（搜索/申请）为二期形态，字段结构向前兼容。
 */
@Tag(name = "小程序端 - IM 好友")
@RestController
@RequestMapping("/im/friend")
@Validated
public class AppImFriendController {

    /** 设备影子会员的 mobile 前缀（与 MemberUserServiceImpl#getOrCreateDeviceMember 的幂等键规则一致 */
    private static final String DEVICE_MEMBER_MOBILE_PREFIX = "hub-";

    @Resource
    private ImFriendService friendService;
    @Resource
    private MemberUserApi memberUserApi;

    private Long member() {
        var user = SecurityFrameworkUtils.getLoginUser();
        if (user == null) throw new ServiceException(401, "请先登录");
        if (!UserTypeEnum.MEMBER.getValue().equals(user.getUserType())) throw new ServiceException(403, "请使用会员账号");
        return user.getId();
    }

    @GetMapping("/list")
    @Operation(summary = "好友列表（双向有效，含设备影子标记）")
    public CommonResult<List<Map<String, Object>>> getFriendList() {
        Long userId = member();
        // 1. 双向有效好友（双方均 ENABLE）
        List<ImFriendDO> friends = friendService.getMutualEnableFriendList(userId);
        if (friends.isEmpty()) {
            return success(List.of());
        }
        // 2. 会员信息批量补齐（昵称/头像/设备识别）
        Map<Long, MemberUserRespDTO> userMap = memberUserApi
                .getUserMap(CollectionUtils.convertSet(friends, ImFriendDO::getFriendUserId));
        List<Map<String, Object>> result = new ArrayList<>(friends.size());
        for (ImFriendDO friend : friends) {
            MemberUserRespDTO user = userMap.get(friend.getFriendUserId());
            if (user == null) {
                continue; // 防御：会员已删除的好友跳过（不展示）
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("userId", friend.getFriendUserId());
            row.put("nickname", user.getNickname());
            row.put("avatar", user.getAvatar());
            row.put("displayName", friend.getDisplayName());
            row.put("device", user.getMobile() != null
                    && user.getMobile().startsWith(DEVICE_MEMBER_MOBILE_PREFIX));
            result.add(row);
        }
        return success(result);
    }

}
