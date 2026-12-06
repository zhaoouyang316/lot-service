package cn.iocoder.yudao.module.iot.service.vendor.weisensing.ota;

import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing.WeisensingFirmwareDO;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 维森固件切片缓存（§6.2）：RandomAccessFile 句柄 LRU（上限 16 个文件），0x0A 应答时按
 * {@code offset = packId × packSize} 读取切片，不足 pack_size 的尾包按实际长度。
 *
 * <p>服务器按包号无状态直答（任意合法包号均应答），天然支持设备断线重连续传（§6.3）。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: 无（读 iot_weisensing_firmware.filePath，文件落 firmware-dir）
 * config: yudao.iot.weisensing.firmware-dir
 * state: 进程内存句柄缓存（重启重开；文件本身持久在 firmware-dir）
 * failure: 包号越界/路径越界/IO 失败返回 null，调用方静默丢包（协议无 NACK，§6.4）
 * verification: WeisensingFirmwareCacheTest（真实临时目录读写）
 */
@Slf4j
@Component
public class WeisensingFirmwareCache {

    /** LRU 句柄上限（固件 ≤1MB 量级，16 句柄资源占用可忽略，§6.2）。 */
    static final int MAX_OPEN_FILES = 16;

    @Value("${yudao.iot.weisensing.firmware-dir:${user.home}/weisensing-firmware}")
    private String firmwareDir;

    /** accessOrder LRU；synchronizedMap 保证结构安全，读临界区用句柄对象锁。 */
    private final Map<Long, RandomAccessFile> openFiles = Collections.synchronizedMap(
            new LinkedHashMap<>(MAX_OPEN_FILES * 2, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Long, RandomAccessFile> eldest) {
                    boolean evict = size() > MAX_OPEN_FILES;
                    if (evict) {
                        closeQuietly(eldest.getValue());
                        log.info("[维森固件句柄LRU逐出] firmwareId={}（重新访问时重开）", eldest.getKey());
                    }
                    return evict;
                }
            });

    /**
     * 切片（0x0A 应答数据源）。
     *
     * @return 包数据；包号非法/固件缺失/IO 失败返回 null（调用方静默丢弃，§6.4 校验链）
     */
    public byte[] slice(WeisensingFirmwareDO firmware, int packId) {
        if (firmware == null || packId < 0 || packId >= firmware.getPackNum()) {
            return null;
        }
        long offset = (long) packId * firmware.getPackSize();
        int len = (int) Math.min(firmware.getPackSize(), firmware.getFileSize() - offset);
        if (len <= 0) {
            return null;
        }
        byte[] buf = new byte[len];
        try {
            RandomAccessFile file = open(firmware);
            // seek + read 原子（多业务线程并发切片同一固件）
            synchronized (file) {
                file.seek(offset);
                file.readFully(buf);
            }
            return buf;
        } catch (IOException e) {
            log.error("[维森固件切片读取失败] firmwareId={} packId={} path={}（静默丢弃，协议无 NACK）",
                    firmware.getId(), packId, firmware.getFilePath(), e);
            return null;
        }
    }

    private RandomAccessFile open(WeisensingFirmwareDO firmware) throws IOException {
        RandomAccessFile file = openFiles.get(firmware.getId());
        if (file != null) {
            return file;
        }
        Path path = resolve(firmware.getFilePath());
        file = new RandomAccessFile(path.toFile(), "r");
        openFiles.put(firmware.getId(), file); // 可能触发 LRU 逐出（含句柄关闭）
        return file;
    }

    /** 相对路径解析（防路径穿越：规范化后必须仍在 firmware-dir 内）。 */
    private Path resolve(String relativePath) throws IOException {
        Path base = Paths.get(firmwareDir).toAbsolutePath().normalize();
        Path resolved = base.resolve(relativePath).normalize();
        if (!resolved.startsWith(base)) {
            throw new IOException("固件路径越界: " + relativePath);
        }
        return resolved;
    }

    @PreDestroy
    void closeAll() {
        synchronized (openFiles) {
            openFiles.forEach((id, file) -> closeQuietly(file));
            openFiles.clear();
        }
    }

    private static void closeQuietly(RandomAccessFile file) {
        try {
            file.close();
        } catch (IOException ignored) {
        }
    }

    /** 测试注入存储目录。 */
    void setFirmwareDir(String dir) {
        this.firmwareDir = dir;
    }
}
