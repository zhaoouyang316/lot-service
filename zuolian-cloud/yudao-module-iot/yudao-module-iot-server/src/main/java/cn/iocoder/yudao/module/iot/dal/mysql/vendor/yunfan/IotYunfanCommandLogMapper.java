package cn.iocoder.yudao.module.iot.dal.mysql.vendor.yunfan;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.command.YunfanCommandPageReqVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.yunfan.IotYunfanCommandLogDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/**
 * 云帆远程命令日志 Mapper（镜像维森 WeisensingCommandLogMapper）。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone。
 * 状态/锁/队列外置 Redis + 本表（IOT-12）；超时扫描全租户，调用方在 executeIgnore 上下文。
 */
@Mapper
public interface IotYunfanCommandLogMapper extends BaseMapperX<IotYunfanCommandLogDO> {

    /** 超时扫描候选（全租户，调用方在 executeIgnore 上下文，03 §7）。 */
    default List<IotYunfanCommandLogDO> selectListByStatus(String status) {
        return selectList(new LambdaQueryWrapperX<IotYunfanCommandLogDO>()
                .eq(IotYunfanCommandLogDO::getStatus, status));
    }

    /** 在途命令（PENDING/SENT）按 IMEI 反查，供响应关联兜底（03 §5；主关联走 Redis 每设备锁）。 */
    default IotYunfanCommandLogDO selectUnfinishedByImei(String imei) {
        return selectOne(new LambdaQueryWrapperX<IotYunfanCommandLogDO>()
                .eq(IotYunfanCommandLogDO::getImei, imei)
                .in(IotYunfanCommandLogDO::getStatus,
                        IotYunfanCommandLogDO.STATUS_PENDING, IotYunfanCommandLogDO.STATUS_SENT)
                .orderByDesc(IotYunfanCommandLogDO::getId)
                .last("LIMIT 1"));
    }

    /** Admin 命令日志分页（支持 deviceId 过滤，供设备维护页，03 §9.1 / 05 §1.4）。 */
    default PageResult<IotYunfanCommandLogDO> selectPage(YunfanCommandPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<IotYunfanCommandLogDO>()
                .eqIfPresent(IotYunfanCommandLogDO::getDeviceId, reqVO.getDeviceId())
                .eqIfPresent(IotYunfanCommandLogDO::getCommandType, reqVO.getCommandType())
                .eqIfPresent(IotYunfanCommandLogDO::getStatus, reqVO.getStatus())
                .betweenIfPresent(IotYunfanCommandLogDO::getCreateTime, reqVO.getCreateTime())
                .orderByDesc(IotYunfanCommandLogDO::getId));
    }
}