package cn.iocoder.yudao.module.guard.framework.zhongwuyun.http;

import java.util.Map;

/**
 * HTTP 业务签名扩展点，暂不提供猜测性的默认实现。
 * 供应商需确认算法、canonical string、空值/嵌套值编码并提供测试向量。
 * 实现应返回 X-AK/X-Timestamp/X-Nonce/X-Signature，不记录密钥及原始健康数据。
 */
public interface ZhongwuyunRequestSigner {
    Map<String, String> sign(String method, String path, byte[] jsonBody);
}
