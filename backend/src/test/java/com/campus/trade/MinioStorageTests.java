package com.campus.trade;

import static org.junit.jupiter.api.Assertions.*;

import com.campus.trade.service.ItemMediaStore;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

/** 对已配置的私有桶实际写入、签名、下载，验证签名期限和未签名访问边界。 */
@EnabledIfEnvironmentVariable(named = "RUN_MINIO_TEST", matches = "true")
class MinioStorageTests {
    @Test
    void signsAndReadsPrivateObject() throws Exception {
        String endpoint = System.getenv("MINIO_ENDPOINT");
        var store =
                new ItemMediaStore(
                        endpoint,
                        System.getenv().getOrDefault("MINIO_PUBLIC_ENDPOINT", endpoint),
                        System.getenv("MINIO_ACCESS_KEY"),
                        System.getenv("MINIO_SECRET_KEY"),
                        System.getenv("MINIO_BUCKET"));
        byte[] bytes = "campus-trade-storage-test".getBytes(StandardCharsets.UTF_8);
        String digest =
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        store.put(digest, "application/octet-stream", bytes);
        URI signed = URI.create(store.url(digest));
        assertTrue(signed.getQuery().contains("X-Amz-Expires=86400"));
        var client = HttpClient.newHttpClient();
        var response =
                client.send(
                        HttpRequest.newBuilder(signed).GET().build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200, response.statusCode());
        assertArrayEquals(bytes, response.body());
        URI unsigned =
                new URI(signed.getScheme(), signed.getAuthority(), signed.getPath(), null, null);
        assertEquals(
                403,
                client.send(
                                HttpRequest.newBuilder(unsigned).GET().build(),
                                HttpResponse.BodyHandlers.discarding())
                        .statusCode());
    }
}
