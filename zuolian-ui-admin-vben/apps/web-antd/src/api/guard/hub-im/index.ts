import { requestClient } from '#/api/request';

export namespace GuardHubImApi {
  /** 中控设备影子会员的 IM token（14 设计 §5：后台模拟运维页换发） */
  export interface ImTokenResp {
    /** 设备影子会员编号（MEMBER 空间的 IM userId） */
    memberId: number;
    /** MEMBER accessToken：连 /infra/ws 与调 /app-api/im/* 使用 */
    accessToken: string;
    /** 过期时间（epoch millis） */
    expiresTime: number;
    /** 回显的设备名（XXSH 序列号） */
    deviceName: string;
  }

  /** 影子会员信息（总览只读查询；未建档时为 null，不创建不签 token） */
  export interface ShadowMember {
    /** 雪花 Long 序列化：超 JS 安全整数时为 string */
    memberId: number | string;
    nickname: string;
    mobile: string;
  }

  /** 守护对象行（guard_device_subject，id 为字符串主键） */
  export interface SubjectRow {
    subjectId: string;
    name: string;
  }

  /** 绑定家属行（guard_user_device；昵称由前端用 member 模块懒查） */
  export interface BoundMemberRow {
    /** 雪花 Long 序列化：超 JS 安全整数时为 string */
    memberId: number | string;
    bindTime?: null | number | string;
  }

  /** 中控设备总览（14 设计 §5 管理页，只读聚合） */
  export interface OverviewResp {
    deviceName: string;
    /** 雪花 Long 序列化：超 JS 安全整数时为 string */
    hubDeviceId: number | string;
    tenantId: number;
    /** guard.device.im-service-key 已配置时为 true；false 时 shadowMember 必为 null */
    imEnabled: boolean;
    /** 影子会员；未建档或 IM 未启用时为 null（连接模拟运维页时会自动建档） */
    shadowMember: null | ShadowMember;
    subjects: SubjectRow[];
    boundMembers: BoundMemberRow[];
  }
}

/** 管理员凭设备名（X-Hub-Id 同源）换取中控设备影子会员的 IM token */
export function getHubImToken(deviceName: string) {
  return requestClient.post<GuardHubImApi.ImTokenResp>(
    '/guard/hub-im/im/token',
    { deviceName: deviceName.trim() },
  );
}

/** 中控设备总览：hub 身份 + 守护对象 + 绑定家属 + 影子会员（只读，不签 token） */
export function getHubImOverview(deviceName: string) {
  return requestClient.get<GuardHubImApi.OverviewResp>(
    '/guard/hub-im/overview',
    {
      params: { deviceName: deviceName.trim() },
    },
  );
}
