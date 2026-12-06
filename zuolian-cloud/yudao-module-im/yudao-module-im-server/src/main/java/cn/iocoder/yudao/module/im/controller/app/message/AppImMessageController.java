package cn.iocoder.yudao.module.im.controller.app.message;

import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.im.controller.admin.message.vo.privates.ImConversationRespVO;
import cn.iocoder.yudao.module.im.controller.admin.message.vo.privates.ImPrivateMessageListReqVO;
import cn.iocoder.yudao.module.im.controller.admin.message.vo.privates.ImPrivateMessageRespVO;
import cn.iocoder.yudao.module.im.controller.admin.message.vo.privates.ImPrivateMessageSendReqVO;
import cn.iocoder.yudao.module.im.dal.dataobject.message.ImPrivateMessageDO;
import cn.iocoder.yudao.module.im.service.message.ImPrivateMessageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

/**
 * [IOT-DEPLOY] 小程序端 - IM 私聊消息（14 设计：家属文字/语音留言）
 * <p>
 * MEMBER 鉴权（对齐 Guard AppController 惯例）；service 层零改动复用：
 * 好友校验（设备绑定时自动建立 im_friend）+ 敏感词 + 类型校验同后台管理端语义。
 * 接收方 deviceMemberId（设备影子会员）的获取走绑定结果 / 好友列表。
 */
@Tag(name = "小程序端 - IM 私聊消息")
@RestController
@RequestMapping("/im/message/private")
@Validated
public class AppImMessageController {

    @Resource
    private ImPrivateMessageService privateMessageService;

    private Long member() {
        var user = SecurityFrameworkUtils.getLoginUser();
        if (user == null) throw new ServiceException(401, "请先登录");
        if (!UserTypeEnum.MEMBER.getValue().equals(user.getUserType())) throw new ServiceException(403, "请使用会员账号");
        return user.getId();
    }

    @PostMapping("/send")
    @Operation(summary = "发送私聊消息（文字 / 语音留言）")
    public CommonResult<ImPrivateMessageRespVO> sendPrivateMessage(
            @Valid @RequestBody ImPrivateMessageSendReqVO reqVO) {
        ImPrivateMessageDO message = privateMessageService.sendPrivateMessage(member(), reqVO);
        return success(BeanUtils.toBean(message, ImPrivateMessageRespVO.class));
    }

    @GetMapping("/pull")
    @Operation(summary = "拉取私聊消息（增量）")
    @Parameter(name = "minId", description = "最小消息 id", required = true, example = "0")
    @Parameter(name = "size", description = "拉取数量", required = true, example = "100")
    public CommonResult<List<ImPrivateMessageRespVO>> pullPrivateMessageList(
            @RequestParam("minId") Long minId,
            @RequestParam("size") @Min(value = 1, message = "拉取数量最小值为 1") Integer size) {
        List<ImPrivateMessageDO> messages = privateMessageService.pullPrivateMessageList(member(), minId, size);
        return success(BeanUtils.toBean(messages, ImPrivateMessageRespVO.class));
    }

    @PutMapping("/read")
    @Operation(summary = "标记私聊消息已读")
    @Parameter(name = "receiverId", description = "接收方用户编号（对方）", required = true, example = "2")
    @Parameter(name = "messageId", description = "已读位置（含）", required = true, example = "100")
    public CommonResult<Boolean> readPrivateMessages(@RequestParam("receiverId") Long receiverId,
                                                     @RequestParam("messageId") Long messageId) {
        privateMessageService.readPrivateMessages(member(), receiverId, messageId);
        return success(true);
    }

    @GetMapping("/max-read-message-id")
    @Operation(summary = "查询对方已读到我发的最大消息 id")
    @Parameter(name = "peerId", description = "对方用户编号", required = true, example = "2")
    public CommonResult<Long> getMaxReadMessageId(@RequestParam("peerId") Long peerId) {
        return success(privateMessageService.getMaxReadMessageId(member(), peerId));
    }

    @DeleteMapping("/recall")
    @Operation(summary = "撤回私聊消息")
    @Parameter(name = "id", description = "消息编号", required = true, example = "1")
    public CommonResult<ImPrivateMessageRespVO> recallPrivateMessage(@RequestParam("id") Long id) {
        ImPrivateMessageDO message = privateMessageService.recallPrivateMessage(member(), id);
        return success(BeanUtils.toBean(message, ImPrivateMessageRespVO.class));
    }

    /** [IOT-DEPLOY] 2026-11-17 需求 18 补充：小程序长按删除（双方彻底删除）。逻辑删无 DDL；无 WS 实时推送，对端刷新后消息消失。 */
    @DeleteMapping("/delete")
    @Operation(summary = "删除私聊消息（双方彻底删除）")
    @Parameter(name = "id", description = "消息编号", required = true, example = "1")
    public CommonResult<Boolean> deletePrivateMessage(@RequestParam("id") Long id) {
        privateMessageService.deletePrivateMessage(member(), id);
        return success(true);
    }

    @GetMapping("/list")
    @Operation(summary = "查询私聊历史消息")
    public CommonResult<List<ImPrivateMessageRespVO>> getPrivateMessageList(@Valid ImPrivateMessageListReqVO reqVO) {
        List<ImPrivateMessageDO> messages = privateMessageService.getPrivateMessageList(member(), reqVO);
        return success(BeanUtils.toBean(messages, ImPrivateMessageRespVO.class));
    }

    /** [IOT-DEPLOY] 2026-11-16 14 设计 §3 小程序消息页「家人」入口：会话摘要（好友 + 最后一条 + 未读），聚合现有四源不新建表。 */
    @GetMapping("/conversations")
    @Operation(summary = "留言会话列表（消息页家人入口：每个好友一条 + 最后一条消息 + 未读数）")
    public CommonResult<List<ImConversationRespVO>> getConversationList() {
        return success(privateMessageService.getConversationList(member()));
    }

}
