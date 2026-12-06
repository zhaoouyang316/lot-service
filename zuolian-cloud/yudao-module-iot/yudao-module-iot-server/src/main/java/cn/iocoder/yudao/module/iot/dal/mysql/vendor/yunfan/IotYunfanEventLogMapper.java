package cn.iocoder.yudao.module.iot.dal.mysql.vendor.yunfan;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.eventlog.YunfanEventLogPageReqVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.yunfan.IotYunfanEventLogDO;
import org.apache.ibatis.annotations.Mapper;

/**
 * 云帆设备动作事件日志 Mapper（镜像 IotYunfanCommandLogMapper）。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone。
 * 事件只插入不改（已发生事实）；跳变前值外置 Redis（IOT-12）。
 */
@Mapper
public interface IotYunfanEventLogMapper extends BaseMapperX<IotYunfanEventLogDO> {

    /** Admin 事件日志分页（支持 deviceId/eventType 过滤，供设备维护页「事件日志」页签）. */
    default PageResult<IotYunfanEventLogDO> selectPage(YunfanEventLogPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<IotYunfanEventLogDO>()
                .eqIfPresent(IotYunfanEventLogDO::getDeviceId, reqVO.getDeviceId())
                .eqIfPresent(IotYunfanEventLogDO::getEventType, reqVO.getEventType())
                .betweenIfPresent(IotYunfanEventLogDO::getCreateTime, reqVO.getCreateTime())
                .orderByDesc(IotYunfanEventLogDO::getId));
    }
}
