package com.articleTraceBack;

import com.articleTraceBack.Utils.BodyImageLimits;
import com.articleTraceBack.constant.ContentLimits;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** CONST-6：测试用 multipart 上限必须能装下正文图片与封面，不再落后于主配置 */
class ContentLimitsTest {

    private static final long ONE_MB = 1024L * 1024L;

    @Test
    @SuppressWarnings("unchecked")
    void testMultipartConfigCoversBodyImagesAndCover() throws Exception {
        try (InputStream in = ContentLimitsTest.class.getResourceAsStream("/application.yml")) {
            assertNotNull(in, "测试配置 application.yml 必须在 classpath 上");
            Map<String, Object> root = new Yaml().load(in);
            Map<String, Object> spring = (Map<String, Object>) root.get("spring");
            Map<String, Object> servlet = (Map<String, Object>) spring.get("servlet");
            Map<String, Object> multipart = (Map<String, Object>) servlet.get("multipart");
            long maxFile = parseBytes(String.valueOf(multipart.get("max-file-size")));
            long maxRequest = parseBytes(String.valueOf(multipart.get("max-request-size")));

            // 正文 JSON（5MB base64 + 开销）与封面（3MB）都要装得下
            assertTrue(maxFile >= BodyImageLimits.MAX_TOTAL_BASE64 + ONE_MB,
                    "multipart max-file-size 需覆盖正文 JSON: " + maxFile);
            assertTrue(maxRequest >= BodyImageLimits.MAX_TOTAL_BASE64 + ContentLimits.COVER_MAX_BYTES + ONE_MB,
                    "multipart max-request-size 需覆盖正文 + 封面: " + maxRequest);
            assertTrue(ContentLimits.AVATAR_MAX_BYTES <= ContentLimits.COVER_MAX_BYTES,
                    "头像上限不应超过封面");
        }
    }

    private static long parseBytes(String value) {
        String v = value.trim().toUpperCase(Locale.ROOT);
        long multiplier = 1;
        if (v.endsWith("MB")) {
            multiplier = ONE_MB;
            v = v.substring(0, v.length() - 2);
        } else if (v.endsWith("KB")) {
            multiplier = 1024L;
            v = v.substring(0, v.length() - 2);
        } else if (v.endsWith("B")) {
            v = v.substring(0, v.length() - 1);
        }
        return Long.parseLong(v.trim()) * multiplier;
    }
}
