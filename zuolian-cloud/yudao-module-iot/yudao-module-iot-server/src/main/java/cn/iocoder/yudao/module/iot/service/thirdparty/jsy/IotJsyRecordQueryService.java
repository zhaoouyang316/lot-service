package cn.iocoder.yudao.module.iot.service.thirdparty.jsy;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.iot.dal.dataobject.thirdparty.IotJsyBpHrRecordDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.thirdparty.IotJsyTrainingRecordDO;
import cn.iocoder.yudao.module.iot.dal.mysql.thirdparty.IotJsyBpHrRecordMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.thirdparty.IotJsyTrainingRecordMapper;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Service;

/**
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone
 * 及时优测量记录只读查询（设备详情页；纯查 IoT 自有 MySQL 表，无跨模块依赖，IOT-02/03）。
 * 验证：设备详情页联调（数据来自回调/补偿处理链写入）。
 */
@Service
public class IotJsyRecordQueryService {

    @Resource
    private IotJsyTrainingRecordMapper trainingRecords;
    @Resource
    private IotJsyBpHrRecordMapper bpHrRecords;

    public IotJsyTrainingRecordDO getLatestTraining(Long deviceId) {
        return trainingRecords.selectLatestByDevice(deviceId);
    }

    public IotJsyBpHrRecordDO getLatestBpHr(Long deviceId) {
        return bpHrRecords.selectLatestByDevice(deviceId);
    }

    public PageResult<IotJsyTrainingRecordDO> getTrainingPage(Long deviceId, PageParam pageParam) {
        return trainingRecords.selectPageByDevice(pageParam, deviceId);
    }

    public PageResult<IotJsyBpHrRecordDO> getBpHrPage(Long deviceId, PageParam pageParam) {
        return bpHrRecords.selectPageByDevice(pageParam, deviceId);
    }
}
