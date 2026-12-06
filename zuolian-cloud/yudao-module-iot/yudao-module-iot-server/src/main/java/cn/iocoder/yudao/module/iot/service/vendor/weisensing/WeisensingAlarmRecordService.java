package cn.iocoder.yudao.module.iot.service.vendor.weisensing;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.alarm.WeisensingAlarmHandleReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.alarm.WeisensingAlarmPageReqVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing.WeisensingAlarmRecordDO;
import cn.iocoder.yudao.module.iot.dal.mysql.vendor.weisensing.WeisensingAlarmRecordMapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

import java.time.LocalDateTime;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.WEISENSING_ALARM_NOT_EXISTS;

/**
 * 维森告警记录 Admin 服务（§8.3）：分页查询 + 处理闭环。
 *
 * <p>写入侧在 WeisensingUpstreamDispatcher（上行判定+冷却）；本类只做后台管理读/处理。
 * 处理人取登录用户 ID（操作人明细由 BaseDO.updater 自动填充留档）。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: WeisensingAlarmRecordMapper
 * idempotency: 重复处理同一告警为幂等覆盖（handleStatus 已 1 再处理仅刷新备注/时间）
 * failure: 记录不存在抛业务错误码
 * verification: WeisensingAlarmRecordServiceTest（全假依赖）
 */
@Service
@Validated
public class WeisensingAlarmRecordService {

    @Resource
    private WeisensingAlarmRecordMapper alarmRecordMapper;

    public PageResult<WeisensingAlarmRecordDO> getAlarmPage(WeisensingAlarmPageReqVO reqVO) {
        return alarmRecordMapper.selectPage(reqVO);
    }

    public WeisensingAlarmRecordDO getAlarm(Long id) {
        return alarmRecordMapper.selectById(id);
    }

    /** 处理告警（handleStatus=1 + 处理人/时间/备注）。 */
    public void handleAlarm(WeisensingAlarmHandleReqVO reqVO) {
        WeisensingAlarmRecordDO record = alarmRecordMapper.selectById(reqVO.getId());
        if (record == null) {
            throw exception(WEISENSING_ALARM_NOT_EXISTS);
        }
        record.setHandleStatus(WeisensingAlarmRecordDO.HANDLE_STATUS_DONE);
        record.setHandler(String.valueOf(SecurityFrameworkUtils.getLoginUserId()));
        record.setHandleTime(LocalDateTime.now());
        record.setHandleRemark(reqVO.getHandleRemark());
        alarmRecordMapper.updateById(record);
    }
}
