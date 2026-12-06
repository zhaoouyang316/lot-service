package cn.iocoder.yudao.module.iot.dal.mysql.vendor.weisensing;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.ota.WeisensingOtaPageReqVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing.WeisensingOtaSessionDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/**
 * 维森 OTA 升级会话 Mapper（状态机 §6.3；m1-6 先提供互斥门禁查询，m1-7 补全状态机方法）。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone
 */
@Mapper
public interface WeisensingOtaSessionMapper extends BaseMapperX<WeisensingOtaSessionDO> {

    /** 破坏性命令互斥门禁（§6.5）：ANNOUNCED/TRANSFERRING/COMPLETE 任一会话存在即拦截。 */
    default WeisensingOtaSessionDO selectInProgressByDeviceId(Long deviceId) {
        return selectOne(new LambdaQueryWrapperX<WeisensingOtaSessionDO>()
                .eq(WeisensingOtaSessionDO::getDeviceId, deviceId)
                .in(WeisensingOtaSessionDO::getStatus,
                        WeisensingOtaSessionDO.STATUS_ANNOUNCED,
                        WeisensingOtaSessionDO.STATUS_TRANSFERRING,
                        WeisensingOtaSessionDO.STATUS_COMPLETE)
                .orderByDesc(WeisensingOtaSessionDO::getId)
                .last("LIMIT 1"));
    }

    /** 设备最近一条处于指定状态的会话（0x0B/0x0A/版本验证钩子用；无则 null）。 */
    default WeisensingOtaSessionDO selectLatestByDeviceIdAndStatuses(Long deviceId, String... statuses) {
        if (statuses == null || statuses.length == 0) {
            return null;
        }
        return selectOne(new LambdaQueryWrapperX<WeisensingOtaSessionDO>()
                .eq(WeisensingOtaSessionDO::getDeviceId, deviceId)
                .in(WeisensingOtaSessionDO::getStatus, statuses)
                .orderByDesc(WeisensingOtaSessionDO::getId)
                .last("LIMIT 1"));
    }

    /** 状态计数（并发限流：同时 TRANSFERRING 会话数，§6.3）。 */
    default Long countByStatus(String status) {
        return selectCount(new LambdaQueryWrapperX<WeisensingOtaSessionDO>()
                .eq(WeisensingOtaSessionDO::getStatus, status));
    }

    /** 状态全量（超时扫描）。 */
    default List<WeisensingOtaSessionDO> selectListByStatus(String status) {
        return selectList(new LambdaQueryWrapperX<WeisensingOtaSessionDO>()
                .eq(WeisensingOtaSessionDO::getStatus, status));
    }

    /** Admin 会话分页（状态过滤，进度=currentPack/totalPack，§8.5）。 */
    default PageResult<WeisensingOtaSessionDO> selectPage(WeisensingOtaPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<WeisensingOtaSessionDO>()
                .eqIfPresent(WeisensingOtaSessionDO::getDeviceId, reqVO.getDeviceId())
                .eqIfPresent(WeisensingOtaSessionDO::getFirmwareId, reqVO.getFirmwareId())
                .eqIfPresent(WeisensingOtaSessionDO::getStatus, reqVO.getStatus())
                .orderByDesc(WeisensingOtaSessionDO::getId));
    }

    /** 固件引用计数（删除门禁：存在关联会话即拦截，含历史审计链，§8.4）。 */
    default Long countByFirmwareId(Long firmwareId) {
        return selectCount(new LambdaQueryWrapperX<WeisensingOtaSessionDO>()
                .eq(WeisensingOtaSessionDO::getFirmwareId, firmwareId));
    }
}
