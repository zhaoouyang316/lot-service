package cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol;

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.MessageToByteEncoder;

import static cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingProtocolConstants.HEADER_BYTES;
import static cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingProtocolConstants.SYNC_BYTE_HIGH;
import static cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingProtocolConstants.SYNC_BYTE_LOW;

/**
 * 维森感知协议帧编码器（下行方向）。
 *
 * <p>帧 = A8 8A | SC(4B 大端) | TIME(4B 大端) | LEN(2B 大端) | CMD | DATA | CRC(2B 大端)。
 * SC/TIME/CRC 口径均按真机实测（2026-11-13：SC/TIME 大端、CRC-16/USB 带 xorout）；与模拟器共用（D9），
 * 保证编码口径一致。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: netty-codec
 * verification: WeisensingCodecTest#encodeThenDecodeRoundTrip
 */
public class WeisensingFrameEncoder extends MessageToByteEncoder<WeisensingFrame> {

    @Override
    protected void encode(ChannelHandlerContext ctx, WeisensingFrame frame, ByteBuf out) {
        byte[] data = frame.data();
        int len = 1 + data.length + 2; // CMD + DATA + CRC

        out.ensureWritable(HEADER_BYTES + len);
        out.writeByte(SYNC_BYTE_LOW);
        out.writeByte(SYNC_BYTE_HIGH);
        out.writeInt((int) frame.scCode()); // SC 4B 大端（真机实测定案）
        out.writeInt((int) frame.time());  // TIME 4B 大端
        out.writeShort(len); // LEN 大端
        out.writeByte(frame.cmd());
        out.writeBytes(data);
        // CRC-16/USB 覆盖 CMD + DATA，大端写入
        out.writeShort(WeisensingCrc16Usb.compute(crcPayload(frame.cmd(), data)));
    }

    /** 拼接 CMD + DATA 供 CRC 计算。 */
    private static byte[] crcPayload(int cmd, byte[] data) {
        byte[] payload = new byte[1 + data.length];
        payload[0] = (byte) cmd;
        System.arraycopy(data, 0, payload, 1, data.length);
        return payload;
    }
}
