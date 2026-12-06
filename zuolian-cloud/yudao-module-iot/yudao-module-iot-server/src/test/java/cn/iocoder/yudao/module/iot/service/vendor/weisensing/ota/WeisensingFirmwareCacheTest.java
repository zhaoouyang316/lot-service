package cn.iocoder.yudao.module.iot.service.vendor.weisensing.ota;

import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing.WeisensingFirmwareDO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 固件切片缓存单测（§6.2）：真实临时目录读写——中间/尾包切片、包号越界、文件缺失、
 * 路径穿越拒绝、LRU 逐出重开。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone; verification=本类
 */
class WeisensingFirmwareCacheTest {

    private static final int PACK_SIZE = 30;
    private static final int FILE_SIZE = 100; // packNum = 4（尾包 10B）

    @TempDir
    Path tempDir;

    private WeisensingFirmwareCache cache;
    private byte[] content;

    @BeforeEach
    void setUp() throws IOException {
        cache = new WeisensingFirmwareCache();
        cache.setFirmwareDir(tempDir.toString());
        content = new byte[FILE_SIZE];
        for (int i = 0; i < content.length; i++) {
            content[i] = (byte) i;
        }
        Files.write(tempDir.resolve("fw.bin"), content);
    }

    @AfterEach
    void tearDown() {
        // Windows 下打开的句柄会阻止 @TempDir 清理（文件被占用无法删除）
        cache.closeAll();
    }

    private WeisensingFirmwareDO firmware(String path, long id) {
        return WeisensingFirmwareDO.builder()
                .id(id).filePath(path).fileSize(FILE_SIZE)
                .packSize(PACK_SIZE).packNum((FILE_SIZE + PACK_SIZE - 1) / PACK_SIZE)
                .build();
    }

    @Test
    void sliceMiddleAndLastPacks() {
        byte[] pack0 = cache.slice(firmware("fw.bin", 1L), 0);
        assertThat(pack0).hasSize(PACK_SIZE);
        assertThat(pack0).containsExactly(java.util.Arrays.copyOfRange(content, 0, PACK_SIZE));

        byte[] lastPack = cache.slice(firmware("fw.bin", 1L), 3);
        assertThat(lastPack).hasSize(FILE_SIZE - 3 * PACK_SIZE); // 尾包按实际长度
        assertThat(lastPack).containsExactly(
                java.util.Arrays.copyOfRange(content, 3 * PACK_SIZE, FILE_SIZE));
    }

    @Test
    void sliceInvalidPackIdReturnsNull() {
        WeisensingFirmwareDO fw = firmware("fw.bin", 1L);
        assertThat(cache.slice(fw, -1)).isNull();
        assertThat(cache.slice(fw, 4)).isNull(); // == packNum 越界
        assertThat(cache.slice(null, 0)).isNull();
    }

    @Test
    void sliceMissingFileReturnsNull() {
        // IO 失败静默 null（协议无 NACK，§6.4），不得抛出
        assertThat(cache.slice(firmware("absent.bin", 9L), 0)).isNull();
    }

    @Test
    void slicePathEscapeRejected() {
        assertThat(cache.slice(firmware("../escape.bin", 9L), 0)).isNull();
        assertThat(cache.slice(firmware("sub/../../escape.bin", 9L), 0)).isNull();
    }

    @Test
    void lruEvictionReopensFile() throws IOException {
        // 访问 MAX_OPEN_FILES + 1 个固件 → 最早句柄被逐出；被逐出者再访问应重开成功
        for (long i = 0; i <= WeisensingFirmwareCache.MAX_OPEN_FILES; i++) {
            Files.write(tempDir.resolve("fw-" + i + ".bin"), content);
        }
        WeisensingFirmwareDO first = firmware("fw-0.bin", 100L);
        assertThat(cache.slice(first, 0)).isNotNull();
        for (long i = 1; i <= WeisensingFirmwareCache.MAX_OPEN_FILES; i++) {
            assertThat(cache.slice(firmware("fw-" + i + ".bin", 100L + i), 0)).isNotNull();
        }
        // 首个已被 LRU 逐出：重新访问重开句柄，切片仍正确
        assertThat(cache.slice(first, 1)).hasSize(PACK_SIZE);
    }

    @Test
    void closeAllIsIdempotent() {
        cache.slice(firmware("fw.bin", 1L), 0);
        cache.closeAll();
        cache.closeAll();
        // 关闭后仍可继续使用（重开）
        assertThat(cache.slice(firmware("fw.bin", 1L), 0)).isNotNull();
    }
}
