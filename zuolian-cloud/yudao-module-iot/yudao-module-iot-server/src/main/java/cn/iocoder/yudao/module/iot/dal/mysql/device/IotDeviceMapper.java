package cn.iocoder.yudao.module.iot.dal.mysql.device;

import cn.hutool.core.util.ObjectUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.framework.mybatis.core.util.MyBatisUtils;
import cn.iocoder.yudao.module.iot.controller.admin.device.vo.device.IotDevicePageReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.device.WeisensingDevicePageReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.device.YunfanDevicePageReqVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.enums.product.IotProductDeviceTypeEnum;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import jakarta.annotation.Nullable;
import org.apache.ibatis.annotations.Mapper;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * IoT 设备 Mapper
 *
 * @author 芋道源码
 */
@Mapper
public interface IotDeviceMapper extends BaseMapperX<IotDeviceDO> {

    default PageResult<IotDeviceDO> selectPage(IotDevicePageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<IotDeviceDO>()
                .likeIfPresent(IotDeviceDO::getDeviceName, reqVO.getDeviceName())
                .eqIfPresent(IotDeviceDO::getProductId, reqVO.getProductId())
                .eqIfPresent(IotDeviceDO::getDeviceType, reqVO.getDeviceType())
                .likeIfPresent(IotDeviceDO::getNickname, reqVO.getNickname())
                .eqIfPresent(IotDeviceDO::getState, reqVO.getStatus())
                .eqIfPresent(IotDeviceDO::getGatewayId, reqVO.getGatewayId())
                .apply(ObjectUtil.isNotNull(reqVO.getGroupId()), MyBatisUtils.findInSet("group_ids"), reqVO.getGroupId())
                .orderByDesc(IotDeviceDO::getId));
    }

    default IotDeviceDO selectByDeviceName(String deviceName) {
        return selectOne(IotDeviceDO::getDeviceName, deviceName);
    }

    /** [IOT-DEPLOY] 2026-11-13 维森感知：SC 精确匹配 external_device_id，设备为直连类型
     * （device_type=0：私有 TCP 协议直连 48092，非三方云中转，与中物云链路天然隔离，IOT-18）；
     * 租户过滤由调用方/拦截器负责。 */
    default IotDeviceDO selectWeisensingBySc(String externalDeviceId) {
        return selectOne(new LambdaQueryWrapperX<IotDeviceDO>()
                .eq(IotDeviceDO::getExternalDeviceId, externalDeviceId)
                .eq(IotDeviceDO::getDeviceType, IotProductDeviceTypeEnum.DIRECT.getType()));
    }
    
    /** [IOT-DEPLOY] 2026-11-14 维森设备分页补产品过滤（镜像 selectYunfanPage：device_type=0 直连 + protocol_type=weisensing
     * 产品集合，避免混入中控/云帆等其它直连厂商设备）。weisensingProductIds 由服务层解析传入；空集合返回空页。
     * 链式顺序注意：eq 是父类方法会降级返回类型，X 特有的 likeIfPresent 必须在链首调用。 */
    default PageResult<IotDeviceDO> selectWeisensingPage(WeisensingDevicePageReqVO reqVO, Collection<Long> weisensingProductIds) {
        if (weisensingProductIds == null || weisensingProductIds.isEmpty()) {
            return new PageResult<>(List.of(), 0L);
        }
        return selectPage(reqVO, new LambdaQueryWrapperX<IotDeviceDO>()
                .likeIfPresent(IotDeviceDO::getDeviceName, reqVO.getDeviceName())
                .likeIfPresent(IotDeviceDO::getExternalDeviceId, reqVO.getScCode())
                .eq(IotDeviceDO::getDeviceType, IotProductDeviceTypeEnum.DIRECT.getType())
                .in(IotDeviceDO::getProductId, weisensingProductIds)
                .orderByDesc(IotDeviceDO::getId));
    }
    
    /** [IOT-DEPLOY] 2026-11-14 在线 SC 集合反查维森设备（「在线设备」接口，§8.1；device_type=0 直连
     * + 维森产品集合过滤，镜像分页同款防御：即使未来共享 SessionRegistry 的直连厂商 SC 撞入也不外溢）。 */
    default List<IotDeviceDO> selectListWeisensingByScs(Collection<String> scs, Collection<Long> weisensingProductIds) {
        if (weisensingProductIds == null || weisensingProductIds.isEmpty()) {
            return List.of();
        }
        return selectList(new LambdaQueryWrapperX<IotDeviceDO>()
                .in(IotDeviceDO::getExternalDeviceId, scs)
                .eq(IotDeviceDO::getDeviceType, IotProductDeviceTypeEnum.DIRECT.getType())
                .in(IotDeviceDO::getProductId, weisensingProductIds));
    }

    /** [IOT-DEPLOY] 2026-11-14 云帆瑞达 FDV6-W：IMEI 精确匹配 external_device_id，设备为直连类型
     * （device_type=0：私有 MQTT 协议直连 EMQX，非三方云中转，与中物云链路天然隔离，IOT-18）；
     * 镜像 selectWeisensingBySc。IMEI（15 位）与维森 SC（≤10 位）命名空间不撞，命中后由 Registry 校验产品 category=云帆。
     * 租户过滤由调用方/拦截器负责。 */
    default IotDeviceDO selectYunfanByImei(String imei) {
        return selectOne(new LambdaQueryWrapperX<IotDeviceDO>()
                .eq(IotDeviceDO::getExternalDeviceId, imei)
                .eq(IotDeviceDO::getDeviceType, IotProductDeviceTypeEnum.DIRECT.getType()));
    }

    /** [IOT-DEPLOY] 2026-11-14 云帆设备分页（device_type=0 直连 + 分类「云帆」产品过滤，05 §1.2）。
     * yunfanProductIds 由服务层按分类「云帆」解析传入，避免混入维森/标准直连设备；空集合返回空页。
     * 链式顺序：likeIfPresent（X 特有）必须在链首，eq/in（父类降级返回类型）在后（维森同款）。 */
    default PageResult<IotDeviceDO> selectYunfanPage(YunfanDevicePageReqVO reqVO, Collection<Long> yunfanProductIds) {
        if (yunfanProductIds == null || yunfanProductIds.isEmpty()) {
            return new PageResult<>(List.of(), 0L);
        }
        return selectPage(reqVO, new LambdaQueryWrapperX<IotDeviceDO>()
                .likeIfPresent(IotDeviceDO::getDeviceName, reqVO.getDeviceName())
                .likeIfPresent(IotDeviceDO::getExternalDeviceId, reqVO.getImei())
                .eq(IotDeviceDO::getDeviceType, IotProductDeviceTypeEnum.DIRECT.getType())
                .in(IotDeviceDO::getProductId, yunfanProductIds)
                .orderByDesc(IotDeviceDO::getId));
    }

    default IotDeviceDO selectByProductKeyAndDeviceName(String productKey, String deviceName) {
        return selectOne(IotDeviceDO::getProductKey, productKey,
                IotDeviceDO::getDeviceName, deviceName);
    }

    default long selectCountByGatewayId(Long id) {
        return selectCount(IotDeviceDO::getGatewayId, id);
    }

    default Long selectCountByProductId(Long productId) {
        return selectCount(IotDeviceDO::getProductId, productId);
    }

    default List<IotDeviceDO> selectListByCondition(@Nullable Integer deviceType,
                                                    @Nullable Long productId) {
        return selectList(new LambdaQueryWrapperX<IotDeviceDO>()
                .eqIfPresent(IotDeviceDO::getDeviceType, deviceType)
                .eqIfPresent(IotDeviceDO::getProductId, productId));
    }

    /** [IOT-DEPLOY] Tenant-scoped keyset batches; complete traversal without loading all devices. */
    default List<IotDeviceDO> selectThirdPartyRecoveryBatch(Long productId, long afterId, int size) {
        if (size < 1 || size > 1000) throw new IllegalArgumentException("恢复扫描批量无效");
        return selectList(new LambdaQueryWrapperX<IotDeviceDO>()
                .eq(IotDeviceDO::getProductId, productId).eq(IotDeviceDO::getDeviceType, 3)
                .gt(IotDeviceDO::getId, afterId).orderByAsc(IotDeviceDO::getId).last("LIMIT " + size));
    }

    default List<IotDeviceDO> selectListByState(Integer state) {
        return selectList(IotDeviceDO::getState, state);
    }

    default List<IotDeviceDO> selectListByProductId(Long productId) {
        return selectList(IotDeviceDO::getProductId, productId);
    }

    default Long selectCountByGroupId(Long groupId) {
        return selectCount(new LambdaQueryWrapperX<IotDeviceDO>()
                .apply(MyBatisUtils.findInSet("group_ids"), groupId));
    }

    default Long selectCountByCreateTime(@Nullable LocalDateTime createTime) {
        return selectCount(new LambdaQueryWrapperX<IotDeviceDO>()
                .geIfPresent(IotDeviceDO::getCreateTime, createTime));
    }

    default List<IotDeviceDO> selectByProductKeyAndDeviceNames(String productKey, Collection<String> deviceNames) {
        return selectList(new LambdaQueryWrapperX<IotDeviceDO>()
                .eq(IotDeviceDO::getProductKey, productKey)
                .in(IotDeviceDO::getDeviceName, deviceNames));
    }

    default IotDeviceDO selectBySerialNumber(String serialNumber) {
        return selectOne(IotDeviceDO::getSerialNumber, serialNumber);
    }

    /** [IOT-DEPLOY] Guard App bind resolves label serials: exact match on external_device_id,
     * with device_name fallback for devices without an external id (same semantics as the
     * snapshot serial). Tenant scoping stays with the caller/interceptor. */
    default List<IotDeviceDO> selectListBySerials(Collection<String> serials) {
        if (serials == null || serials.isEmpty()) return List.of();
        List<IotDeviceDO> matched = selectList(new LambdaQueryWrapperX<IotDeviceDO>()
                .in(IotDeviceDO::getExternalDeviceId, serials));
        List<String> remaining = serials.stream()
                .filter(s -> matched.stream().noneMatch(d -> s.equals(d.getExternalDeviceId())))
                .collect(Collectors.toList());
        if (remaining.isEmpty()) return matched;
        List<IotDeviceDO> byName = selectList(new LambdaQueryWrapperX<IotDeviceDO>()
                .in(IotDeviceDO::getDeviceName, remaining)
                .and(w -> w.isNull(IotDeviceDO::getExternalDeviceId).or().eq(IotDeviceDO::getExternalDeviceId, "")));
        List<IotDeviceDO> result = new ArrayList<>(matched);
        result.addAll(byName);
        return result;
    }

    /**
     * 【IOT-DEPLOY】2026-11-17 标签序列号 serial_number 通道（用户规则：及时优/云帆/维森/中物云及后续新接入设备
     * 统一按机身 S/N 标签号查询；原 external_device_id/device_name 优先级链完全不动，本方法仅作补充匹配）。
     * 上层传入厂商产品集合（weisensing/yunfan 直连 + deviceType=3 三方），空集合返回空列表。
     *
     * @param serials 标签序列号集合（调用方保证已去除 "S/N:" 等前缀）
     * @param vendorProductIds 厂商产品编号集合
     * @return 命中的设备列表
     */
    default List<IotDeviceDO> selectListByVendorSerials(Collection<String> serials, Collection<Long> vendorProductIds) {
        if (serials == null || serials.isEmpty() || vendorProductIds == null || vendorProductIds.isEmpty()) {
            return List.of();
        }
        return selectList(new LambdaQueryWrapperX<IotDeviceDO>()
                .in(IotDeviceDO::getSerialNumber, serials)
                .in(IotDeviceDO::getProductId, vendorProductIds));
    }

    /**
     * 查询指定产品下的设备数量
     *
     * @return 产品编号 -> 设备数量的映射
     */
    default Map<Long, Integer> selectDeviceCountMapByProductId() {
        List<Map<String, Object>> result = selectMaps(new QueryWrapper<IotDeviceDO>()
                .select("product_id AS productId", "COUNT(1) AS deviceCount")
                .groupBy("product_id"));
        return result.stream().collect(Collectors.toMap(
            map -> Long.valueOf(map.get("productId").toString()),
            map -> Integer.valueOf(map.get("deviceCount").toString())
        ));
    }

    /**
     * 查询各个状态下的设备数量
     *
     * @return 设备状态 -> 设备数量的映射
     */
    default Map<Integer, Long> selectDeviceCountGroupByState() {
        List<Map<String, Object>> result = selectMaps(new QueryWrapper<IotDeviceDO>()
                .select("state", "COUNT(1) AS deviceCount")
                .groupBy("state"));
        return result.stream().collect(Collectors.toMap(
            map -> Integer.valueOf(map.get("state").toString()),
            map -> Long.valueOf(map.get("deviceCount").toString())
        ));
    }

    /**
     * 查询有位置信息的设备列表
     *
     * @return 设备列表
     */
    default List<IotDeviceDO> selectListByHasLocation() {
        return selectList(new LambdaQueryWrapperX<IotDeviceDO>()
                .isNotNull(IotDeviceDO::getLatitude)
                .isNotNull(IotDeviceDO::getLongitude));
    }

    // ========== 网关-子设备绑定相关 ==========

    /**
     * 根据网关编号查询子设备列表
     *
     * @param gatewayId 网关设备编号
     * @return 子设备列表
     */
    default List<IotDeviceDO> selectListByGatewayId(Long gatewayId) {
        return selectList(IotDeviceDO::getGatewayId, gatewayId);
    }

    /**
     * 分页查询未绑定网关的子设备
     *
     * @param reqVO 分页查询参数
     * @return 子设备分页
     */
    default PageResult<IotDeviceDO> selectUnboundSubDevicePage(IotDevicePageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<IotDeviceDO>()
                .likeIfPresent(IotDeviceDO::getDeviceName, reqVO.getDeviceName())
                .likeIfPresent(IotDeviceDO::getNickname, reqVO.getNickname())
                .eqIfPresent(IotDeviceDO::getProductId, reqVO.getProductId())
                // 仅查询子设备 + 未绑定网关
                .eq(IotDeviceDO::getDeviceType, IotProductDeviceTypeEnum.GATEWAY_SUB.getType())
                .isNull(IotDeviceDO::getGatewayId)
                .orderByDesc(IotDeviceDO::getId));
    }

    /**
     * 批量更新设备的网关编号
     *
     * @param ids       设备编号列表
     * @param gatewayId 网关设备编号（可以为 null，表示解绑）
     */
    default void updateGatewayIdBatch(Collection<Long> ids, Long gatewayId) {
        update(null, new LambdaUpdateWrapper<IotDeviceDO>()
                .set(IotDeviceDO::getGatewayId, gatewayId)
                .in(IotDeviceDO::getId, ids));
    }

}
