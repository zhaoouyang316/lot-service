package cn.iocoder.yudao.module.im.controller.admin.message.vo.privates;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * IM 私聊会话摘要 RespVO（消息列表页形态：一个好友一条 + 最后一条消息 + 未读数）
 *
 * [IOT-DEPLOY] 2026-11-16 14 设计 §3 小程序消息页「家人」入口：会话源 = 双向有效好友
 * （绑定中控自愈建立），不新建表——聚合 im_friend + member_user + im_private_message +
 * im_conversation_read 现有四源。
 *
 * @author 芋道源码
 */
@Schema(description = "管理后台 - IM 私聊会话摘要 Response VO")
@Data
public class ImConversationRespVO {

    @Schema(description = "对方用户编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "302")
    private Long peerId;

    @Schema(description = "对方名称（好友备注优先，其次昵称；设备影子 = 中控设备名）", example = "XXSH2026110001")
    private String peerName;

    @Schema(description = "对方头像", example = "https://example.com/avatar.png")
    private String avatar;

    @Schema(description = "对方是否设备影子会员（mobile hub- 前缀识别）", example = "true")
    private Boolean device;

    @Schema(description = "未读消息数（对方发我的、读位置之后、正常状态的聊天消息）", example = "2")
    private Integer unreadCount;

    @Schema(description = "最后一条消息编号", example = "41236")
    private Long lastMessageId;

    @Schema(description = "最后一条消息类型", example = "101")
    private Integer lastMessageType;

    @Schema(description = "最后一条消息内容（JSON 字符串：TEXT {content} / VOICE {url,duration}）")
    private String lastMessageContent;

    @Schema(description = "最后一条消息发送人编号（判断是否我发的）", example = "302")
    private Long lastMessageSenderId;

    @Schema(description = "最后一条消息状态（撤回后非 0）", example = "0")
    private Integer lastMessageStatus;

    @Schema(description = "最后一条消息发送时间", example = "2026-11-16 01:20:14")
    private LocalDateTime lastMessageSendTime;

}
