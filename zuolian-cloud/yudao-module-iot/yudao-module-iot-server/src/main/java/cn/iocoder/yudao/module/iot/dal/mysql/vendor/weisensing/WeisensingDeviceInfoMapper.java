package cn.iocoder.yudao.module.iot.dal.mysql.vendor.weisensing;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing.WeisensingDeviceInfoDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;
import java.util.List;

/**
 * 维森设备扩展信息 Mapper。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone
 */
@Mapper
public interface WeisensingDeviceInfoMapper extends BaseMapperX<WeisensingDeviceInfoDO> {

    default WeisensingDeviceInfoDO selectByDeviceId(Long deviceId) {
        return selectOne(WeisensingDeviceInfoDO::getDeviceId, deviceId);
    }

    default WeisensingDeviceInfoDO selectByScCode(String scCode) {
        return selectOne(WeisensingDeviceInfoDO::getScCode, scCode);
    }

    /** Admin 设备分页批量装配（§8.1，uk_weisensing_device 唯一 → 至多一行/设备）。 */
    default List<WeisensingDeviceInfoDO> selectListByDeviceIds(Collection<Long> deviceIds) {
        return selectList(new LambdaQueryWrapperX<WeisensingDeviceInfoDO>()
                .in(WeisensingDeviceInfoDO::getDeviceId, deviceIds));
    }
}
