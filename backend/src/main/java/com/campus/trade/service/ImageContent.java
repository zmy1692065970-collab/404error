package com.campus.trade.service;

import com.campus.trade.api.BusinessError;

import org.springframework.web.multipart.MultipartFile;

import java.io.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

/** 只信任实际可解码的像素内容，忽略客户端文件名与声明的 MIME。 */
public record ImageContent(byte[] bytes, String type, String digest) {
    private static final int MAX_BYTES = 5 * 1024 * 1024;

    public static ImageContent read(MultipartFile file) {
        if (file.isEmpty() || file.getSize() > MAX_BYTES)
            throw BusinessError.invalidUpload("图片大小须在 5 MB 以内");
        try {
            byte[] bytes = file.getBytes();
            try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
                var readers = ImageIO.getImageReaders(input);
                if (!readers.hasNext())
                    throw BusinessError.invalidUpload("请选择有效的 JPEG、PNG 或 WebP 图片");
                var reader = readers.next();
                try {
                    reader.setInput(input);
                    String type =
                            switch (reader.getFormatName().toLowerCase(Locale.ROOT)) {
                                case "jpeg", "jpg" -> "image/jpeg";
                                case "png" -> "image/png";
                                case "webp" -> "image/webp";
                                default -> throw BusinessError.invalidUpload("仅支持 JPEG、PNG 或 WebP");
                            };
                    // 验证像素数据时采样解码，大尺寸照片也能上传，避免构造整幅像素缓冲区。
                    var params = reader.getDefaultReadParam();
                    int longest = Math.max(reader.getWidth(0), reader.getHeight(0));
                    int step = (int) (((long) longest + 2047L) / 2048L);
                    params.setSourceSubsampling(step, step, 0, 0);
                    reader.addIIOReadWarningListener(
                            (source, warning) -> {
                                throw BusinessError.invalidUpload("图片数据损坏");
                            });
                    reader.read(0, params);
                    return new ImageContent(bytes, type, hash(bytes));
                } finally {
                    reader.dispose();
                }
            }
        } catch (IOException | IndexOutOfBoundsException ex) {
            throw BusinessError.invalidUpload("无法读取图片内容");
        }
    }

    static String hash(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
