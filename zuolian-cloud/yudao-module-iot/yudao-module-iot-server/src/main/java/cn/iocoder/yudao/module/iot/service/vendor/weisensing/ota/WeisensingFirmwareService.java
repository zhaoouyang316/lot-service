package cn.iocoder.yudao.module.iot.service.vendor.weisensing.ota;

import cn.hutool.core.util.HexUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.firmware.WeisensingFirmwarePageReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.firmware.WeisensingFirmwareUpdateReqVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing.WeisensingFirmwareDO;
import cn.iocoder.yudao.module.iot.dal.mysql.vendor.weisensing.WeisensingFirmwareMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.vendor.weisensing.WeisensingOtaSessionMapper;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingPayloadParsers;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingProtocolConstants;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Objects;
import java.util.UUID;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.WEISENSING_FIRMWARE_FILE_INVALID;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.WEISENSING_FIRMWARE_NOT_EXISTS;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.WEISENSING_FIRMWARE_REFERENCED;

/**
 * 维森固件登记服务（§6.2）：bin 落 firmware-dir → sha256/PackNum 登记 → 入库（ENABLED）。
 *
 * <p>固件内容本身由厂商提供（格式/签名见 §12-Q15）：本服务只做 sha256 完整性留档，不做内容级校验
 * （风险 §13，人工比对厂商清单）。分页/启停/删除的 Admin API 由 m1-9 挂接。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: WeisensingFirmwareMapper
 * config: yudao.iot.weisensing.firmware-dir
 * idempotency: 文件名 UUID 隔离，重复上传生成新登记（版本去重由调用方控制）
 * failure: 写盘失败抛 IOException 包装（事务无 DB 写入已回滚场景；登记失败不产生残留记录）
 * verification: WeisensingOtaSessionServiceTest（升级引用）/ m1-9 固件上传 API 测试
 */
@Slf4j
@Service
public class WeisensingFirmwareService {

    @Resource
    private WeisensingFirmwareMapper firmwareMapper;
    @Resource
    private WeisensingOtaSessionMapper otaSessionMapper;

    @Value("${yudao.iot.weisensing.firmware-dir:${user.home}/weisensing-firmware}")
    private String firmwareDir;

    /**
     * 登记一个固件（m1-9 上传 API 的核心逻辑）。
     *
     * @param bin        固件字节（厂商 .bin，≤1MB 量级直读）
     * @param versionRaw 协议版本值 (day<<11)|(month<<6)|(year-2000)，VERIFIED 比对用
     * @param packSize   每包字节数（null/非正 → 厂商实测默认 2019）
     * @param remark     备注
     */
    public WeisensingFirmwareDO register(byte[] bin, int versionRaw, Integer packSize, String remark) {
        if (bin == null || bin.length == 0) {
            throw exception(WEISENSING_FIRMWARE_FILE_INVALID);
        }
        if (versionRaw < 0 || versionRaw > 0xFFFF) {
            throw exception(WEISENSING_FIRMWARE_FILE_INVALID);
        }
        int effectivePackSize = packSize == null || packSize <= 0
                ? WeisensingProtocolConstants.OTA_PACK_SIZE_DEFAULT : packSize;
        int packNum = (bin.length + effectivePackSize - 1) / effectivePackSize;

        // 落盘（文件名 UUID 隔离；目录不存在则建）
        String fileName = UUID.randomUUID() + ".bin";
        Path target = Paths.get(firmwareDir).resolve(fileName);
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, bin);
        } catch (IOException e) {
            log.error("[维森固件保存失败] versionRaw={} size={} target={}", versionRaw, bin.length, target, e);
            throw exception(WEISENSING_FIRMWARE_FILE_INVALID);
        }

        WeisensingFirmwareDO firmware = WeisensingFirmwareDO.builder()
                .versionRaw(versionRaw)
                .versionText(WeisensingPayloadParsers.formatVersion(versionRaw))
                .filePath(fileName)
                .fileSize(bin.length)
                .sha256(sha256Hex(bin))
                .packSize(effectivePackSize)
                .packNum(packNum)
                .status(WeisensingFirmwareDO.STATUS_ENABLED)
                .remark(remark)
                .build();
        firmwareMapper.insert(firmware);
        log.info("[维森固件登记] id={} versionRaw={}({}) size={} packSize={} packNum={} sha256={}",
                firmware.getId(), versionRaw, firmware.getVersionText(), bin.length,
                effectivePackSize, packNum, firmware.getSha256());
        return firmware;
    }

    // ---------- m1-9：Admin 查询/启停/删除（§8.4） ----------

    public PageResult<WeisensingFirmwareDO> getFirmwarePage(WeisensingFirmwarePageReqVO reqVO) {
        return firmwareMapper.selectPage(reqVO);
    }

    public WeisensingFirmwareDO getFirmware(Long id) {
        return firmwareMapper.selectById(id);
    }

    /** 启停/备注（仅改元数据：pack_size 等升级参数登记后不可变，§6.2）。 */
    public void updateFirmware(WeisensingFirmwareUpdateReqVO reqVO) {
        WeisensingFirmwareDO firmware = validateFirmwareExists(reqVO.getId());
        if (reqVO.getStatus() != null
                && !Objects.equals(reqVO.getStatus(), WeisensingFirmwareDO.STATUS_ENABLED)
                && !Objects.equals(reqVO.getStatus(), WeisensingFirmwareDO.STATUS_DISABLED)) {
            throw exception(WEISENSING_FIRMWARE_FILE_INVALID);
        }
        WeisensingFirmwareDO patch = new WeisensingFirmwareDO();
        patch.setId(firmware.getId());
        patch.setStatus(reqVO.getStatus());
        patch.setRemark(reqVO.getRemark());
        firmwareMapper.updateById(patch);
    }

    /** 逻辑删：被会话引用（含历史审计链）时拦截，§8.4。 */
    public void deleteFirmware(Long id) {
        validateFirmwareExists(id);
        if (otaSessionMapper.countByFirmwareId(id) > 0) {
            throw exception(WEISENSING_FIRMWARE_REFERENCED);
        }
        firmwareMapper.deleteById(id);
    }

    private WeisensingFirmwareDO validateFirmwareExists(Long id) {
        WeisensingFirmwareDO firmware = firmwareMapper.selectById(id);
        if (firmware == null) {
            throw exception(WEISENSING_FIRMWARE_NOT_EXISTS);
        }
        return firmware;
    }

    private static String sha256Hex(byte[] bin) {
        try {
            return HexUtil.encodeHexStr(MessageDigest.getInstance("SHA-256").digest(bin));
        } catch (NoSuchAlgorithmException e) {
            // JDK 标准算法必然存在
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** 测试注入存储目录。 */
    void setFirmwareDir(String dir) {
        this.firmwareDir = dir;
    }
}
