package cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol;

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.ByteToMessageDecoder;

import java.util.List;

import static cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingProtocolConstants.HEADER_BYTES;
import static cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingProtocolConstants.LEN_MAX;
import static cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingProtocolConstants.LEN_MIN;
import static cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingProtocolConstants.SYNC_BYTE_HIGH;
import static cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingProtocolConstants.SYNC_BYTE_LOW;

/**
 * 维森感知协议帧解码器（§4.5 分帧与容错）。
 *
 * <p>策略：A88A 噪声搜索丢弃（保留尾部 1 字节防同步字跨 TCP 分包）→ LEN 合法域 [3,4096]
 * （0x68 OTA 大帧 LEN=2026，上限按厂商实测包 2019B 推导，勿用文档正文 160 推导）→
 * 完整性等待 → CRC 失败丢帧计数（协议无 NACK，跳过同步字重新搜索，不炸会话）→ 字段级防御式解析。
 *
 * <p>计数器为 Channel 级实例字段；全局聚合在 TCP 服务器监控层完成（IOT-16）。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: netty-codec
 * verification: WeisensingCodecTest（往返/粘包/噪声/CRC 坏帧/半帧/LEN 超界/OTA 大帧）
 */
public class WeisensingFrameDecoder extends ByteToMessageDecoder {

    /** 已丢弃的噪声字节数（同步字搜索过程）。 */
    private long noiseBytes;
    /** CRC 校验失败丢弃的帧数。 */
    private long crcErrors;
    /** LEN 非法丢弃的次数。 */
    private long badLenFrames;

    @Override
    protected void decode(ChannelHandlerContext ctx, ByteBuf in, List<Object> out) {
        while (true) {
            int readable = in.readableBytes();
            if (readable < 2) {
                return; // 不足以搜索同步字，等待更多数据
            }
            int readerIndex = in.readerIndex();
            int syncIndex = findSync(in, readerIndex, readable);
            if (syncIndex < 0) {
                // 无同步字：丢弃除尾部 1 字节外的全部（尾部可能是 A8 的前半，防同步字跨包被拆）
                int discard = readable - 1;
                if (discard > 0) {
                    in.skipBytes(discard);
                    noiseBytes += discard;
                }
                return;
            }
            if (syncIndex > readerIndex) {
                in.skipBytes(syncIndex - readerIndex);
                noiseBytes += syncIndex - readerIndex;
                readable = in.readableBytes();
                readerIndex = in.readerIndex();
            }
            if (readable < HEADER_BYTES) {
                return; // 头部不完整
            }
            int len = in.getUnsignedShort(readerIndex + 10); // LEN 2B 大端
            if (len < LEN_MIN || len > LEN_MAX) {
                in.skipBytes(2); // 跳过同步字重新搜索，不整段丢弃
                badLenFrames++;
                continue;
            }
            int frameLength = HEADER_BYTES + len;
            if (readable < frameLength) {
                return; // 整帧未到齐，等待
            }
            // CRC-16/USB 覆盖 CMD + DATA（len - 2 字节）：MODBUS 反射算法 + xorout 0xFFFF（真机实测定案）
            int crcExpected = in.getUnsignedShort(readerIndex + HEADER_BYTES + len - 2);
            int crcActual = crcOver(in, readerIndex + HEADER_BYTES, len - 2);
            if (crcExpected != crcActual) {
                in.skipBytes(2); // 坏帧：跳过同步字重搜，后续帧不受影响
                crcErrors++;
                continue;
            }
            long scCode = in.getUnsignedInt(readerIndex + 2); // SC 4B 大端（真机实测定案）
            long time = in.getUnsignedInt(readerIndex + 6);   // TIME 4B 大端（跟随真实时钟验证）
            int cmd = in.getUnsignedByte(readerIndex + HEADER_BYTES);
            byte[] data = new byte[len - 3];
            in.getBytes(readerIndex + HEADER_BYTES + 1, data);
            out.add(new WeisensingFrame(scCode, time, cmd, data));
            in.skipBytes(frameLength);
        }
    }

    /** 在 [from, from + length - 2] 范围内搜索同步字 A8 8A；未找到返回 -1。 */
    private static int findSync(ByteBuf buf, int from, int length) {
        int last = from + length - 2;
        for (int i = from; i <= last; i++) {
            if (buf.getUnsignedByte(i) == SYNC_BYTE_LOW && buf.getUnsignedByte(i + 1) == SYNC_BYTE_HIGH) {
                return i;
            }
        }
        return -1;
    }

    /** 逐字节 CRC（与 WeisensingCrc16Usb.compute 同口径：MODBUS 反射 + xorout 0xFFFF；避免整帧拷贝）。 */
    private static int crcOver(ByteBuf buf, int offset, int length) {
        int crc = 0xFFFF;
        int end = offset + length;
        for (int i = offset; i < end; i++) {
            crc ^= buf.getUnsignedByte(i);
            for (int b = 0; b < 8; b++) {
                crc = (crc & 1) != 0 ? (crc >>> 1) ^ 0xA001 : crc >>> 1;
            }
        }
        return crc ^ 0xFFFF;
    }

    public long getNoiseBytes() {
        return noiseBytes;
    }

    public long getCrcErrors() {
        return crcErrors;
    }

    public long getBadLenFrames() {
        return badLenFrames;
    }
}
