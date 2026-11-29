package com.campus.trade.service;

import com.campus.trade.api.BusinessError;

import io.minio.*;
import io.minio.http.Method;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.util.concurrent.TimeUnit;

@Component
public class ItemMediaStore {
    private static final org.slf4j.Logger log =
            org.slf4j.LoggerFactory.getLogger(ItemMediaStore.class);
    private final MinioClient storage;
    private final MinioClient signer;
    private final String bucket;

    public ItemMediaStore(
            @Value("${minio.endpoint}") String endpoint,
            @Value("${minio.public-endpoint}") String publicEndpoint,
            @Value("${minio.access-key}") String accessKey,
            @Value("${minio.secret-key}") String secretKey,
            @Value("${minio.bucket}") String bucket) {
        storage = client(endpoint, accessKey, secretKey);
        signer = client(publicEndpoint, accessKey, secretKey);
        this.bucket = bucket;
    }

    private MinioClient client(String endpoint, String key, String secret) {
        // demo/test 可不启用对象存储；首次上传时明确报告服务不可用。
        if (key.isBlank() || secret.isBlank()) return null;
        return MinioClient.builder()
                .endpoint(endpoint)
                .credentials(key, secret)
                .region("us-east-1")
                .build();
    }

    private void ensureBucket() throws Exception {
        if (storage.bucketExists(BucketExistsArgs.builder().bucket(bucket).build())) return;
        try {
            storage.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
        } catch (io.minio.errors.ErrorResponseException ex) {
            // 首次上传可能跨进程并行建桶；仅接受本账号已成功创建这一种结果。
            if (!"BucketAlreadyOwnedByYou".equals(ex.errorResponse().code())) throw ex;
        }
    }

    public void put(String digest, String type, byte[] bytes) {
        putObject("items/" + digest, type, bytes);
    }

    void putEvidence(String key, ImageContent image) {
        putObject("evidence/" + key, image.type(), image.bytes());
    }

    private void putObject(String key, String type, byte[] bytes) {
        if (storage == null) throw BusinessError.upload("图片存储尚未配置");
        try {
            ensureBucket();
            // 同内容使用同一不可变对象名，重试、跨商品上传均不会产生额外对象键。
            storage.putObject(
                    PutObjectArgs.builder()
                            .bucket(bucket)
                            .object(key)
                            .contentType(type)
                            .stream(new ByteArrayInputStream(bytes), bytes.length, -1)
                            .build());
        } catch (Exception ex) {
            String code =
                    ex instanceof io.minio.errors.ErrorResponseException response
                            ? response.errorResponse().code()
                            : ex.getClass().getSimpleName();
            log.warn("商品图片写入失败，存储错误码 {}", code);
            throw BusinessError.upload("图片上传失败，请重试");
        }
    }

    public String url(String digest) {
        return signedUrl("items/" + digest, 24 * 60);
    }

    String evidenceUrl(String key) {
        return signedUrl("evidence/" + key, 15);
    }

    private String signedUrl(String key, int minutes) {
        if (signer == null) throw BusinessError.upload("图片存储尚未配置");
        try {
            return signer.getPresignedObjectUrl(
                    GetPresignedObjectUrlArgs.builder()
                            .method(Method.GET)
                            .bucket(bucket)
                            .object(key)
                            .expiry(minutes, TimeUnit.MINUTES)
                            .build());
        } catch (Exception ex) {
            throw BusinessError.upload("图片链接暂时不可用");
        }
    }
}
