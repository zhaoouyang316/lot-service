package cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 编解码器单测（§4.5 分帧与容错全场景）。
 *
 * <p>原始帧字节由本测试独立拼装（不走 Encoder），避免编码器与解码器互为镜像掩盖 bug。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone; verification=本类
 */
class WeisensingCodecTest {

    private EmbeddedChannel channel;

    @AfterEach
    void tearDown() {
        if (channel != null) {
            channel.finishAndReleaseAll();
            channel.close();
        }
    }

    private EmbeddedChannel decoderChannel() {
        channel = new EmbeddedChannel(new WeisensingFrameDecoder());
        return channel;
    }

    private EmbeddedChannel encoderChannel() {
        channel = new EmbeddedChannel(new WeisensingFrameEncoder());
        return channel;
    }

    // ---------- 手工拼帧（独立于 Encoder 的第二实现） ----------

    private static byte[] buildRawFrame(long sc, long time, int cmd, byte[] data) {
        int len = 1 + data.length + 2;
        ByteBuffer buf = ByteBuffer.allocate(12 + len);
        buf.put((byte) 0xA8).put((byte) 0x8A);
        buf.putInt((int) sc); // 大端（真机 2026-11-13 定案）
        buf.putInt((int) time); // 大端
        buf.putShort((short) len); // 大端
        buf.put((byte) cmd);
        buf.put(data);
        byte[] payload = new byte[1 + data.length];
        payload[0] = (byte) cmd;
        System.arraycopy(data, 0, payload, 1, data.length);
        buf.putShort((short) WeisensingCrc16Usb.compute(payload)); // 大端
        return buf.array();
    }

    private static byte[] data(int length) {
        byte[] bytes = new byte[length];
        new Random(7).nextBytes(bytes);
        return bytes;
    }

    // ---------- 解码 ----------

    @Test
    void decodeSingleFrame() {
        EmbeddedChannel ch = decoderChannel();
        ch.writeInbound(Unpooled.wrappedBuffer(buildRawFrame(1234567890L, 1771000000L, 0x04, data(8))));
        WeisensingFrame frame = ch.readInbound();
        assertThat(frame).isNotNull();
        assertThat(frame.scCode()).isEqualTo(1234567890L);
        assertThat(frame.time()).isEqualTo(1771000000L);
        assertThat(frame.cmd()).isEqualTo(0x04);
        assertThat(frame.data()).hasSize(8);
    }

    @Test
    void decodeEmptyDataFrame() {
        EmbeddedChannel ch = decoderChannel();
        // LEN = 3（CMD + CRC）
        ch.writeInbound(Unpooled.wrappedBuffer(buildRawFrame(42L, 0L, 0x03, new byte[0])));
        WeisensingFrame frame = ch.readInbound();
        assertThat(frame).isNotNull();
        assertThat(frame.cmd()).isEqualTo(0x03);
        assertThat(frame.data()).isEmpty();
    }

    @Test
    void decodeOtaLargeFrame() {
        // 厂商实测包 2019B（§12-Q8）：LEN = 1 + 2019 + 2 = 2026，必须落在合法域 [3,4096]
        EmbeddedChannel ch = decoderChannel();
        ch.writeInbound(Unpooled.wrappedBuffer(buildRawFrame(1L, 2L, 0x68, data(2019))));
        WeisensingFrame frame = ch.readInbound();
        assertThat(frame).isNotNull();
        assertThat(frame.cmd()).isEqualTo(0x68);
        assertThat(frame.data()).hasSize(2019);
        assertThat(ch.<WeisensingFrame>readInbound()).isNull();
    }

    @Test
    void decodeMultipleFramesInOneBuffer() {
        EmbeddedChannel ch = decoderChannel();
        byte[] f1 = buildRawFrame(1L, 100L, 0x02, data(20));
        byte[] f2 = buildRawFrame(2L, 200L, 0x04, data(11));
        byte[] f3 = buildRawFrame(3L, 300L, 0x0C, new byte[1]);
        byte[] all = new byte[f1.length + f2.length + f3.length];
        System.arraycopy(f1, 0, all, 0, f1.length);
        System.arraycopy(f2, 0, all, f1.length, f2.length);
        System.arraycopy(f3, 0, all, f1.length + f2.length, f3.length);
        ch.writeInbound(Unpooled.wrappedBuffer(all));
        assertThat(ch.<WeisensingFrame>readInbound().scCode()).isEqualTo(1L);
        assertThat(ch.<WeisensingFrame>readInbound().scCode()).isEqualTo(2L);
        assertThat(ch.<WeisensingFrame>readInbound().scCode()).isEqualTo(3L);
        assertThat(ch.<WeisensingFrame>readInbound()).isNull();
    }

    @Test
    void decodeSkipsNoiseBeforeFrame() {
        EmbeddedChannel ch = decoderChannel();
        byte[] noise = {0x00, 0x51, (byte) 0xFF, 0x0A};
        byte[] frame = buildRawFrame(7L, 8L, 0x02, data(5));
        byte[] all = new byte[noise.length + frame.length];
        System.arraycopy(noise, 0, all, 0, noise.length);
        System.arraycopy(frame, 0, all, noise.length, frame.length);
        ch.writeInbound(Unpooled.wrappedBuffer(all));
        WeisensingFrame decoded = ch.readInbound();
        assertThat(decoded).isNotNull();
        assertThat(decoded.scCode()).isEqualTo(7L);
    }

    @Test
    void decodeDropsCorruptedCrcFrameAndContinues() {
        EmbeddedChannel ch = decoderChannel();
        byte[] good = buildRawFrame(1L, 10L, 0x02, data(6));
        byte[] bad = buildRawFrame(2L, 20L, 0x04, data(6));
        bad[bad.length - 1] ^= 0x01; // 破坏 CRC
        byte[] tail = buildRawFrame(3L, 30L, 0x0F, new byte[1]);
        byte[] all = new byte[good.length + bad.length + tail.length];
        System.arraycopy(good, 0, all, 0, good.length);
        System.arraycopy(bad, 0, all, good.length, bad.length);
        System.arraycopy(tail, 0, all, good.length + bad.length, tail.length);
        ch.writeInbound(Unpooled.wrappedBuffer(all));
        // 坏帧被丢弃，前后帧正常
        assertThat(ch.<WeisensingFrame>readInbound().scCode()).isEqualTo(1L);
        assertThat(ch.<WeisensingFrame>readInbound().scCode()).isEqualTo(3L);
        assertThat(ch.<WeisensingFrame>readInbound()).isNull();
        WeisensingFrameDecoder decoder = (WeisensingFrameDecoder) ch.pipeline().get(WeisensingFrameDecoder.class);
        // 坏帧内部还带一个合法 CRC 的「幽灵」？不会——CRC 覆盖 CMD+DATA，破坏 CRC 后整帧丢弃一次
        assertThat(decoder.getCrcErrors()).isEqualTo(1);
    }

    @Test
    void decodeWaitsForPartialFrame() {
        EmbeddedChannel ch = decoderChannel();
        byte[] frame = buildRawFrame(9L, 90L, 0x04, data(50));
        int cut = 30;
        ch.writeInbound(Unpooled.wrappedBuffer(frame, 0, cut));
        assertThat(ch.<WeisensingFrame>readInbound()).isNull(); // 未到齐不产出
        ch.writeInbound(Unpooled.wrappedBuffer(frame, cut, frame.length - cut));
        WeisensingFrame decoded = ch.readInbound();
        assertThat(decoded).isNotNull();
        assertThat(decoded.scCode()).isEqualTo(9L);
        assertThat(decoded.data()).hasSize(50);
    }

    @Test
    void decodeRejectsIllegalLenAndContinues() {
        EmbeddedChannel ch = decoderChannel();
        // LEN=5000 超过 4096 上限的伪造帧：A88A + 头 + LEN 大端 5000
        byte[] fake = new byte[12 + 3];
        fake[0] = (byte) 0xA8;
        fake[1] = (byte) 0x8A;
        ByteBuffer.wrap(fake, 10, 2).putShort((short) 5000);
        byte[] tail = buildRawFrame(5L, 50L, 0x07, new byte[1]);
        byte[] all = new byte[fake.length + tail.length];
        System.arraycopy(fake, 0, all, 0, fake.length);
        System.arraycopy(tail, 0, all, fake.length, tail.length);
        ch.writeInbound(Unpooled.wrappedBuffer(all));
        WeisensingFrame decoded = ch.readInbound();
        assertThat(decoded).isNotNull();
        assertThat(decoded.scCode()).isEqualTo(5L);
        WeisensingFrameDecoder decoder = (WeisensingFrameDecoder) ch.pipeline().get(WeisensingFrameDecoder.class);
        assertThat(decoder.getBadLenFrames()).isEqualTo(1);
    }

    @Test
    void decodeUint32EdgeValues() {
        EmbeddedChannel ch = decoderChannel();
        ch.writeInbound(Unpooled.wrappedBuffer(buildRawFrame(0xFFFFFFFFL, 0xFFFFFFFFL, 0x02, data(4))));
        WeisensingFrame frame = ch.readInbound();
        assertThat(frame).isNotNull();
        assertThat(frame.scCode()).isEqualTo(0xFFFFFFFFL);
        assertThat(frame.time()).isEqualTo(0xFFFFFFFFL);
    }

    @Test
    void decodeNoiseOnlyKeepsTrailingByte() {
        EmbeddedChannel ch = decoderChannel();
        ch.writeInbound(Unpooled.wrappedBuffer(new byte[]{0x01, 0x02, 0x03, 0x04, 0x05, 0x06}));
        assertThat(ch.<WeisensingFrame>readInbound()).isNull();
        // 后续到达真正的帧仍能解出（前次仅保留尾部 1 字节）
        ch.writeInbound(Unpooled.wrappedBuffer(new byte[]{(byte) 0x8A}));
        ch.writeInbound(Unpooled.wrappedBuffer(buildRawFrame(11L, 12L, 0x04, data(6))));
        WeisensingFrame frame = ch.readInbound();
        assertThat(frame).isNotNull();
        assertThat(frame.scCode()).isEqualTo(11L);
    }

    // ---------- 编码 + 往返 ----------

    @Test
    void encodeThenDecodeRoundTrip() {
        EmbeddedChannel enc = encoderChannel();
        WeisensingFrame original = new WeisensingFrame(987654321L, 1771000001L, 0x0A, data(5));
        enc.writeOutbound(original);
        ByteBuf buf = enc.readOutbound();

        EmbeddedChannel dec = decoderChannel();
        dec.writeInbound(buf.copy());
        WeisensingFrame decoded = dec.readInbound();
        assertThat(decoded).isEqualTo(original);
        assertThat(decoded.data()).containsExactly(original.data());
    }

    @Test
    void encodeFrameLayoutMatchesSpec() {
        EmbeddedChannel enc = encoderChannel();
        byte[] payload = {0x11, 0x22, 0x33};
        enc.writeOutbound(new WeisensingFrame(0x01020304L, 0x0A0B0C0DL, 0x64, payload));
        ByteBuf buf = enc.readOutbound();
        assertThat(buf.readableBytes()).isEqualTo(12 + 1 + payload.length + 2);
        assertThat(buf.readUnsignedByte()).isEqualTo((short) 0xA8);
        assertThat(buf.readUnsignedByte()).isEqualTo((short) 0x8A);
        assertThat(buf.readUnsignedInt()).isEqualTo(0x01020304L);
        assertThat(buf.readUnsignedInt()).isEqualTo(0x0A0B0C0DL);
        assertThat(buf.readUnsignedShort()).isEqualTo(1 + payload.length + 2); // LEN 大端
        assertThat(buf.readUnsignedByte()).isEqualTo((short) 0x64);
        byte[] data = new byte[payload.length];
        buf.readBytes(data);
        assertThat(data).containsExactly(payload);
        assertThat(buf.readUnsignedShort()) // CRC 大端
                .isEqualTo(WeisensingCrc16Usb.compute(new byte[]{0x64, 0x11, 0x22, 0x33}));
        assertThat(buf.readableBytes()).isZero();
    }

    @Test
    void encodeEmptyDataFrame() {
        EmbeddedChannel enc = encoderChannel();
        enc.writeOutbound(new WeisensingFrame(1L, 2L, 0x03, new byte[0]));
        ByteBuf buf = enc.readOutbound();
        assertThat(buf.readableBytes()).isEqualTo(15); // 12 + LEN(3)
        assertThat(buf.getUnsignedShort(10)).isEqualTo(3);
    }
}
