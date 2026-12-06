package cn.iocoder.yudao.module.iot.dal.mysql.thirdparty;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.module.iot.dal.dataobject.thirdparty.IotJsyScopeDO;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;

import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/**
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone
 * 及时优 scope 映射表访问；仅 IoT 自有表，不跨模块（IOT-03）。
 */
@Mapper
public interface IotJsyScopeMapper extends BaseMapperX<IotJsyScopeDO> {

    default List<IotJsyScopeDO> selectByDevice(Long deviceId) {
        return selectList(new LambdaQueryWrapper<IotJsyScopeDO>()
                .eq(IotJsyScopeDO::getDeviceId, deviceId));
    }

    default List<IotJsyScopeDO> selectByConnection(Long connectionId) {
        return selectList(new LambdaQueryWrapper<IotJsyScopeDO>()
                .eq(IotJsyScopeDO::getConnectionId, connectionId));
    }

    default IotJsyScopeDO selectByDeviceAndEvent(Long deviceId, String eventType) {
        return selectOne(new LambdaQueryWrapper<IotJsyScopeDO>()
                .eq(IotJsyScopeDO::getDeviceId, deviceId)
                .eq(IotJsyScopeDO::getEventType, eventType));
    }
}
