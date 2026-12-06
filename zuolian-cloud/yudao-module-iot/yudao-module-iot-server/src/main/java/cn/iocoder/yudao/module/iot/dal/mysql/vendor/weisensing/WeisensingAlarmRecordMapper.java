package cn.iocoder.yudao.module.iot.dal.mysql.vendor.weisensing;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.alarm.WeisensingAlarmPageReqVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing.WeisensingAlarmRecordDO;
import org.apache.ibatis.annotations.Mapper;

/**
 * 维森告警记录 Mapper。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone
 */
@Mapper
public interface WeisensingAlarmRecordMapper extends BaseMapperX<WeisensingAlarmRecordDO> {

    /** Admin 告警分页（§8.3）。 */
    default PageResult<WeisensingAlarmRecordDO> selectPage(WeisensingAlarmPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<WeisensingAlarmRecordDO>()
                .eqIfPresent(WeisensingAlarmRecordDO::getDeviceId, reqVO.getDeviceId())
                .eqIfPresent(WeisensingAlarmRecordDO::getAlarmType, reqVO.getAlarmType())
                .eqIfPresent(WeisensingAlarmRecordDO::getHandleStatus, reqVO.getHandleStatus())
                .betweenIfPresent(WeisensingAlarmRecordDO::getCreateTime, reqVO.getCreateTime())
                .orderByDesc(WeisensingAlarmRecordDO::getId));
    }
}
