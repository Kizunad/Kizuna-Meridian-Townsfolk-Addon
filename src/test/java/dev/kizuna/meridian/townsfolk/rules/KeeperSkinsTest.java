package dev.kizuna.meridian.townsfolk.rules;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.Test;

/** 九家铺子的掌柜：各穿一张自己的皮肤，贴图都在仓里，招呼和店名各写各的。 */
public class KeeperSkinsTest {
    private static final List<String> SHOPS = List.of("apothecary", "bookshop", "general", "inn", "pawnshop",
            "post_stable", "smithy", "tavern", "teastall");
    private static final Pattern SKIN = Pattern.compile("\"skin\"\\s*:\\s*\"meridian_townsfolk:([a-z_]+)\"");

    private static String read(String path) throws IOException {
        try (InputStream in = KeeperSkinsTest.class.getResourceAsStream(path)) {
            assertNotNull("仓里没有 " + path, in);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    public void everyKeeperWearsTheirOwnSkinAndTheTextureIsShipped() throws IOException {
        var worn = new HashSet<String>();
        for (String shop : SHOPS) {
            var matcher = SKIN.matcher(read("/data/meridian_townsfolk/merchant/" + shop + ".json"));
            assertTrue(shop + " 的掌柜没穿镇民仓自己的皮肤", matcher.find());
            String skin = matcher.group(1);
            assertTrue(shop + " 和别家掌柜穿同一张：" + skin, worn.add(skin));
            try (InputStream png = KeeperSkinsTest.class.getResourceAsStream(
                    "/assets/meridian_townsfolk/textures/entity/npc/" + skin + ".png")) {
                assertNotNull("缺贴图 " + skin + ".png", png);
                byte[] head = png.readNBytes(24);
                // PNG 头后面紧跟宽高：玩家皮肤是 64×64。
                assertEquals(skin + " 的宽", 64, ((head[18] & 0xFF) << 8) | (head[19] & 0xFF));
                assertEquals(skin + " 的高", 64, ((head[22] & 0xFF) << 8) | (head[23] & 0xFF));
            }
        }
        assertEquals(SHOPS.size(), worn.size());
    }

    @Test
    public void noTwoKeepersSayTheSameLine() throws IOException {
        for (String lang : List.of("zh_cn", "en_us")) {
            var said = new HashSet<String>();
            var line = Pattern.compile("\"(merchant\\.meridian_townsfolk\\.[a-z_.]+)\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");
            var matcher = line.matcher(read("/assets/meridian_townsfolk/lang/" + lang + ".json"));
            int count = 0;
            int extra = 0;
            while (matcher.find()) {
                // 收旧货折价、收不起贵货、不收和收够了的话只有部分铺子有，不算进每家必备的那些句。
                String key = matcher.group(1);
                if (key.endsWith(".beyond") || key.contains(".worn.") || key.endsWith(".refuse") || key.endsWith(".enough")) {
                    extra++;
                } else {
                    count++;
                }
                assertTrue(lang + " 里这句和别处一样：" + matcher.group(1), said.add(matcher.group(2)));
            }
            assertEquals(lang + " 里掌柜的话条数", SHOPS.size() * 27, count);
            assertEquals(lang + " 里折价、指路和不收的话条数", 11, extra);
        }
    }
}
