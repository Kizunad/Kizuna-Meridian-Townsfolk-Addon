package dev.kizuna.meridian.townsfolk.rules;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.Test;

/** 九家铺子的货单：按编号用到的别仓物品都写了硬依赖，本仓的标签都在，掌柜的背囊摆得下。 */
public class ShopWaresTest {
    private static final List<String> SHOPS = List.of("apothecary", "bookshop", "general", "inn", "pawnshop",
            "post_stable", "smithy", "tavern", "teastall");
    /** 物品编号的命名空间归哪个模组；原版不用写依赖。 */
    private static final Map<String, String> OWNER = Map.of("meridian_food", "meridian_food",
            "meridian_medical", "meridian_medical", "bs3d_gear", "bs3d_gear", "bs3d", "backpack_storage_3d",
            "meridian_wild_beasts", "meridian_wild_beasts");
    private static final Pattern STACK = Pattern.compile("\"id\"\\s*:\\s*\"([a-z0-9_]+):([a-z0-9_/]+)\"");
    private static final Pattern OWN_TAG = Pattern.compile("\"tag\"\\s*:\\s*\"meridian_townsfolk:([a-z0-9_/]+)\"");
    private static final Pattern BEAST_TAG = Pattern.compile("\"meridian_townsfolk:buys/beast/([a-z_]+)\"");
    private static final Pattern TAGGED = Pattern.compile("\"([a-z0-9_]+):([a-z0-9_/]+)\"");
    /** 杂货铺二十行、药铺六行、当铺四行；驴皮两家都收。 */
    private static final int BEAST_ROWS = 30;
    private static final Pattern BAG_TAG = Pattern.compile("\"tag\"\\s*:\\s*\"meridian_merchants:wares/bags/");
    private static final Pattern TOOL_TAG = Pattern.compile("\"tag\"\\s*:\\s*\"meridian_merchants:wares/worktools/");
    private static final Pattern DAILY = Pattern.compile("\"daily\"\\s*:\\s*(\\d+)");
    private static final Pattern TILL = Pattern.compile("\"till\"\\s*:\\s*(\\d+)");
    /** 掌柜背囊的格数（生物背囊两排九格）和一叠铜钱的枚数。 */
    private static final int BAG_SLOTS = 18;
    private static final int CASH_STACK = 64;

    private static String read(String path) throws IOException {
        try (InputStream in = ShopWaresTest.class.getResourceAsStream(path)) {
            assertNotNull("仓里没有 " + path, in);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static int number(Pattern pattern, String text, String what) {
        var matcher = pattern.matcher(text);
        assertTrue("没写 " + what, matcher.find());
        return Integer.parseInt(matcher.group(1));
    }

    @Test
    public void everyForeignItemComesFromADeclaredDependency() throws IOException {
        String mod = read("/fabric.mod.json");
        for (String shop : SHOPS) {
            String text = read("/data/meridian_townsfolk/merchant/" + shop + ".json");
            var matcher = STACK.matcher(text);
            while (matcher.find()) {
                String space = matcher.group(1);
                if (space.equals("minecraft")) {
                    continue;
                }
                String owner = OWNER.get(space);
                assertNotNull(shop + " 卖的 " + matcher.group() + " 不知道归哪个模组", owner);
                assertTrue(shop + " 用到 " + owner + " 的物品，fabric.mod.json 里没写这条硬依赖",
                        mod.contains("\"" + owner + "\""));
            }
            if (BAG_TAG.matcher(text).find()) {
                assertTrue(shop + " 卖背包，fabric.mod.json 里没写背包仓的硬依赖",
                        mod.contains("\"backpack_storage_3d\""));
            }
            if (TOOL_TAG.matcher(text).find()) {
                assertTrue(shop + " 卖随身器具，fabric.mod.json 里没写器具仓的硬依赖",
                        mod.contains("\"bs3d_worktools\""));
            }
        }
    }

    @Test
    public void everyOwnTagIsShipped() throws IOException {
        for (String shop : SHOPS) {
            var matcher = OWN_TAG.matcher(read("/data/meridian_townsfolk/merchant/" + shop + ".json"));
            while (matcher.find()) {
                read("/data/meridian_townsfolk/tags/item/" + matcher.group(1) + ".json");
            }
        }
    }

    /** 野兽身上的东西和拿它们做的：每样一个标签，标签里点名的物品都来自写了硬依赖的仓。 */
    @Test
    public void everyBeastTagNamesOneItemOfADeclaredDependency() throws IOException {
        String mod = read("/fabric.mod.json");
        int rows = 0;
        for (String shop : SHOPS) {
            var matcher = BEAST_TAG.matcher(read("/data/meridian_townsfolk/merchant/" + shop + ".json"));
            while (matcher.find()) {
                String tag = read("/data/meridian_townsfolk/tags/item/buys/beast/" + matcher.group(1) + ".json");
                var item = TAGGED.matcher(tag);
                assertTrue(matcher.group(1) + " 里没有物品", item.find());
                assertTrue(matcher.group(1) + " 点的 " + item.group() + " 没写硬依赖",
                        mod.contains("\"" + OWNER.get(item.group(1)) + "\""));
                assertTrue(matcher.group(1) + " 不止一样东西", !item.find());
                rows++;
            }
        }
        assertEquals("野兽东西的收购行数", BEAST_ROWS, rows);
    }

    @Test
    public void theDaysGoodsAndTheTillFitTheKeepersBag() throws IOException {
        for (String shop : SHOPS) {
            String text = read("/data/meridian_townsfolk/merchant/" + shop + ".json");
            int daily = number(DAILY, text, shop + " 的每日样数");
            int till = number(TILL, text, shop + " 的钱匣");
            int used = daily + (till + CASH_STACK - 1) / CASH_STACK;
            // 留两格给客人卖进来的东西，不然头一笔就说放不下。
            assertTrue(shop + " 的货和钱要占 " + used + " 格，背囊只有 " + BAG_SLOTS + " 格",
                    used <= BAG_SLOTS - 2);
        }
    }

    /** 掌柜死在玩家手上，接任的那位头一回见他要说一句；九家各说各的，中英都有。 */
    @Test
    public void everySuccessorSpeaksOfHisPredecessorInHisOwnWords() throws IOException {
        for (String lang : List.of("zh_cn", "en_us")) {
            String words = read("/assets/meridian_townsfolk/lang/" + lang + ".json");
            var said = new java.util.HashSet<String>();
            for (String shop : SHOPS) {
                String key = "merchant.meridian_townsfolk." + shop + ".successor.predecessor";
                var line = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"(.+)\"").matcher(words);
                assertTrue(lang + " 缺 " + key, line.find());
                assertTrue(lang + " 里 " + shop + " 和别家说的一样", said.add(line.group(1)));
            }
        }
    }
}
