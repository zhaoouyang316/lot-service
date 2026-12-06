package cn.iocoder.yudao.module.iot.dal.mysql.vendor.weisensing;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.command.WeisensingCommandPageReqVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing.WeisensingCommandLogDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/**
 * 维森远程命令日志 Mapper。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone
 */
@Mapper
public interface WeisensingCommandLogMapper extends BaseMapperX<WeisensingCommandLogDO> {

    /** 幂等门禁：同设备同命令存在 PENDING/SENT 未完结 → 不为 null（§5.5-1）。 */
    default WeisensingCommandLogDO selectUnfinished(Long deviceId, Integer command) {
        return selectOne(new LambdaQueryWrapperX<WeisensingCommandLogDO>()
                .eq(WeisensingCommandLogDO::getDeviceId, deviceId)
                .eq(WeisensingCommandLogDO::getCommand, command)
                .in(WeisensingCommandLogDO::getStatus,
                        WeisensingCommandLogDO.STATUS_PENDING, WeisensingCommandLogDO.STATUS_SENT)
                .orderByDesc(WeisensingCommandLogDO::getId)
                .last("LIMIT 1"));
    }

    /** 应答匹配：最近一条 SENT（协议无请求 ID，单发单答，§5.5-5）。 */
    default WeisensingCommandLogDO selectLatestSent(Long deviceId, Integer command) {
        return selectOne(new LambdaQueryWrapperX<WeisensingCommandLogDO>()
                .eq(WeisensingCommandLogDO::getDeviceId, deviceId)
                .eq(WeisensingCommandLogDO::getCommand, command)
                .eq(WeisensingCommandLogDO::getStatus, WeisensingCommandLogDO.STATUS_SENT)
                .orderByDesc(WeisensingCommandLogDO::getId)
                .last("LIMIT 1"));
    }

    /** 超时扫描候选（全租户，调用方在 executeIgnore 上下文）。 */
    default List<WeisensingCommandLogDO> selectListByStatus(String status) {
        return selectList(new LambdaQueryWrapperX<WeisensingCommandLogDO>()
                .eq(WeisensingCommandLogDO::getStatus, status));
    }

    /** Admin 命令日志分页（轮询命令结果，§8.2）。 */
    default PageResult<WeisensingCommandLogDO> selectPage(WeisensingCommandPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<WeisensingCommandLogDO>()
                .eqIfPresent(WeisensingCommandLogDO::getDeviceId, reqVO.getDeviceId())
                .eqIfPresent(WeisensingCommandLogDO::getCommand, reqVO.getCommand())
                .eqIfPresent(WeisensingCommandLogDO::getStatus, reqVO.getStatus())
                .betweenIfPresent(WeisensingCommandLogDO::getCreateTime, reqVO.getCreateTime())
                .orderByDesc(WeisensingCommandLogDO::getId));
    }
}
