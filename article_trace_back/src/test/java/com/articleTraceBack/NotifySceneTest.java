package com.articleTraceBack;

import com.articleTraceBack.constant.NotifyScene;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** CONST-4：通知场景单一来源，键与 notification.scenes 保持一致 */
class NotifySceneTest {

    private static final Set<String> CHANNELS = Set.of("inbox", "mail", "both", "none");

    @Test
    @SuppressWarnings("unchecked")
    void keysAreUniqueAndCoverConfiguredScenes() throws Exception {
        Set<String> enumKeys = Arrays.stream(NotifyScene.values())
                .map(NotifyScene::key)
                .collect(Collectors.toSet());
        assertEquals(NotifyScene.values().length, enumKeys.size(), "场景键不能重复");
        for (NotifyScene scene : NotifyScene.values()) {
            assertNotNull(scene.inboxType());
            assertTrue(CHANNELS.contains(scene.defaultChannel()), "渠道约定不合法: " + scene);
            assertEquals(scene, NotifyScene.fromKey(scene.key()));
        }
        try (InputStream in = NotifySceneTest.class.getResourceAsStream("/application.yml")) {
            assertNotNull(in, "测试配置 application.yml 必须在 classpath 上");
            Map<String, Object> root = new Yaml().load(in);
            Map<String, Object> notification = (Map<String, Object>) root.get("notification");
            Map<String, Object> scenes = (Map<String, Object>) notification.get("scenes");
            assertEquals(enumKeys, scenes.keySet(), "notification.scenes 的键必须与 NotifyScene 完全一致");
        }
    }
}
