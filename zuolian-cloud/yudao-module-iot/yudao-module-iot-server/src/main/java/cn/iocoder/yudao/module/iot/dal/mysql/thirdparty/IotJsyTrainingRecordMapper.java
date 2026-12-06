package cn.iocoder.yudao.module.iot.dal.mysql.thirdparty;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.module.iot.dal.dataobject.thirdparty.IotJsyTrainingRecordDO;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;

import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/**
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone
 * 及时优训练记录 MySQL 访问（仅 IoT 自有表，IOT-03）。
 */
@Mapper
public interface IotJsyTrainingRecordMapper extends BaseMapperX<IotJsyTrainingRecordDO> {

    default List<IotJsyTrainingRecordDO> selectListByDevice(Long deviceId, int limit) {
        return selectList(new LambdaQueryWrapper<IotJsyTrainingRecordDO>()
                .eq(IotJsyTrainingRecordDO::getDeviceId, deviceId)
                .orderByDesc(IotJsyTrainingRecordDO::getId)
                .last("LIMIT " + Math.max(1, limit)));
    }

    /** 设备详情页分页（按 id 倒序，接收时间序）。 */
    default PageResult<IotJsyTrainingRecordDO> selectPageByDevice(PageParam pageParam, Long deviceId) {
        return selectPage(pageParam, new LambdaQueryWrapper<IotJsyTrainingRecordDO>()
                .eq(IotJsyTrainingRecordDO::getDeviceId, deviceId)
                .orderByDesc(IotJsyTrainingRecordDO::getId));
    }

    /** 概览卡：设备最近一条训练记录。 */
    default IotJsyTrainingRecordDO selectLatestByDevice(Long deviceId) {
        return selectOne(new LambdaQueryWrapper<IotJsyTrainingRecordDO>()
                .eq(IotJsyTrainingRecordDO::getDeviceId, deviceId)
                .orderByDesc(IotJsyTrainingRecordDO::getId)
                .last("LIMIT 1"));
    }
}
