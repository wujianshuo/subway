package cn.metro2.toilet.media;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;

/**
 * 上传照片的元数据清理。只按文件结构处理：
 * 删除 JPEG 的 EXIF/XMP（APP1）、Photoshop 资源（APP13）和注释段，
 * 保留 JFIF（APP0）、ICC 色彩配置（APP2）和 SOS 起的全部图像数据；
 * PNG 只做文件头识别，不做改写。没有任何可删除段时原样返回。
 */
public final class JpegMetadataCleaner {

    private static final byte[] PNG_SIGNATURE = new byte[]{
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    };

    private JpegMetadataCleaner() {
    }

    public static boolean isJpeg(byte[] data) {
        return data != null && data.length >= 3
                && (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8
                && (data[2] & 0xFF) == 0xFF;
    }

    public static boolean isPng(byte[] data) {
        return data != null && data.length >= PNG_SIGNATURE.length
                && Arrays.equals(Arrays.copyOf(data, PNG_SIGNATURE.length), PNG_SIGNATURE);
    }

    public static Result strip(byte[] raw) {
        if (!isJpeg(raw)) {
            return new Result(raw, false, false, 0);
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        output.write(raw, 0, 2);
        int removed = 0;
        boolean changed = false;
        int i = 2;
        while (i < raw.length) {
            if ((raw[i] & 0xFF) != 0xFF || i + 1 >= raw.length) {
                output.write(raw, i, raw.length - i);
                changed = true;
                break;
            }
            int marker = raw[i + 1] & 0xFF;
            if (marker == 0xD9 || marker == 0xDA) {
                output.write(raw, i, raw.length - i);
                break;
            }
            if (i + 4 > raw.length) {
                output.write(raw, i, raw.length - i);
                changed = true;
                break;
            }
            int length = ((raw[i + 2] & 0xFF) << 8) | (raw[i + 3] & 0xFF);
            int segmentEnd = i + 2 + length;
            if (length < 2 || segmentEnd > raw.length) {
                output.write(raw, i, raw.length - i);
                changed = true;
                break;
            }
            boolean removable = marker == 0xE1 || marker == 0xED || marker == 0xFE;
            if (removable) {
                removed++;
                changed = true;
            } else {
                output.write(raw, i, segmentEnd - i);
            }
            i = segmentEnd;
        }
        byte[] data = changed ? output.toByteArray() : raw;
        return new Result(data, changed, false, removed);
    }

    public static final class Result {
        private final byte[] data;
        private final boolean changed;
        private final boolean truncated;
        private final int removedSegments;

        public Result(byte[] data, boolean changed, boolean truncated, int removedSegments) {
            this.data = data;
            this.changed = changed;
            this.truncated = truncated;
            this.removedSegments = removedSegments;
        }

        public byte[] getData() {
            return data;
        }

        public boolean isChanged() {
            return changed;
        }

        public boolean isTruncated() {
            return truncated;
        }

        public int getRemovedSegments() {
            return removedSegments;
        }
    }
}
