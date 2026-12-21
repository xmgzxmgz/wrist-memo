package com.nieck.wristmemo.wear;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** S3 兼容存储直传（AWS SigV4，path-style）：七牛 Kodo / 阿里云 OSS S3 兼容 / MinIO / Cloudflare R2 等。 */
public final class S3Uploader {
    private S3Uploader() {}

    public static final class Config {
        public final String endpoint, bucket, region, accessKey, secretKey, prefix;
        public Config(String endpoint, String bucket, String region, String accessKey, String secretKey, String prefix) {
            this.endpoint = trimSlash(endpoint);
            this.bucket = bucket;
            this.region = region;
            this.accessKey = accessKey;
            this.secretKey = secretKey;
            this.prefix = prefix == null ? "" : prefix;
        }
        public boolean valid() {
            return !endpoint.isEmpty() && !bucket.isEmpty() && !region.isEmpty()
                    && !accessKey.isEmpty() && !secretKey.isEmpty();
        }
        static String trimSlash(String s) {
            s = s == null ? "" : s.trim();
            while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
            return s;
        }
    }

    /** 上传成功返回 true。objectKey 形如 rec/wm-xxx.opus */
    public static boolean upload(Config cfg, File file, String objectKey) {
        HttpURLConnection conn = null;
        try {
            byte[] body = readAll(file);
            URL url = new URL(cfg.endpoint + "/" + cfg.bucket + "/" + objectKey);
            String host = url.getHost() + (url.getPort() > 0 && url.getPort() != url.getDefaultPort() ? ":" + url.getPort() : "");
            String now = amzDate(new Date());
            String date = now.substring(0, 8);
            String payloadHash = hex(sha256(body));
            String canonicalUri = url.getPath();
            String canonicalHeaders = "host:" + host + "\n"
                    + "x-amz-content-sha256:" + payloadHash + "\n"
                    + "x-amz-date:" + now + "\n";
            String signedHeaders = "host;x-amz-content-sha256;x-amz-date";
            String canonicalRequest = "PUT\n" + canonicalUri + "\n\n" + canonicalHeaders + "\n" + signedHeaders + "\n" + payloadHash;
            String scope = date + "/" + cfg.region + "/s3/aws4_request";
            String stringToSign = "AWS4-HMAC-SHA256\n" + now + "\n" + scope + "\n" + hex(sha256(canonicalRequest.getBytes(StandardCharsets.UTF_8)));
            byte[] kSecret = ("AWS4" + cfg.secretKey).getBytes(StandardCharsets.UTF_8);
            byte[] kDate = hmac(kSecret, date);
            byte[] kRegion = hmac(kDate, cfg.region);
            byte[] kService = hmac(kRegion, "s3");
            byte[] kSigning = hmac(kService, "aws4_request");
            String signature = hex(hmac(kSigning, stringToSign));
            String auth = "AWS4-HMAC-SHA256 Credential=" + cfg.accessKey + "/" + scope
                    + ", SignedHeaders=" + signedHeaders + ", Signature=" + signature;

            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("PUT");
            conn.setDoOutput(true);
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(20000);
            conn.setRequestProperty("Host", host);
            conn.setRequestProperty("x-amz-date", now);
            conn.setRequestProperty("x-amz-content-sha256", payloadHash);
            conn.setRequestProperty("Authorization", auth);
            conn.setRequestProperty("Content-Type", "application/octet-stream");
            conn.setFixedLengthStreamingMode(body.length);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body);
            }
            int code = conn.getResponseCode();
            return code >= 200 && code < 300;
        } catch (Exception e) {
            e.printStackTrace();
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static byte[] readAll(File f) throws Exception {
        try (InputStream in = new FileInputStream(f); ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toByteArray();
        }
    }

    private static String amzDate(Date d) {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US);
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
        return sdf.format(d);
    }

    private static byte[] sha256(byte[] data) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(data);
    }

    private static byte[] hmac(byte[] key, String msg) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(msg.getBytes(StandardCharsets.UTF_8));
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format("%02x", x & 0xff));
        return sb.toString();
    }
}
