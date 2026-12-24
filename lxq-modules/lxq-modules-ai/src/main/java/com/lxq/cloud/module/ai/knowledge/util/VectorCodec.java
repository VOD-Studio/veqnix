package com.lxq.cloud.module.ai.knowledge.util;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * 向量的存储编码与相似度计算（纯函数）。
 *
 * <p>入库格式：float32 小端连续序列，长度 = 维度 × 4 字节，且已做 L2 归一化——因此检索时余弦相似度等于点积，
 * 缓存里不用再除模长。</p>
 *
 * @author lxq
 */
public final class VectorCodec
{
    private VectorCodec()
    {
    }

    public static byte[] encode(float[] vector)
    {
        ByteBuffer buffer = ByteBuffer.allocate(vector.length * Float.BYTES).order(ByteOrder.LITTLE_ENDIAN);
        buffer.asFloatBuffer().put(vector);
        return buffer.array();
    }

    /**
     * @param expectedDim 期望维度；字节数对不上抛 IllegalArgumentException（说明向量模型/维度配置变过，需重建索引）
     */
    public static float[] decode(byte[] bytes, int expectedDim)
    {
        if (bytes == null || bytes.length != expectedDim * Float.BYTES)
        {
            throw new IllegalArgumentException("向量长度与维度不符：期望 " + expectedDim + " 维，实际 "
                    + (bytes == null ? 0 : bytes.length / Float.BYTES) + " 维");
        }
        float[] vector = new float[expectedDim];
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(vector);
        return vector;
    }

    /** 原地 L2 归一化；零向量保持不变（避免 NaN） */
    public static float[] normalize(float[] vector)
    {
        double sum = 0;
        for (float v : vector)
        {
            sum += (double) v * v;
        }
        if (sum <= 0)
        {
            return vector;
        }
        float inv = (float) (1.0 / Math.sqrt(sum));
        for (int i = 0; i < vector.length; i++)
        {
            vector[i] *= inv;
        }
        return vector;
    }

    /** 点积（两边都已归一化时即余弦相似度）；维度不同返回 NaN 交给调用方过滤 */
    public static float dot(float[] a, float[] b)
    {
        if (a.length != b.length)
        {
            return Float.NaN;
        }
        float sum = 0;
        for (int i = 0; i < a.length; i++)
        {
            sum += a[i] * b[i];
        }
        return sum;
    }
}
