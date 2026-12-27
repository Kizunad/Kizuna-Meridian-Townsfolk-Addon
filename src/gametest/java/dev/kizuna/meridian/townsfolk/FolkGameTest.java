package dev.kizuna.meridian.townsfolk;

import dev.kizuna.meridian.humanoid.fabric.HumanoidReactions;
import dev.kizuna.meridian.inventory.MobInventories;
import dev.kizuna.meridian.merchants.MerchantKind;
import dev.kizuna.meridian.merchants.MerchantKinds;
import dev.kizuna.meridian.merchants.api.TravellingStalls;
import dev.kizuna.meridian.social.Social;
import dev.kizuna.meridian.story.server.MerchantStanding;
import dev.kizuna.meridian.story.server.WuxiaRules;
import dev.kizuna.meridian.town.world.TownStructure;
import dev.kizuna.meridian.townsfolk.rules.Daybook;
import dev.kizuna.meridian.townsfolk.rules.Folk;
import dev.kizuna.meridian.townsfolk.rules.FolkRules;
import dev.kizuna.meridian.townsfolk.rules.Role;
import dev.kizuna.meridian.townsfolk.rules.Station.Stance;
import dev.kizuna.meridian.townsfolk.world.Bodies;
import dev.kizuna.meridian.townsfolk.world.Outfits;
import dev.kizuna.meridian.townsfolk.world.TownRolls;
import dev.kizuna.playeranimation.mobs.MobIdlePoses;
import java.util.HashSet;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.phys.AABB;

/** 镇民在场上的样子：谁在哪、白天夜里、上限、收回、挨打、死了补人、搭话。每条用一块场地当一座小镇。 */
public final class FolkGameTest {
    private static final int TIMEOUT = 600;
    private static final int STRINGS_IN_A_BOW = 3;
    private static final int NOON = 6000;
    private static final int MIDNIGHT = 18000;
    /** 「这段时间里不该有人来」「到齐以后不该再换人」看多久。等人到齐不用它：全服排着落，几条测试一起跑时先后说不准。 */
    private static final int SETTLED = 60;
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("meridian_townsfolk_gametest");
    /** 玩家连着下重手最多几下：落点由伤势那边随机挑，落在手脚上的一下再重也不致命。 */
    private static final int BLOWS = 20;

    private static final Set<String> GOOD_TIERS = Set.of("fine", "forged_light", "forged", "superior");
    private static final int RACKS = 40;

    private static boolean near(Mob mob, BlockPos feet) {
        return mob.position().distanceToSqr(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5) < 1.5 * 1.5;
    }

    @GameTest(maxTicks = TIMEOUT)
    public void guardsKeepTheGateDayAndNight(GameTestHelper test) {
        Plot plot = new Plot(test, Plot.KIND).house("archway", 4, 1, "guard", 2, 2, "guard", 6, 2);
        plot.open(3, MIDNIGHT, 4, 6);
        test.startSequence().thenWaitUntil(() -> {
            List<Mob> guards = plot.settled(Role.GUARD, 2);
            for (Mob guard : guards) {
                var seen = Bodies.sighting(guard).orElseThrow();
                test.assertTrue(seen.at().isPresent() && seen.at().get().chore().equals("post"), "守卫夜里没在岗：" + seen);
                test.assertTrue(near(guard, plot.at(2, 2)) || near(guard, plot.at(6, 2)), "守卫不在牌坊下的岗上：" + guard.position());
                test.assertTrue(!guard.getItemBySlot(EquipmentSlot.MAINHAND).isEmpty(), "守卫手里没有兵器");
                test.assertTrue(HumanoidReactions.profileOf(guard).orElseThrow().guard(), "守卫该是看场子的人");
                test.assertTrue(guard.entityTags().contains(Bodies.TAG), "镇民身体没带标签");
            }
            test.assertTrue(near(guards.get(0), plot.at(2, 2)) != near(guards.get(1), plot.at(2, 2)), "两名守卫站到了同一个岗上");
        }).thenExecute(plot::close);
    }

    @GameTest(maxTicks = TIMEOUT)
    public void aResidentIsUpByDayAndInHisOwnBedAtNight(GameTestHelper test) {
        Plot plot = new Plot(test, Plot.KIND);
        BlockPos bed = plot.bed(6, 5);
        plot.house("home_small", 3, 1, "bed", 6, 5, "work", 1, 5);
        plot.open(3, NOON, 4, 3);
        test.startSequence()
                .thenWaitUntil(() -> {
                    List<Mob> residents = plot.settled(Role.RESIDENT, 1);
                    test.assertTrue(plot.present().size() == 1, "一张床的小屋该住一口人：" + plot.state());
                    test.assertTrue(!residents.getFirst().isSleeping(), "大白天不该睡着");
                })
                .thenExecute(() -> plot.pin(3, MIDNIGHT))
                .thenWaitUntil(() -> {
                    Mob resident = plot.one(Role.RESIDENT);
                    test.assertTrue(resident.isSleeping(), "入夜了还没睡下：" + Bodies.sighting(resident).orElseThrow());
                    test.assertTrue(resident.getSleepingPos().orElseThrow().distManhattan(bed) <= 1, "没睡在自己那张床上");
                })
                .thenExecute(() -> plot.pin(4, NOON))
                .thenWaitUntil(() -> {
                    Mob resident = plot.one(Role.RESIDENT);
                    var seen = Bodies.sighting(resident).orElseThrow();
                    test.assertTrue(!resident.isSleeping() && seen.at().isPresent() && seen.at().get().stance() != Stance.SLEEP,
                            "天亮了还没起来做事：" + seen);
                })
                .thenExecute(plot::close);
    }

    /**
     * 镇民走路时原版村民的大脑是开着的，会去认领床、工位、钟：认领了，这一带就被原版当成村庄（袭击、尸潮、刷猫、铁傀儡），
     * 身体收回后那张票还一直占着。这里让一口人在床和做活的地方之间来回走几趟，身边摆着没人占的木桶、钟和另一张床，
     * 每趟走完都看：场地里没有被占的兴趣点，他脑子里也没记下家、工位、集合处。
     */
    @GameTest(maxTicks = 2 * TIMEOUT)
    public void walkingTownsfolkClaimNoBedJobSiteOrBell(GameTestHelper test) {
        Plot plot = new Plot(test, Plot.KIND);
        BlockPos bed = plot.bed(6, 5);
        plot.bed(1, 1);
        test.setBlock(6, 1, 1, Blocks.BARREL);
        test.setBlock(6, 1, 3, Blocks.BELL);
        plot.house("home_small", 3, 1, "bed", 6, 5, "work", 1, 5);
        plot.open(3, NOON, 4, 3);
        int[] trips = new int[1];
        var sequence = test.startSequence().thenWaitUntil(() -> plot.settled(Role.RESIDENT, 1));
        for (int trip = 0; trip < 3; trip++) {
            long day = 3 + trip;
            sequence = sequence
                    .thenExecute(() -> plot.pin(day, MIDNIGHT))
                    .thenWaitUntil(() -> {
                        Mob resident = plot.one(Role.RESIDENT);
                        test.assertTrue(resident.isSleeping() && resident.getSleepingPos().isPresent()
                                && resident.getSleepingPos().get().distManhattan(bed) <= 1, "入夜了还没睡到自己床上：" + plot.state());
                    })
                    .thenExecute(() -> {
                        trips[0]++;
                        test.assertTrue(claims(test, plot).isEmpty(), "走了 " + trips[0] + " 趟（去睡），原版大脑认领了：" + claims(test, plot));
                        plot.pin(day + 1, NOON);
                    })
                    .thenWaitUntil(() -> {
                        Mob resident = plot.one(Role.RESIDENT);
                        var seen = Bodies.sighting(resident);
                        test.assertTrue(!resident.isSleeping() && seen.isPresent() && seen.get().at().isPresent()
                                && seen.get().at().get().stance() != Stance.SLEEP, "天亮了还没起来做事：" + plot.state());
                    })
                    .thenExecute(() -> {
                        trips[0]++;
                        test.assertTrue(claims(test, plot).isEmpty(), "走了 " + trips[0] + " 趟（起来做事），原版大脑认领了：" + claims(test, plot));
                    });
        }
        sequence.thenExecute(plot::close);
    }

    /** 这块场地里被占着的兴趣点（床、工位、钟），加上在场的人脑子里记着的家、工位、集合处；都没有是空串。 */
    private static String claims(GameTestHelper test, Plot plot) {
        StringBuilder found = new StringBuilder();
        var bounds = test.getBounds();
        test.getLevel().getPoiManager().getInSquare(type -> true, plot.at(4, 4), 8, PoiManager.Occupancy.IS_OCCUPIED)
                .filter(record -> bounds.contains(net.minecraft.world.phys.Vec3.atCenterOf(record.getPos())))
                .forEach(record -> found.append("被占的 ").append(record.getPoiType().getRegisteredName()).append(' ')
                        .append(record.getPos().toShortString()).append("；"));
        for (Mob mob : plot.present()) {
            for (var memory : List.of(MemoryModuleType.HOME, MemoryModuleType.JOB_SITE, MemoryModuleType.POTENTIAL_JOB_SITE,
                    MemoryModuleType.MEETING_POINT)) {
                if (mob.getBrain().hasMemoryValue(memory)) {
                    found.append("他记着 ").append(memory).append('=').append(mob.getBrain().getMemory(memory).orElse(null)).append("；");
                }
            }
        }
        if (found.length() > 0) {
            found.append("这里算不算村庄：").append(test.getLevel().isVillage(plot.at(4, 4)));
        }
        return found.toString();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void neverMoreBodiesThanTheCap(GameTestHelper test) {
        Plot plot = new Plot(test, Plot.CROWDED)
                .house("archway", 4, 1, "guard", 1, 1, "guard", 6, 1)
                .house("escort", 4, 1, "stage", 2, 5, "walk", 5, 5, "walk", 6, 6, "bed", 1, 6, "bed", 2, 6)
                .house("ancestral", 4, 1, "altar", 3, 3, "walk", 5, 3);
        plot.open(3, NOON, 4, 4);
        Set<UUID> ever = new HashSet<>();
        int[] ticks = {0};
        test.onEachTick(() -> {
            ticks[0]++;
            plot.present().forEach(mob -> ever.add(mob.getUUID()));
            test.assertTrue(plot.present().size() <= 2, "超过上限：在场 " + plot.present().size());
        });
        test.startSequence()
                .thenWaitUntil(() -> test.assertTrue(plot.present().size() == 2, "名册上有六个人，上限两个：" + plot.state()))
                // 到齐以后再看上一阵：不该有人被换下去、换上来。
                .thenIdle(SETTLED * 2)
                .thenExecute(() -> {
                    test.assertTrue(plot.present().size() == 2, "到齐以后人数变了：" + plot.state());
                    test.assertTrue(ever.size() == 2, "在场的人不该来回换：先后出现过 " + ever.size() + " 个");
                    plot.close();
                });
    }

    @GameTest(maxTicks = TIMEOUT)
    public void bodiesGoBackToTheRollWhenThePlayerLeaves(GameTestHelper test) {
        Plot plot = new Plot(test, Plot.KIND).house("archway", 4, 1, "guard", 2, 2, "guard", 6, 2);
        plot.open(3, NOON, 4, 6);
        Mob[] first = new Mob[1];
        test.startSequence()
                .thenWaitUntil(() -> first[0] = plot.settled(Role.GUARD, 2).getFirst())
                .thenExecute(plot::leave)
                .thenWaitUntil(() -> test.assertTrue(plot.present().isEmpty(), "玩家走了，身体还留着"))
                .thenExecute(() -> {
                    test.assertTrue(Bodies.sighting(first[0]).isEmpty(), "收回的身体不该还认作镇民");
                    plot.come(4, 6);
                })
                .thenWaitUntil(() -> test.assertTrue(plot.present(Role.GUARD).size() == 2, "玩家回来，守卫没再到岗：" + plot.state()))
                .thenExecute(plot::close);
    }

    /** 打过他的事记在他这个人身上，不是记在那具身体上：玩家走远、身体收回，再回来他还记得。 */
    @GameTest(maxTicks = TIMEOUT)
    public void aStruckPersonStillRemembersAfterGoingBackToTheRoll(GameTestHelper test) {
        Plot plot = new Plot(test, Plot.KIND).house("archway", 4, 1, "guard", 2, 2, "guard", 6, 2);
        plot.open(3, NOON, 4, 6);
        Mob[] first = new Mob[1];
        String[] mark = new String[1];
        test.startSequence()
                .thenWaitUntil(() -> first[0] = plot.settled(Role.GUARD, 2).getFirst())
                .thenExecute(() -> {
                    // 江湖往来记仇的写法：实体标签「谁、哪一刻」。
                    mark[0] = "meridian_social.struck=" + plot.player().getUUID() + "@" + test.getLevel().getGameTime();
                    first[0].addTag(mark[0]);
                    plot.leave();
                })
                .thenWaitUntil(() -> test.assertTrue(plot.present().isEmpty(), "玩家走了，身体还留着"))
                .thenExecute(() -> plot.come(4, 6))
                .thenWaitUntil(() -> {
                    test.assertTrue(plot.present(Role.GUARD).size() == 2, "玩家回来，守卫没再到岗：" + plot.state());
                    // 取不到就算这一刻没过，不在空表上直接取（会把整台测试服带崩）。
                    List<Mob> back = plot.present(Role.GUARD).stream().filter(mob -> mob.getUUID().equals(first[0].getUUID())).toList();
                    test.assertTrue(back.size() == 1, "回来的两位里没有原来那个人");
                    test.assertTrue(back.getFirst() != first[0], "该是新落的身体");
                    test.assertTrue(back.getFirst().entityTags().contains(mark[0]),
                            "走远再回来，他把挨过打的事忘了：" + back.getFirst().entityTags());
                    long marked = plot.present(Role.GUARD).stream().filter(mob -> mob.entityTags().contains(mark[0])).count();
                    test.assertTrue(marked == 1, "没挨过打的那位不该记这笔");
                })
                .thenExecute(plot::close);
    }

    /** 床（床头那格）记着有人，床上却没有睡着的人：卡住了。 */
    private static boolean stuck(GameTestHelper test, BlockPos head) {
        var state = test.getLevel().getBlockState(head);
        return state.getBlock() instanceof BedBlock && state.getValue(BedBlock.OCCUPIED)
                && test.getLevel().getEntitiesOfClass(LivingEntity.class, new AABB(head).inflate(1.5),
                        sleeper -> sleeper.isSleeping() && sleeper.getSleepingPos().filter(head::equals).isPresent()).isEmpty();
    }

    /**
     * 夜里在镇上存档退出再进来：睡着的镇民连同睡姿存在区块里，重进后没人认，被清掉。清之前要先让他起床，
     * 不然那张床一直算有人，以后每晚床的主人都只能站在床边。这里睡下以后丢掉在场记录走一遍清理，
     * 看床空出来、当晚重新落下的人照常睡上；再把床硬标成有人（旧档里已经卡住的床），下一晚也照常睡得上。
     */
    @GameTest(maxTicks = 2 * TIMEOUT)
    public void aBedIsFreeAgainAfterItsSleeperIsClearedAway(GameTestHelper test) {
        Plot plot = new Plot(test, Plot.KIND);
        BlockPos foot = plot.bed(6, 5);
        BlockPos head = foot.south();
        plot.house("home_small", 3, 1, "bed", 6, 5, "work", 1, 5);
        plot.open(3, MIDNIGHT, 4, 3);
        Mob[] first = new Mob[1];
        String[] mark = new String[1];
        test.startSequence()
                .thenWaitUntil(() -> {
                    Mob resident = plot.one(Role.RESIDENT);
                    test.assertTrue(resident.isSleeping() && resident.getSleepingPos().filter(head::equals).isPresent(),
                            "入夜了还没睡到自己床上：" + plot.state());
                    first[0] = resident;
                })
                .thenExecute(() -> {
                    test.assertTrue(test.getLevel().getBlockState(head).getValue(BedBlock.OCCUPIED), "人睡下了，床却没记有人");
                    // 退服前挨过打的：没人认的身体清掉时，这笔也要并进名册。
                    mark[0] = "meridian_social.struck=" + plot.player().getUUID() + "@" + test.getLevel().getGameTime();
                    first[0].addTag(mark[0]);
                    Bodies.strand(plot.town());
                })
                .thenWaitUntil(() -> {
                    test.assertTrue(first[0].isRemoved(), "没人认的身体没清掉");
                    test.assertTrue(!stuck(test, head), "睡着的人清掉了，床还记着有人");
                })
                .thenWaitUntil(() -> {
                    Mob resident = plot.one(Role.RESIDENT);
                    test.assertTrue(resident != first[0], "该是照名册重新落的身体");
                    test.assertTrue(resident.isSleeping() && resident.getSleepingPos().filter(head::equals).isPresent(),
                            "清掉以后当晚没再睡上这张床：" + plot.state());
                    test.assertTrue(resident.entityTags().contains(mark[0]), "清掉重落以后，他把挨过打的事忘了：" + resident.entityTags());
                })
                .thenExecute(() -> plot.pin(4, NOON))
                .thenWaitUntil(() -> {
                    Mob resident = plot.one(Role.RESIDENT);
                    var seen = Bodies.sighting(resident).orElseThrow();
                    test.assertTrue(!resident.isSleeping() && seen.at().isPresent(), "天亮了还没起来：" + plot.state());
                })
                .thenExecute(() -> {
                    var level = test.getLevel();
                    level.setBlock(head, level.getBlockState(head).setValue(BedBlock.OCCUPIED, true), 3);
                    test.assertTrue(stuck(test, head), "没能把床摆成卡住的样子");
                    plot.pin(4, MIDNIGHT);
                })
                .thenWaitUntil(() -> {
                    Mob resident = plot.one(Role.RESIDENT);
                    test.assertTrue(resident.isSleeping() && resident.getSleepingPos().filter(head::equals).isPresent(),
                            "床被标成有人以后，第二晚睡不上了：" + plot.state());
                })
                .thenExecute(plot::close);
    }

    private static List<String> poses(Mob mob) {
        return mob.entityTags().stream().filter(tag -> tag.startsWith(MobIdlePoses.CALM_PREFIX)).sorted().toList();
    }

    /**
     * 白天在岗位上做活的人不干站着：按活计摆一种平和站姿（专用的活计剪辑到货前先这样）。
     * 看祠人上香时拢着袖；夜里坐着守夜不归平和待机管，身上不留指定的姿态。
     */
    @GameTest(maxTicks = 2 * TIMEOUT)
    public void aWorkingPersonTakesAPoseAndDropsItWhenTheWorkIsDone(GameTestHelper test) {
        Plot plot = new Plot(test, Plot.KIND);
        test.setBlock(6, 1, 6, Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH));
        plot.house("ancestral", 4, 1, "altar", 2, 5, "seat", 6, 6);
        plot.open(3, MIDNIGHT, 4, 3);
        Mob[] who = new Mob[1];
        long[] day = {4};
        test.startSequence()
                .thenWaitUntil(() -> {
                    Mob elder = plot.one(Role.ELDER);
                    test.assertTrue(elder.isPassenger(), "夜里没坐下守夜：" + plot.state());
                    who[0] = elder;
                })
                .thenExecute(() -> {
                    test.assertTrue(poses(who[0]).isEmpty(), "坐着守夜的人不该指定站姿：" + poses(who[0]));
                    Folk folk = Bodies.sighting(who[0]).orElseThrow().folk();
                    int tick = -1;
                    for (; day[0] < 7 && tick < 0; day[0]++) {
                        for (int step = 0; step * Daybook.SPELL < Daybook.NIGHT; step++) {
                            int at = (NOON + step * Daybook.SPELL) % Daybook.NIGHT;
                            if (Bodies.wish(plot.town(), folk, day[0], at).orElseThrow().chore().equals("incense")) {
                                tick = at;
                                break;
                            }
                        }
                        if (tick >= 0) {
                            break;
                        }
                    }
                    test.assertTrue(tick >= 0, "连着三天白天没有一个时辰去上香");
                    plot.pin(day[0], tick);
                })
                .thenWaitUntil(() -> {
                    var seen = Bodies.sighting(who[0]);
                    test.assertTrue(seen.isPresent() && seen.get().at().isPresent()
                            && seen.get().at().get().chore().equals("incense"), "白天没到香案前：" + plot.state());
                    test.assertTrue(poses(who[0]).equals(List.of(MobIdlePoses.CALM_PREFIX + "sleeves")),
                            "上香的人该拢着袖，身上指定的是：" + poses(who[0]));
                })
                .thenExecute(() -> plot.pin(day[0], MIDNIGHT))
                .thenWaitUntil(() -> {
                    test.assertTrue(who[0].isPassenger(), "入夜没回凳子上：" + plot.state());
                    test.assertTrue(poses(who[0]).isEmpty(), "不做活了，指定的站姿还留着：" + poses(who[0]));
                })
                .thenExecute(plot::close);
    }

    /**
     * 身体不是镇民仓收走的（所在区块卸掉了）：他记着的仇一样抄进名册，下回落的身体还记得。
     * 这里直接把身体删掉当作被别处收走。
     */
    @GameTest(maxTicks = TIMEOUT)
    public void aStruckPersonStillRemembersWhenHisBodyIsTakenAwayElsewhere(GameTestHelper test) {
        Plot plot = new Plot(test, Plot.KIND).house("archway", 4, 1, "guard", 2, 2, "guard", 6, 2);
        plot.open(3, NOON, 4, 6);
        Mob[] first = new Mob[1];
        String[] mark = new String[1];
        test.startSequence()
                .thenWaitUntil(() -> first[0] = plot.settled(Role.GUARD, 2).getFirst())
                .thenExecute(() -> {
                    mark[0] = "meridian_social.struck=" + plot.player().getUUID() + "@" + test.getLevel().getGameTime();
                    first[0].addTag(mark[0]);
                    first[0].discard();
                })
                .thenWaitUntil(() -> {
                    List<Mob> back = plot.present(Role.GUARD).stream()
                            .filter(mob -> mob != first[0] && mob.getUUID().equals(first[0].getUUID())).toList();
                    test.assertTrue(back.size() == 1, "被收走的那位没再落回来：" + plot.state());
                    test.assertTrue(back.getFirst().entityTags().contains(mark[0]),
                            "身体被别处收走再回来，他把挨过打的事忘了：" + back.getFirst().entityTags());
                })
                .thenExecute(plot::close);
    }

    /** 玩家下重手打得死镇民：镇上杀人有人记得、空位补人，都靠这个。 */
    @GameTest(maxTicks = TIMEOUT)
    public void aPlayersHeavyBlowKillsATownsperson(GameTestHelper test) {
        Plot plot = new Plot(test, Plot.KIND).house("ancestral", 4, 1, "altar", 6, 6);
        plot.open(10, NOON, 4, 4);
        test.startSequence()
                .thenWaitUntil(() -> plot.settled(Role.ELDER, 1))
                .thenExecute(() -> {
                    Mob elder = plot.one(Role.ELDER);
                    float before = elder.getHealth();
                    int blows = strikeDown(test, elder, plot);
                    test.assertTrue(!elder.isAlive(), "玩家连下 " + BLOWS + " 下 1000 点的重手没打死看祠人：原有 " + before + "，还剩 " + elder.getHealth());
                    LOGGER.info("玩家打死看祠人用了 {} 下", blows);
                })
                .thenExecute(plot::close);
    }

    @GameTest(maxTicks = TIMEOUT)
    public void aStruckCivilianRunsAndAStruckGuardFights(GameTestHelper test) {
        Plot plot = new Plot(test, Plot.KIND)
                .house("archway", 4, 1, "guard", 1, 1)
                .house("ancestral", 4, 1, "altar", 6, 6);
        plot.open(3, NOON, 4, 4);
        test.startSequence()
                // 两个人都站定了再动手：后面要看的是「挨了打就不照日程站着了」。
                .thenWaitUntil(() -> {
                    plot.settled(Role.GUARD, 1);
                    plot.settled(Role.ELDER, 1);
                })
                .thenExecute(() -> {
                    Mob guard = plot.one(Role.GUARD);
                    Mob elder = plot.one(Role.ELDER);
                    test.assertTrue(HumanoidReactions.profileOf(elder).orElseThrow().kind() == HumanoidReactions.Kind.FLEE, "平民该是逃的");
                    test.assertTrue(HumanoidReactions.profileOf(guard).orElseThrow().kind() == HumanoidReactions.Kind.FIGHT, "守卫该是还手的");
                    var blow = test.getLevel().damageSources().playerAttack(plot.player());
                    elder.hurtServer(test.getLevel(), blow, 1F);
                    guard.hurtServer(test.getLevel(), blow, 1F);
                })
                .thenWaitUntil(() -> {
                    Mob guard = plot.one(Role.GUARD);
                    Mob elder = plot.one(Role.ELDER);
                    test.assertTrue(HumanoidReactions.busy(elder), "平民挨了打没反应");
                    test.assertTrue(Bodies.sighting(elder).orElseThrow().at().isEmpty(), "挨了打还照日程站着");
                    test.assertTrue(HumanoidReactions.busy(guard), "守卫挨了打没反应");
                })
                .thenExecute(plot::close);
    }

    /** 玩家连着下重手，回报打到第几下人死了；到头没死回报 BLOWS。每下之间清掉无敌帧。 */
    private static int strikeDown(GameTestHelper test, Mob mob, Plot plot) {
        var blow = test.getLevel().damageSources().playerAttack(plot.player());
        int blows = 0;
        while (mob.isAlive() && blows < BLOWS) {
            mob.invulnerableTime = 0;
            mob.hurtServer(test.getLevel(), blow, 1000F);
            blows++;
        }
        return blows;
    }

    @GameTest(maxTicks = TIMEOUT)
    public void aSlainPersonLeavesHisPlaceEmptyUntilSomeoneNewComes(GameTestHelper test) {
        Plot plot = new Plot(test, Plot.KIND).house("ancestral", 4, 1, "altar", 6, 6);
        String town = plot.open(10, NOON, 4, 4);
        UUID[] old = new UUID[1];
        String[] how = new String[1];
        test.startSequence()
                .thenWaitUntil(() -> plot.settled(Role.ELDER, 1))
                .thenExecute(() -> {
                    Mob elder = plot.one(Role.ELDER);
                    old[0] = elder.getUUID();
                    // 血量是从身体投回来的，setHealth(0) 不作数；要他死只能真打死。
                    how[0] = "玩家 " + strikeDown(test, elder, plot) + " 下打死的";
                    test.assertTrue(!elder.isAlive(), "玩家连下 " + BLOWS + " 下重手没打死，还剩 " + elder.getHealth());
                })
                .thenExecuteAfter(SETTLED, () -> {
                    test.assertTrue(plot.present().isEmpty(), "人死了，当天不该有人顶上（" + how[0] + "）：" + plot.state());
                    var vacancy = TownRolls.get(test.getLevel()).vacancy(town, 0);
                    test.assertTrue(vacancy.generation() == 1 && vacancy.until() == 10 + FolkRules.VACANT_DAYS, "空位没记对：" + vacancy);
                    plot.pin(10 + FolkRules.VACANT_DAYS - 1, NOON);
                })
                .thenExecuteAfter(SETTLED, () -> {
                    test.assertTrue(plot.present().isEmpty(), "还没到日子就来了新人：" + plot.state());
                    plot.pin(10 + FolkRules.VACANT_DAYS, NOON);
                })
                .thenWaitUntil(() -> {
                    test.assertTrue(!plot.one(Role.ELDER).getUUID().equals(old[0]), "新来的该是另一个人");
                })
                .thenExecute(plot::close);
    }

    @GameTest(maxTicks = TIMEOUT)
    public void townsfolkCanBeSpokenToAndStayWhileTalking(GameTestHelper test) {
        Plot plot = new Plot(test, Plot.KIND);
        plot.bed(6, 5);
        plot.house("home_small", 3, 1, "bed", 6, 5, "work", 1, 5);
        plot.open(3, NOON, 4, 3);
        Mob[] who = new Mob[1];
        test.startSequence()
                .thenWaitUntil(() -> plot.settled(Role.RESIDENT, 1))
                .thenExecute(() -> {
                    Mob resident = plot.one(Role.RESIDENT);
                    who[0] = resident;
                    test.assertTrue(Social.person(resident).orElseThrow().id()
                            .equals(Identifier.fromNamespaceAndPath(TownsfolkMod.MOD_ID, "resident")), "搭话窗没认出他是镇民");
                    plot.player().snapTo(resident.getX() + 1.5, resident.getY(), resident.getZ(), 90, 0);
                    test.assertTrue(Social.approach(plot.player(), resident), "右键镇民没接成搭话");
                    test.assertTrue(Social.talk(resident).isPresent(), "没谈起来");
                    // 谈着的时候入夜了：他不该撇下人回去睡。
                    plot.pin(3, MIDNIGHT);
                })
                .thenExecuteAfter(SETTLED, () -> {
                    test.assertTrue(Social.talk(who[0]).isPresent(), "谈着谈着散了");
                    test.assertTrue(!who[0].isSleeping(), "谈着的时候回去睡了");
                })
                .thenExecute(plot::close);
    }

    @GameTest(maxTicks = TIMEOUT)
    public void sittingIsOnTheStoolAndStandingUpClearsTheSeat(GameTestHelper test) {
        Plot plot = new Plot(test, Plot.KIND);
        test.setBlock(6, 1, 6, Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH));
        plot.house("ancestral", 4, 1, "altar", 2, 5, "seat", 6, 6);
        // 看祠人夜里坐着守夜。
        plot.open(3, MIDNIGHT, 4, 3);
        Mob[] who = new Mob[1];
        test.startSequence()
                .thenWaitUntil(() -> {
                    Mob elder = plot.one(Role.ELDER);
                    who[0] = elder;
                    test.assertTrue(elder.isPassenger(), "没坐下：" + Bodies.sighting(elder).orElseThrow());
                    test.assertTrue(elder.getVehicle().blockPosition().distManhattan(plot.at(6, 6)) <= 1, "没坐在那张凳子上");
                })
                .thenExecute(() -> {
                    // 白天他也会回这张凳子上歇着（按人、按时辰轮），那样不必起身。挑一个他最想去别处的时辰。
                    Folk folk = Bodies.sighting(who[0]).orElseThrow().folk();
                    // 他的习惯随场地坐标变，场地每趟都不在一处；一个下午六个时辰全坐着的有六十四分之一，所以多翻几天。
                    long day = 4;
                    int tick = NOON;
                    while (Bodies.wish(plot.town(), folk, day, tick).orElseThrow().stance() == Stance.SIT) {
                        tick += Daybook.SPELL;
                        if (Daybook.night(tick)) {
                            day++;
                            tick = NOON;
                            test.assertTrue(day < 12, "八天里没有一个下午的时辰不坐着");
                        }
                    }
                    plot.pin(day, tick);
                })
                .thenWaitUntil(() -> {
                    test.assertTrue(!who[0].isPassenger(), "天亮了还坐着：" + plot.state());
                    test.assertTrue(test.getLevel().getEntities(who[0], test.getBounds().inflate(2),
                            entity -> entity.entityTags().contains("meridian_townsfolk.seat")).isEmpty(), "起身以后座没收走");
                })
                .thenExecute(plot::close);
    }

    @GameTest
    public void nineShopsAreRegisteredForTheTownWithGoodsToShow(GameTestHelper test) {
        for (String shop : List.of("smithy", "apothecary", "bookshop", "general", "tavern", "teastall", "pawnshop", "inn", "post_stable")) {
            MerchantKind kind = MerchantKinds.get(Identifier.fromNamespaceAndPath(TownsfolkMod.MOD_ID, shop)).orElse(null);
            test.assertTrue(kind != null, shop + " 的掌柜没登记上");
            test.assertTrue(kind.settlement().equals(TownStructure.KIND) && kind.house().equals(shop), shop + " 的掌柜没坐在镇里这间屋");
            long goods = kind.wares().stream().mapToLong(ware -> ware.source().stacks().size()).sum();
            test.assertTrue(goods >= kind.daily() || goods >= 3, shop + " 的货单摆不出几样：" + goods);
        }
        test.succeed();
    }

    /** 铁匠铺架上有棉甲和锁子甲，杂货铺有粗货、寻常两档背包：做出来的东西得有地方买。 */
    @GameTest
    public void theSmithySellsArmourAndTheGeneralStoreSellsBags(GameTestHelper test) {
        Set<String> smithy = wareIds("smithy", 0);
        for (String armour : List.of("bs3d_gear:mian_jia_kui", "bs3d_gear:mian_jia_shen", "bs3d_gear:mian_jia_bi",
                "bs3d_gear:mian_jia_tui", "bs3d_gear:suo_zi_dou_mou", "bs3d_gear:suo_zi_shan")) {
            test.assertTrue(smithy.contains(armour), "铁匠铺的货单上没有 " + armour + "：" + smithy);
        }
        long coarse = wareIds("general", 30).stream().filter(id -> id.startsWith("bs3d:")).count();
        long common = wareIds("general", 90).stream().filter(id -> id.startsWith("bs3d:")).count();
        test.assertTrue(coarse >= 3 && common >= 3, "杂货铺的背包没摆上：粗货 " + coarse + " 样、寻常 " + common + " 样");
        test.succeed();
    }

    /** 一家铺子货单上的物品；price 大于零时只看这个价的。 */
    private static Set<String> wareIds(String shop, int price) {
        MerchantKind kind = MerchantKinds.get(Identifier.fromNamespaceAndPath(TownsfolkMod.MOD_ID, shop)).orElseThrow();
        Set<String> ids = new HashSet<>();
        for (var ware : kind.wares()) {
            if (price > 0 && ware.price() != price) {
                continue;
            }
            for (var stack : ware.source().stacks()) {
                ids.add(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
            }
        }
        return ids;
    }

    @GameTest(maxTicks = TIMEOUT)
    public void aKeeperTakesTheCounterOfHisShopInTown(GameTestHelper test) {
        // 柜台四面砌墙加顶：谁也看不见，掌柜当场就位，不必从远处走来。
        for (int x = 4; x <= 6; x++) {
            for (int z = 4; z <= 6; z++) {
                boolean rim = x != 5 || z != 5;
                if (rim) {
                    test.setBlock(x, 1, z, Blocks.STONE);
                    test.setBlock(x, 2, z, Blocks.STONE);
                }
                test.setBlock(x, 3, z, Blocks.STONE);
            }
        }
        Plot plot = new Plot(test, TownStructure.KIND).house("smithy", 1, 1, "counter", 5, 5);
        plot.open(3, NOON, 1, 2);
        String tag = "meridian_merchants.kind=" + TownsfolkMod.MOD_ID + ":smithy";
        test.startSequence()
                .thenWaitUntil(() -> {
                    List<Mob> keepers = test.getLevel().getEntitiesOfClass(Mob.class, test.getBounds(),
                            mob -> mob.entityTags().contains("meridian_merchants.keeper"));
                    test.assertTrue(keepers.size() == 1, "铁匠铺掌柜没入座");
                    test.assertTrue(keepers.getFirst().entityTags().contains(tag), "坐进来的不是镇上铁匠铺的掌柜");
                    test.assertTrue(near(keepers.getFirst(), plot.at(5, 5)), "掌柜没站在柜台后头");
                    keepers.getFirst().discard();
                })
                .thenExecute(plot::close);
    }

    @GameTest
    public void reactionProfilesAreRegistered(GameTestHelper test) {
        test.assertTrue(HumanoidReactions.profile(Outfits.CIVILIAN).isPresent() && HumanoidReactions.profile(Outfits.FIGHTER).isPresent()
                && HumanoidReactions.profile(Outfits.GUARD).isPresent(), "三种挨打反应没登记全");
        test.succeed();
    }

    /** 陈记铁匠铺每天摆的货：木石兵器至多两样，铁器以上至少五样，好兵器至少一样。一人一个编号，摆的货各不相同。 */
    @GameTest
    public void theTownSmithsRackIsMostlyIron(GameTestHelper test) {
        var player = test.makeMockServerPlayerInLevel();
        try {
            for (int shop = 0; shop < RACKS; shop++) {
                var smith = test.spawnWithNoFreeWill(EntityTypes.VILLAGER, 2, 1, 2);
                TravellingStalls.greet(player, smith, Identifier.parse("meridian_townsfolk:smithy"));
                var rack = MobInventories.open(smith).snapshot();
                long plain = onTier(rack, "plain");
                long good = GOOD_TIERS.stream().mapToLong(tier -> onTier(rack, tier)).sum();
                long iron = good + onTier(rack, "common");
                test.assertTrue(plain <= 2 && iron >= 5 && good >= 1,
                        "这家摆了木石 " + plain + " 样，铁器以上 " + iron + " 样，好兵器 " + good + " 样");
                TravellingStalls.close(player, smith);
                smith.discard();
            }
        } finally {
            test.getLevel().getServer().getPlayerList().remove(player);
        }
        test.succeed();
    }

    /** 陈记铁匠铺收回自家卖的各档兵器，都给卖价的四分之一。 */
    @GameTest
    public void theTownSmithBuysBackAtAQuarter(GameTestHelper test) {
        var kind = MerchantKinds.get(Identifier.parse("meridian_townsfolk:smithy")).orElseThrow();
        var tiered = kind.wares().stream().filter(ware -> !ware.tier().isEmpty()).toList();
        test.assertTrue(!tiered.isEmpty(), "货单没分档");
        for (var ware : tiered) {
            var tag = ((MerchantKind.Tagged) ware.source()).tag();
            test.assertTrue(kind.buys().stream().filter(want -> want.tag().equals(tag)).findFirst()
                    .filter(want -> want.price() == ware.price() / 4).isPresent(), ware.tier() + " 档的收价不是卖价的四分之一");
        }
        test.succeed();
    }

    /** 在杂货铺买线做弓、卖回铁匠铺一定亏：最受待见、线还讲下了价，也赚不到。木石的不收。 */
    @GameTest
    public void aBowMadeOfBoughtStringSellsAtALoss(GameTestHelper test) {
        var smith = MerchantKinds.get(Identifier.parse("meridian_townsfolk:smithy")).orElseThrow();
        var general = MerchantKinds.get(Identifier.parse("meridian_townsfolk:general")).orElseThrow();
        long string = general.wares().stream().filter(ware -> ware.source().stacks().stream().anyMatch(stack -> stack.is(Items.STRING)))
                .findFirst().orElseThrow().price();
        long bow = smith.buys().stream().filter(want -> new ItemStack(Items.BOW).is(want.tag())).findFirst().orElseThrow().price();
        test.assertTrue(bow * 10 <= string * STRINGS_IN_A_BOW * 6, "弓收 " + bow + " 文，高过三根线的六成");
        long cheapest = Long.MAX_VALUE;
        long dearest = 0;
        for (int morality = WuxiaRules.MORALITY_MIN; morality <= WuxiaRules.MORALITY_MAX; morality++) {
            var liked = new MerchantStanding.Reputation(morality, OptionalInt.of(MerchantStanding.GOSSIP_LIMIT), OptionalInt.empty());
            var seller = MerchantStanding.judge(general.leaning(), liked);
            var buyer = MerchantStanding.judge(smith.leaning(), liked);
            if (seller.serves()) {
                long ask = seller.ask(string);
                cheapest = Math.min(cheapest, Math.max(1, Math.min(ask - 1, ask * 9 / 10)));
            }
            if (buyer.serves()) {
                dearest = Math.max(dearest, buyer.bid(bow));
            }
        }
        test.assertTrue(dearest < cheapest * STRINGS_IN_A_BOW,
                "三根线最便宜 " + cheapest * STRINGS_IN_A_BOW + " 文，弓最高卖 " + dearest + " 文");
        for (var crude : List.of(Items.WOODEN_SWORD, Items.STONE_SWORD, Items.STONE_AXE)) {
            var want = smith.buys().stream().filter(entry -> new ItemStack(crude).is(entry.tag())).findFirst().orElseThrow();
            test.assertTrue(want.daily() == 0, crude + " 铁匠铺还收");
            var pawnshop = MerchantKinds.get(Identifier.parse("meridian_townsfolk:pawnshop")).orElseThrow();
            test.assertTrue(pawnshop.buys().stream().noneMatch(entry -> new ItemStack(crude).is(entry.tag())), crude + " 当铺还收");
        }
        test.succeed();
    }

    /** 茶摊、酒肆、客栈讲价不用卖货铺子的话。 */
    @GameTest
    public void foodAndLodgingHaveTheirOwnPatter(GameTestHelper test) {
        java.util.Map.of("teastall", MerchantKind.Patter.FARE, "tavern", MerchantKind.Patter.FARE, "inn", MerchantKind.Patter.LODGING,
                "general", MerchantKind.Patter.GOODS).forEach((shop, patter) -> {
            var kind = MerchantKinds.get(Identifier.fromNamespaceAndPath(TownsfolkMod.MOD_ID, shop)).orElseThrow();
            test.assertTrue(kind.patter() == patter, shop + " 用的是 " + kind.patter());
        });
        test.succeed();
    }

    /** 镇上的铺子本钱厚：开张的钱匣收得起上品；磨损过的照样折价，几句话中英都有。 */
    @GameTest
    public void theTownSmithCanPayForTheBestAndMarksDownWear(GameTestHelper test) throws java.io.IOException {
        var kind = MerchantKinds.get(Identifier.parse("meridian_townsfolk:smithy")).orElseThrow();
        int dearest = kind.buys().stream().mapToInt(MerchantKind.Want::price).max().orElseThrow();
        test.assertTrue(kind.till() >= dearest, "钱匣 " + kind.till() + " 文，收不起 " + dearest + " 文的上品");
        var rules = kind.secondhand().orElseThrow();
        for (String lang : List.of("zh_cn", "en_us")) {
            try (var in = TownsfolkMod.class.getResourceAsStream("/assets/meridian_townsfolk/lang/" + lang + ".json")) {
                var words = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                test.assertTrue(words.contains(kind.key() + "beyond") && words.contains(kind.key() + "refuse")
                        && words.contains(kind.key() + "enough") && words.contains(kind.key() + "worn.plain"),
                        lang + " 缺收旧货的话");
                for (var entry : rules.groups()) {
                    test.assertTrue(words.contains(kind.key() + "worn." + entry.group()), lang + " 缺 " + entry.group());
                }
            }
        }
        test.succeed();
    }

    /** 杂货铺、药铺、当铺付不出贵货时各有一句指路的话；杂货铺和药铺眼下就收着这么贵的东西。 */
    @GameTest
    public void threeShopsSendDearGoodsElsewhereInTheirOwnWords(GameTestHelper test) throws java.io.IOException {
        var shops = List.of("general", "apothecary", "pawnshop");
        for (String lang : List.of("zh_cn", "en_us")) {
            try (var in = TownsfolkMod.class.getResourceAsStream("/assets/meridian_townsfolk/lang/" + lang + ".json")) {
                var words = com.google.gson.JsonParser.parseString(new String(in.readAllBytes(),
                        java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
                var lines = new java.util.HashSet<String>();
                for (var shop : shops) {
                    String key = "merchant.meridian_townsfolk." + shop + ".beyond";
                    test.assertTrue(words.has(key) && lines.add(words.get(key).getAsString()), lang + " 缺这句或和别家重了：" + key);
                }
            }
        }
        for (var shop : shops) {
            var kind = MerchantKinds.get(Identifier.fromNamespaceAndPath("meridian_townsfolk", shop)).orElseThrow();
            int dear = kind.dear().orElseThrow();
            test.assertTrue(dear <= kind.till(), shop + " 的贵货价钱比钱匣还高：" + dear);
            test.assertTrue(shop.equals("pawnshop") || kind.buys().stream().anyMatch(want -> want.price() >= dear),
                    shop + " 不收这么贵的东西，这句话说不出口");
        }
        test.succeed();
    }

    private static long onTier(List<ItemStack> rack, String tier) {
        var tag = TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("meridian_merchants", "wares/weapons/" + tier));
        return rack.stream().filter(stack -> stack.is(tag)).count();
    }
}
