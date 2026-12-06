package cn.iocoder.yudao.module.iot.dal.mysql.vendor.weisensing;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.firmware.WeisensingFirmwarePageReqVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing.WeisensingFirmwareDO;
import org.apache.ibatis.annotations.Mapper;

/**
 * 维森固件登记 Mapper（§6.2；分页/启停查询 m1-9 Admin API 时补全）。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone
 */
@Mapper
public interface WeisensingFirmwareMapper extends BaseMapperX<WeisensingFirmwareDO> {

    /** Admin 固件分页（§8.4）。 */
    default PageResult<WeisensingFirmwareDO> selectPage(WeisensingFirmwarePageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<WeisensingFirmwareDO>()
                .likeIfPresent(WeisensingFirmwareDO::getVersionText, reqVO.getVersionText())
                .eqIfPresent(WeisensingFirmwareDO::getStatus, reqVO.getStatus())
                .orderByDesc(WeisensingFirmwareDO::getId));
    }
}
