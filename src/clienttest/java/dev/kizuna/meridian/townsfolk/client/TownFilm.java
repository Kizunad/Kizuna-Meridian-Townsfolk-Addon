package dev.kizuna.meridian.townsfolk.client;

import dev.kizuna.meridian.social.Social;
import dev.kizuna.meridian.town.world.TownSites;
import dev.kizuna.meridian.town.world.TownStructure;
import dev.kizuna.meridian.townsfolk.rules.Role;
import dev.kizuna.meridian.townsfolk.world.Bodies;
import dev.kizuna.meridian.wildhouses.api.WildHouse;
import dev.kizuna.meridian.wildhouses.api.WildSettlement;
import dev.kizuna.meridian.wildhouses.api.WildSettlements;
import dev.kizuna.meridian.wildhouses.world.SettlementGroundwork;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ServerboundCustomClickActionPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/**
 * 真镇实拍：新开一个世界，等镇子落成，玩家（创造模式，脚踩地）照镇民看得见的样子走一趟。
 * 八段：白天从镇门沿大街走到客栈门口；白天镇门的守卫；三家铺子各走到柜台前潜行右键掌柜；街上找一位镇民右键搭话；
 * 入夜镇门；入夜走进一户人家看床；入夜再走一趟大街。末了量整镇人到齐时本仓每刻花的工夫。
 * 帧存到 ../folk-frames/&lt;段&gt;/，结果和量到的数写在 ../townsfolk-client-results.txt。
 */
public final class TownFilm implements FabricClientGameTest {
    private static final long SEED = Long.getLong("meridian.townsfolk.seed", 20261222L);
    private static final List<String> ONLY = List.of(System.getProperty("meridian.townsfolk.take", "").split(","));
    private static final Path FRAMES = Path.of("../folk-frames");
    private static final Path RESULT = Path.of("../townsfolk-client-results.txt");
    private static final int DISTANCE = Integer.getInteger("meridian.townsfolk.distance", 10);
    /** 视距不到这么多区块，整镇的清树凑不齐区块、永远做不完：不等它，只等一阵。 */
    private static final int WHOLE_TOWN_DISTANCE = 8;
    private static final int RENDER_TIMEOUT = 1200;
    private static final int PLACE_TIMEOUT = 20 * 60 * 10;
    private static final double EYE = 1.62;
    /** 每帧走多远：一秒二十帧，街上约 3.2 格每秒，屋里慢一半。 */
    private static final double STREET = 0.16;
    private static final double INDOORS = 0.08;
    private static final int LOOK = 30;
    private static final float TURN = 0.15f;
    /** 到了地方先等人落下来、走到位。 */
    private static final int GATHER = 400;
    private static final int HOME = 900;
    private static final int DAY = 3000;
    private static final int NIGHT = 18000;
    private static final int MEASURE = 600;
    private static final String KEEPER = "meridian_merchants.keeper";
    private static final List<String> SHOPS = List.of("smithy", "apothecary", "general", "bookshop", "tavern", "pawnshop",
            "teastall", "inn", "post_stable");
    private static final int SHOPS_FILMED = 3;
    /** 商人仓的买卖是聊天栏里一排能点的字（看看货物、问问价钱、付钱买下……），不是弹窗；这是那排字点下去发的动作号。 */
    private static final Identifier TRADE = Identifier.fromNamespaceAndPath("meridian_merchants", "trade");
    private static final int BROWSE = 1;
    private static final int NEXT = 2;
    private static final int ASK = 3;
    private static final int PAY = 4;
    private static final int LEAVE = 7;
    /** 点下一排字以后最多等这么多帧等掌柜回话（机器慢时服务器落后几千刻）。 */
    private static final int REPLY_FRAMES = 400;
    private static final int READ_FRAMES = 50;
    private static final int GATE_FRAMES = 240;
    private static final int HOMES_TRIED = 4;

    private final StringBuilder report = new StringBuilder("种子 " + SEED + "\n");
    private final List<String> faults = new ArrayList<>();
    private ClientGameTestContext context;
    private TestSingleplayerContext world;
    private TestServerContext host;
    private double yaw;
    private double pitch;
    /** 掌柜最近摆出来的那排字：是哪位掌柜的、每个动作号点下去带的东西。 */
    private final AtomicReference<Offer> offer = new AtomicReference<>();
    private final AtomicInteger offers = new AtomicInteger();
    /** 不空时把收到的每句系统话记进结果文件（拍铺子时开）。 */
    private final AtomicReference<String> hearing = new AtomicReference<>();
    /** 聊天栏的话在画图线程上收，先攒着，写结果时由测试线程并进去。 */
    private final java.util.Queue<String> said = new java.util.concurrent.ConcurrentLinkedQueue<>();

    private record Offer(String keeper, Map<Integer, Tag> buttons) { }

    /** 一帧：脚的位置和看的点。 */
    private record Shot(double x, double y, double z, double atX, double atY, double atZ) { }

    @Override
    public void runTest(ClientGameTestContext context) {
        this.context = context;
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> heard(message));
        try (var world = context.worldBuilder().setUseConsistentSettings(false)
                .adjustSettings(settings -> settings.setSeed(Long.toString(SEED))).create()) {
            this.world = world;
            host = world.getServer();
            world.getConnection().waitForChunksRender();
            for (String command : List.of("gamerule spawn_mobs false", "gamerule spawn_monsters false",
                    "gamerule advance_weather false", "weather clear", "time set " + DAY, "gamemode creative @a")) {
                host.runCommand(command);
            }
            context.runOnClient(client -> {
                client.gui.setScreen(null);
                client.options.renderDistance().set(DISTANCE);
                client.options.broadcastOptions();
                client.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
                if (!client.gui.hud.isHidden()) {
                    client.gui.hud.toggle();
                }
            });
            WildSettlement town = arrive();
            WildHouse inn = town.house("inn").orElseThrow(() -> new AssertionError("镇里没有客栈"));
            BlockPos gate = town.gates().stream().filter(at -> at.getZ() == town.center().getZ())
                    .min(Comparator.comparingInt(at -> Math.abs(at.getX() - inn.entrance().getX()))).orElseThrow();
            double out = Math.signum(gate.getX() - town.center().getX());
            List<double[]> street = List.of(new double[] {gate.getX() + out * 20 + 0.5, gate.getZ() + 0.5},
                    new double[] {inn.entrance().getX() + 0.5, gate.getZ() + 0.5},
                    new double[] {inn.outside().getX() + 0.5, inn.outside().getZ() + 0.5});

            // 一段出了岔子只记一条毛病，后面几段照拍：排一次队要半天，不能因为一段就白等。
            take("street-day", () -> {
                stand(street.getFirst(), GATHER);
                stroll(town, "street-day", walk(street, STREET, null), "白天大街");
            });
            take("gate-day", () -> gate(town, gate, out, "gate-day"));
            take("shop", () -> shops(town));
            take("talk", () -> talk(town, street.get(1)));
            host.runCommand("time set " + NIGHT);
            take("gate-night", () -> gate(town, gate, out, "gate-night"));
            take("home-night", () -> home(town));
            take("street-night", () -> {
                stand(street.getFirst(), GATHER);
                stroll(town, "street-night", walk(street, STREET * 1.5, null), "夜里大街");
                tally(town, "夜里大街走完");
            });
            take("measure", () -> measure(town));
            report.insert(0, faults.isEmpty() ? "success=true\n" : "success=false\n" + String.join("\n", faults) + "\n");
            write();
            if (!faults.isEmpty()) {
                throw new AssertionError("实拍有毛病：" + String.join("；", faults));
            }
        }
    }

    private static boolean wanted(String name) {
        return ONLY.stream().anyMatch(name::contains);
    }

    /** 拍一段；这一段抛了错就记成毛病、关掉开着的窗，接着拍下一段。 */
    private void take(String name, Runnable part) {
        if (!wanted(name)) {
            return;
        }
        try {
            part.run();
        } catch (RuntimeException | AssertionError broken) {
            faults.add(name + "：这一段中途断了（" + broken + "）");
            report.append(name).append(" 中途断了：").append(broken).append('\n');
            context.runOnClient(client -> client.gui.setScreen(null));
        }
        write();
    }

    private void write() {
        for (String line = said.poll(); line != null; line = said.poll()) {
            report.append(line).append('\n');
        }
        try {
            Files.writeString(RESULT, report.toString());
            // 几趟录像连着跑时上面那份会被下一趟盖掉：帧目录里按这趟拍的段另留一份。
            String takes = String.join("+", ONLY);
            Files.writeString(Files.createDirectories(FRAMES).resolve("results-" + (takes.isEmpty() ? "all" : takes) + ".txt"),
                    report.toString());
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    /** 等挑好镇址、镇子登记、整地做完，回这座镇。 */
    private WildSettlement arrive() {
        long began = System.nanoTime();
        CompletableFuture<Optional<TownSites.Choice>> chosen = host.computeOnServer(server -> {
            ServerLevel level = server.overworld();
            var source = level.getChunkSource();
            return CompletableFuture.supplyAsync(() -> TownSites.choose(level.getSeed(), source.getGenerator(), level,
                    source.randomState(), level.registryAccess()));
        });
        for (int i = 0; i < PLACE_TIMEOUT && !chosen.isDone(); i += 20) {
            context.waitTicks(20);
        }
        TownSites.Choice choice = chosen.join().orElseThrow(() -> new AssertionError("种子 " + SEED + " 没有放得下镇的地方"));
        BlockPos center = new BlockPos(choice.chunk().getMiddleBlockX(), choice.ground() + 40, choice.chunk().getMiddleBlockZ());
        // 等镇子落成这一阵先当旁观的：不算到场，镇民不会落在还没整好的地上。
        host.runCommand("gamemode spectator @a");
        host.runCommand("tp @a " + center.getX() + " " + center.getY() + " " + center.getZ());
        Optional<WildSettlement> town = Optional.empty();
        for (int i = 0; i < PLACE_TIMEOUT && town.isEmpty(); i += 20) {
            context.waitTicks(20);
            town = host.computeOnServer(server -> WildSettlements.nearest(server.overworld(), center, TownStructure.KIND));
        }
        WildSettlement placed = town.orElseThrow(() -> new AssertionError("镇没登记"));
        render();
        int patience = DISTANCE >= WHOLE_TOWN_DISTANCE ? PLACE_TIMEOUT : 600;
        for (int i = 0; i < patience && !host.computeOnServer(server -> SettlementGroundwork.done(server.overworld(), placed.id())); i += 20) {
            context.waitTicks(20);
        }
        for (int i = 0; i < patience && !host.computeOnServer(server -> TownSites.swept(server.overworld())); i += 20) {
            context.waitTicks(20);
        }
        context.waitTicks(200);
        report.append("视距 ").append(DISTANCE).append("，整镇清树").append(host.computeOnServer(server ->
                SettlementGroundwork.done(server.overworld(), placed.id())) ? "做完了" : "没做完").append('\n');
        host.runCommand("gamemode creative @a");
        host.runCommand("time set " + DAY);
        report.append(String.format(Locale.ROOT, "镇 %s，中心 %s，等落成 %.0f 秒%n", placed.id(), placed.center().toShortString(),
                (System.nanoTime() - began) / 1e9));
        write();
        return placed;
    }

    private void render() {
        try {
            world.getConnection().waitForChunksRender(RENDER_TIMEOUT);
        } catch (AssertionError timeout) {
            report.append("等区块渲染超时，照拍\n");
        }
    }

    /** 把玩家放到这一点的地面上，等一阵。 */
    private void stand(double[] at, int ticks) {
        double y = host.computeOnServer(server -> {
            ServerLevel level = server.overworld();
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(at[0]), Mth.floor(at[1]));
            return floor(level, at[0], top, at[1]);
        });
        place(at[0], y, at[1], ticks);
    }

    private void place(double x, double y, double z, int ticks) {
        // 新世界里别的附属会自己弹窗（开场、求签），拍之前关掉。
        context.runOnClient(client -> client.gui.setScreen(null));
        host.runCommand(String.format(Locale.ROOT, "tp @a %.2f %.2f %.2f", x, y, z));
        context.waitTicks(40);
        render();
        context.waitTicks(Math.max(0, ticks - 40));
    }

    /**
     * 贴着地面沿折线走，眼朝前；focus 不空时最后一段转过去看它。
     * focus 为空是走街：前头碰上关着的门或墙就在跟前停下，不穿过去。
     */
    private List<Shot> walk(List<double[]> corners, double step, Vec3 focus) {
        List<double[]> path = new ArrayList<>();
        for (int i = 0; i + 1 < corners.size(); i++) {
            double[] a = corners.get(i);
            double[] b = corners.get(i + 1);
            int count = Math.max(1, (int) Math.ceil(Math.hypot(b[0] - a[0], b[1] - a[1]) / step));
            for (int k = 0; k < count; k++) {
                path.add(new double[] {a[0] + (b[0] - a[0]) * k / count, a[1] + (b[1] - a[1]) * k / count});
            }
        }
        path.add(corners.getLast());
        double[] first = corners.getFirst();
        double startY = corners.getFirst().length > 2 ? first[2] : Double.NaN;
        double[] feet = host.computeOnServer(server -> {
            ServerLevel level = server.overworld();
            double[] ys = new double[path.size()];
            double y = Double.isNaN(startY)
                    ? level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(first[0]), Mth.floor(first[1])) : startY;
            for (int i = 0; i < ys.length; i++) {
                y = floor(level, path.get(i)[0], y, path.get(i)[1]);
                ys[i] = y;
                BlockPos at = BlockPos.containing(path.get(i)[0], y + 0.01, path.get(i)[1]);
                if (focus == null && (level.getBlockState(at).getBlock() instanceof DoorBlock
                        || !level.getBlockState(at.above()).getCollisionShape(level, at.above()).isEmpty())) {
                    return java.util.Arrays.copyOf(ys, Math.max(2, i - (int) Math.round(1 / step)));
                }
            }
            return ys;
        });
        while (path.size() > feet.length) {
            path.removeLast();
        }
        int ahead = (int) Math.round(LOOK * STREET / step);
        List<Shot> shots = new ArrayList<>();
        for (int i = 0; i < path.size(); i++) {
            double y = 0;
            int from = Math.max(0, i - 5);
            int until = Math.min(feet.length - 1, i + 5);
            for (int k = from; k <= until; k++) {
                y += feet[k] / (until - from + 1);
            }
            double[] at = path.get(i);
            int next = Math.min(path.size() - 1, i + ahead);
            if (next - i < 4 || (focus != null && next == path.size() - 1)) {
                if (focus == null) {
                    break;
                }
                shots.add(new Shot(at[0], y, at[1], focus.x, focus.y, focus.z));
            } else {
                shots.add(new Shot(at[0], y, at[1], path.get(next)[0], feet[next] + EYE, path.get(next)[1]));
            }
        }
        return shots;
    }

    /** 从 y 起往上最多一格、往下最多三格找落脚的高。 */
    private static double floor(ServerLevel level, double x, double y, double z) {
        for (int k = 1; k >= -3; k--) {
            BlockPos at = BlockPos.containing(x, Math.floor(y + 0.01) + k, z);
            var below = level.getBlockState(at.below()).getCollisionShape(level, at.below());
            if (!below.isEmpty() && (level.getBlockState(at).getCollisionShape(level, at).isEmpty()
                    || level.getBlockState(at).getBlock() instanceof DoorBlock)) {
                return at.getY() - 1 + below.max(Direction.Axis.Y);
            }
        }
        return y;
    }

    private int film(String name, List<Shot> shots) {
        return film(name, shots, 0);
    }

    /** 照这些帧拍；from 是这一段已经拍了几帧（接着编号）。回拍完后的帧数。 */
    private int film(String name, List<Shot> shots, int from) {
        Path out;
        try {
            out = Files.createDirectories(FRAMES.resolve(name));
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
        for (int i = 0; i < shots.size(); i++) {
            Shot shot = shots.get(i);
            double dx = shot.atX() - shot.x();
            double dz = shot.atZ() - shot.z();
            double wantYaw = Math.toDegrees(Math.atan2(-dx, dz));
            double wantPitch = Math.toDegrees(-Math.atan2(shot.atY() - shot.y() - EYE, Math.hypot(dx, dz)));
            boolean cut = from == 0 && i == 0;
            yaw += Mth.wrapDegrees(wantYaw - yaw) * (cut ? 1 : TURN);
            pitch += (wantPitch - pitch) * (cut ? 1 : TURN);
            float shownYaw = (float) yaw;
            float shownPitch = (float) pitch;
            if (cut) {
                place(shot.x(), shot.y(), shot.z(), 40);
            }
            Path file = out.resolve(String.format(Locale.ROOT, "frame-%05d.png", from + i));
            context.runOnClient(client -> {
                client.player.getAbilities().flying = false;
                client.player.setDeltaMovement(0, 0, 0);
                client.player.snapTo(shot.x(), shot.y(), shot.z(), shownYaw, shownPitch);
                client.player.setYHeadRot(shownYaw);
                ClientFrames.capture(client, file);
            });
            context.waitTick();
        }
        report.append(name).append(' ').append(from + shots.size()).append(" 帧\n");
        write();
        return from + shots.size();
    }

    /** 走一趟街，分四截拍，每走完一截记一行场面（谁在场、各在做什么），片子还是连着的一条。 */
    private void stroll(WildSettlement town, String name, List<Shot> shots, String what) {
        int done = 0;
        for (int part = 1; part <= 4; part++) {
            int until = shots.size() * part / 4;
            done = film(name, shots.subList(done, until), done);
            tally(town, what + "走到 " + part + "/4");
        }
    }

    private static List<Shot> hold(Shot shot, int frames) {
        List<Shot> shots = new ArrayList<>();
        for (int i = 0; i < frames; i++) {
            shots.add(shot);
        }
        return shots;
    }

    /** 镇里这一刻落着几个身体、各是什么人。 */
    private void tally(WildSettlement town, String when) {
        String line = host.computeOnServer(server -> {
            List<Mob> present = Bodies.present(town.id());
            StringBuilder roles = new StringBuilder();
            for (Role role : Role.values()) {
                long count = present.stream().filter(mob -> Bodies.sighting(mob).filter(seen -> seen.folk().role() == role).isPresent()).count();
                if (count > 0) {
                    roles.append(' ').append(role.key()).append('×').append(count);
                }
            }
            return when + "：名册 " + Bodies.roll(town.id()) + " 人，身体 " + present.size() + roles
                    + "\n  " + Bodies.brief(town.id());
        });
        report.append(line).append('\n');
        write();
    }

    /** 镇门：站在门外头迎面看两名守卫（他们朝外站），慢慢横移。 */
    private void gate(WildSettlement town, BlockPos gate, double out, String name) {
        WildHouse arch = town.houses().stream().filter(house -> house.id().startsWith("archway"))
                .min(Comparator.comparingDouble(house -> house.entrance().distSqr(gate))).orElseThrow();
        List<BlockPos> posts = arch.anchors("guard");
        if (posts.isEmpty()) {
            faults.add(name + "：牌坊没有守卫的功能点");
            return;
        }
        double midX = posts.stream().mapToInt(BlockPos::getX).average().orElseThrow() + 0.5;
        double midZ = posts.stream().mapToInt(BlockPos::getZ).average().orElseThrow() + 0.5;
        double midY = posts.getFirst().getY();
        double x = midX + out * 7;
        stand(new double[] {x, midZ - 3}, GATHER);
        long guards = host.computeOnServer(server -> Bodies.present(town.id()).stream().filter(mob -> Bodies.sighting(mob)
                .filter(seen -> seen.folk().role() == Role.GUARD && seen.at().isPresent()).isPresent()
                && posts.stream().anyMatch(post -> post.closerToCenterThan(mob.position(), 3))).count());
        report.append(name).append("：站在岗上的守卫 ").append(guards).append(" 名\n");
        if (guards < posts.size()) {
            faults.add(name + "：岗上只有 " + guards + " 名守卫");
        }
        double y = host.computeOnServer(server -> {
            ServerLevel level = server.overworld();
            return floor(level, x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(x), Mth.floor(midZ - 3)), midZ - 3);
        });
        List<Shot> shots = new ArrayList<>();
        for (int i = 0; i < GATE_FRAMES; i++) {
            shots.add(new Shot(x, y, midZ - 3 + 6.0 * i / GATE_FRAMES, midX, midY + 1.3, midZ));
        }
        film(name, shots);
        tally(town, name);
    }

    /** 三家铺子：从门外走到柜台前，潜行右键掌柜，看他开口、摆货。 */
    private void shops(WildSettlement town) {
        // 客人身上带钱：一锭银、十贯、一把散钱。
        for (String purse : List.of("silver_sycee 1", "cash_string 10", "copper_cash 64")) {
            host.runCommand("give @a meridian_currency:" + purse);
        }
        int filmed = 0;
        for (String id : SHOPS) {
            Optional<WildHouse> found = town.house(id).filter(house -> house.anchor("counter").isPresent());
            if (found.isEmpty() || filmed >= SHOPS_FILMED) {
                continue;
            }
            if (shop(town, found.get())) {
                filmed++;
            }
        }
        if (filmed < SHOPS_FILMED) {
            faults.add("只拍成 " + filmed + " 家铺子");
        }
    }

    private boolean shop(WildSettlement town, WildHouse house) {
        String name = "shop-" + house.id();
        BlockPos counter = house.anchor("counter").orElseThrow();
        BlockPos outside = house.outside();
        host.runOnServer(server -> doors(server.overworld(), house));
        stand(new double[] {outside.getX() + 0.5, outside.getZ() + 0.5}, GATHER);
        Optional<UUID> keeper = host.computeOnServer(server -> server.overworld()
                .getEntitiesOfClass(Mob.class, new AABB(counter).inflate(4), mob -> mob.entityTags().contains(KEEPER)).stream()
                .min(Comparator.comparingDouble(mob -> mob.distanceToSqr(Vec3.atBottomCenterOf(counter)))).map(Mob::getUUID));
        if (keeper.isEmpty()) {
            report.append(name).append("：柜台后没有掌柜，没拍\n");
            return false;
        }
        Vec3 face = host.computeOnServer(server -> server.overworld().getEntity(keeper.get()).getEyePosition());
        // 客人站在看得见掌柜的那一侧（临街开柜的铺子是街上、柜台外头），不跟着掌柜的路钻进柜台后面，也不隔着墙对着他。
        Optional<BlockPos> front = host.computeOnServer(server -> front(server.overworld(), outside, face));
        BlockPos goal = front.orElse(counter);
        Optional<List<BlockPos>> route = host.computeOnServer(server -> Bodies.route(server.overworld(), outside, goal));
        if (route.isEmpty() && front.isEmpty()) {
            report.append(name).append("：从门外走不到柜台，没拍\n");
            return false;
        }
        report.append(name).append(front.isPresent() ? "：站在看得见掌柜的 " + front.get().toShortString() : "：没找到看得见掌柜的落脚处，照掌柜的路走")
                .append('\n');
        List<double[]> corners = new ArrayList<>();
        for (BlockPos cell : route.orElse(List.of(outside, goal))) {
            // 没找到落脚处的老办法：停在离掌柜两格半外。
            if (front.isEmpty() && !corners.isEmpty()
                    && Vec3.atBottomCenterOf(cell).distanceTo(new Vec3(face.x, cell.getY(), face.z)) < 2.5) {
                break;
            }
            corners.add(new double[] {cell.getX() + 0.5, cell.getZ() + 0.5, cell.getY()});
        }
        if (corners.size() < 2) {
            corners.add(new double[] {corners.getFirst()[0] + 0.01, corners.getFirst()[1], corners.getFirst()[2]});
        }
        // 聊天栏要进画面：买卖全在那里。
        context.runOnClient(client -> {
            if (client.gui.hud.isHidden()) {
                client.gui.hud.toggle();
            }
        });
        hearing.set(name);
        try {
            trade(name, keeper.get(), walk(corners, INDOORS, face));
        } finally {
            hearing.set(null);
            context.getInput().releaseKey(options -> options.keyShift);
            context.runOnClient(client -> {
                client.gui.setScreen(null);
                if (!client.gui.hud.isHidden()) {
                    client.gui.hud.toggle();
                }
            });
        }
        return true;
    }

    /**
     * 走到柜台前做一回买卖：掌柜开口（走近时他自己先招呼，没招呼就潜行右键他），看货、问价、付钱买下一件，
     * 再翻两样，告辞。每一步都是替客人点聊天栏里那排字，和玩家用鼠标点发的是同一个包。
     */
    private void trade(String name, UUID keeper, List<Shot> shots) {
        int frames = film(name, shots);
        Shot last = shots.getLast();
        // 走近时掌柜多半已经自己招呼过一回（每天头一次）；片子里还是当面潜行右键一次，让他开口、那排字出在画面里。
        Offer greeted = offer.get();
        report.append(name).append(greeted != null && greeted.keeper().equals(keeper.toString())
                ? "：走近时掌柜已经先招呼过一回，再潜行右键\n" : "：潜行右键掌柜\n");
        int asked = offers.get();
        context.getInput().holdKey(options -> options.keyShift);
        frames = film(name, hold(last, 10), frames);
        context.runOnClient(client -> {
            var target = client.level.getEntity(keeper);
            if (target != null) {
                var result = client.gameMode.interact(client.player, target, new EntityHitResult(target), InteractionHand.MAIN_HAND);
                if (result.consumesAction()) {
                    client.player.swing(InteractionHand.MAIN_HAND);
                }
            }
        });
        frames = await(name, last, frames, asked);
        context.getInput().releaseKey(options -> options.keyShift);
        if (offers.get() == asked) {
            faults.add(name + "：潜行右键掌柜，等了 " + REPLY_FRAMES + " 帧他没开口");
            film(name, hold(last, 40), frames);
            return;
        }
        greeted = offer.get();
        if (greeted == null || !greeted.keeper().equals(keeper.toString())) {
            faults.add(name + "：掌柜没开口（聊天栏里没出「看看货物」那排字）");
            film(name, hold(last, 40), frames);
            return;
        }
        frames = film(name, hold(last, READ_FRAMES), frames);
        int held = goods();
        int[] steps = {BROWSE, ASK, PAY, NEXT, ASK, NEXT, LEAVE};
        for (int step : steps) {
            int before = offers.get();
            if (!press(keeper, step)) {
                faults.add(name + "：这一步点不了（动作 " + step + " 不在掌柜眼下摆出来的那排字里）");
                break;
            }
            if (step == LEAVE) {
                frames = film(name, hold(last, READ_FRAMES), frames);
                break;
            }
            frames = await(name, last, frames, before);
            if (offers.get() == before) {
                faults.add(name + "：点了动作 " + step + "，等了 " + REPLY_FRAMES + " 帧掌柜没回话");
                break;
            }
            frames = film(name, hold(last, READ_FRAMES), frames);
            if (step == PAY) {
                int now = goods();
                report.append(name).append("：付钱前身上货 ").append(held).append(" 件，付钱后 ").append(now).append(" 件\n");
                if (now <= held) {
                    faults.add(name + "：付钱买下以后身上没多出货");
                }
            }
        }
        film(name, hold(last, 20), frames);
    }

    /** 接着拍到掌柜回了新的一排字为止，最多 REPLY_FRAMES 帧。 */
    private int await(String name, Shot last, int frames, int before) {
        for (int waited = 0; waited < REPLY_FRAMES && offers.get() == before; waited += 10) {
            frames = film(name, hold(last, 10), frames);
        }
        return frames;
    }

    /** 替客人点掌柜眼下那排字里的一个；那排字不是这位掌柜的、或里头没有这个动作就不点。 */
    private boolean press(UUID keeper, int action) {
        return context.computeOnClient(client -> {
            Offer shown = offer.get();
            if (shown == null || !shown.keeper().equals(keeper.toString()) || !shown.buttons().containsKey(action)) {
                return false;
            }
            client.getConnection().send(new ServerboundCustomClickActionPacket(TRADE, Optional.of(shown.buttons().get(action))));
            return true;
        });
    }

    /** 客人身上不算钱的东西一共几件。 */
    private int goods() {
        return host.computeOnServer(server -> {
            var inventory = server.getPlayerList().getPlayers().getFirst().getInventory();
            int count = 0;
            for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
                var stack = inventory.getItem(slot);
                if (!stack.isEmpty() && !stack.getItem().builtInRegistryHolder().key().identifier().getNamespace().equals("meridian_currency")) {
                    count += stack.getCount();
                }
            }
            return count;
        });
    }

    /** 收到一句系统话：里头有商人仓那排能点的字就记下来；拍铺子时把话本身也记进结果。 */
    private void heard(Component message) {
        Map<Integer, Tag> buttons = new HashMap<>();
        String[] keeper = {""};
        for (Component part : message.toFlatList()) {
            if (part.getStyle().getClickEvent() instanceof ClickEvent.Custom custom && TRADE.equals(custom.id())
                    && custom.payload().orElse(null) instanceof CompoundTag tag) {
                buttons.put(tag.getIntOr("option", 0), tag);
                keeper[0] = tag.getStringOr("session", "");
            }
        }
        if (!buttons.isEmpty()) {
            offer.set(new Offer(keeper[0], Map.copyOf(buttons)));
            offers.incrementAndGet();
        }
        String name = hearing.get();
        if (name != null) {
            said.add(name + " 聊天栏：" + message.getString());
        }
    }

    /** 柜台外头看得见掌柜的一格：离他两格到三格半、站得住、眼睛到他脸上没有方块挡着；有几格就挑离门外最近的。 */
    private static Optional<BlockPos> front(ServerLevel level, BlockPos outside, Vec3 face) {
        return front(level, outside, face, 2.0, 3.5);
    }

    /** 离这张脸 nearest 到 farthest 格、站得住、看得见脸的一格；有几格就挑离 outside 最近的。 */
    private static Optional<BlockPos> front(ServerLevel level, BlockPos outside, Vec3 face, double nearest, double farthest) {
        BlockPos middle = BlockPos.containing(face.x, face.y - EYE + 0.5, face.z);
        return BlockPos.betweenClosedStream(middle.offset(-4, -1, -4), middle.offset(4, 1, 4)).map(BlockPos::immutable)
                .filter(cell -> {
                    double flat = Math.hypot(cell.getX() + 0.5 - face.x, cell.getZ() + 0.5 - face.z);
                    if (flat < nearest || flat > farthest) {
                        return false;
                    }
                    if (!level.getBlockState(cell).getCollisionShape(level, cell).isEmpty()
                            || !level.getBlockState(cell.above()).getCollisionShape(level, cell.above()).isEmpty()
                            || level.getBlockState(cell.below()).getCollisionShape(level, cell.below()).isEmpty()) {
                        return false;
                    }
                    Vec3 eye = new Vec3(cell.getX() + 0.5, cell.getY() + EYE, cell.getZ() + 0.5);
                    return level.clip(new ClipContext(eye, face, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                            CollisionContext.empty())).getType() == HitResult.Type.MISS;
                })
                .min(Comparator.comparingDouble(cell -> cell.distSqr(outside)));
    }

    /** 街上找一位站定了的镇民，走到跟前右键搭话。 */
    private void talk(WildSettlement town, double[] near) {
        stand(near, GATHER);
        Optional<UUID> picked = host.computeOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            return Bodies.present(town.id()).stream()
                    .filter(mob -> Bodies.sighting(mob).filter(seen -> seen.at().isPresent()).isPresent() && !mob.isSleeping()
                            && !mob.isPassenger() && Social.person(mob).isPresent())
                    .min(Comparator.comparingDouble(mob -> mob.distanceToSqr(player))).map(Mob::getUUID);
        });
        if (picked.isEmpty()) {
            faults.add("talk：街上没有站定了能搭话的镇民");
            return;
        }
        double[] spot = host.computeOnServer(server -> {
            Mob mob = (Mob) server.overworld().getEntity(picked.get());
            Vec3 front = mob.position().add(Vec3.directionFromRotation(0, mob.getYRot()).scale(2.4));
            // 他面前两格半可能是墙（守卫背靠门洞站）：找一格站得住、看得见他脸的，尽量在他正面。
            Optional<BlockPos> clear = front(server.overworld(), BlockPos.containing(front), mob.getEyePosition(), 1.6, 3.2);
            if (clear.isPresent()) {
                return new double[] {clear.get().getX() + 0.5, clear.get().getZ() + 0.5, clear.get().getY(),
                    mob.getX(), mob.getEyeY(), mob.getZ(), 1};
            }
            return new double[] {front.x, front.z, mob.getY(), mob.getX(), mob.getEyeY(), mob.getZ(), 0};
        });
        Shot shot = new Shot(spot[0], spot[2], spot[1], spot[3], spot[4], spot[5]);
        report.append(spot[6] > 0 ? "talk：站在看得见他的一格\n" : "talk：他面前没找到看得见他的落脚处，照老办法站\n");
        int frames = film("talk", hold(shot, 30));
        context.runOnClient(client -> {
            var target = client.level.getEntity(picked.get());
            if (target != null) {
                var result = client.gameMode.interact(client.player, target, new EntityHitResult(target), InteractionHand.MAIN_HAND);
                if (result.consumesAction()) {
                    client.player.swing(InteractionHand.MAIN_HAND);
                }
            }
        });
        frames = film("talk", hold(shot, 20), frames);
        boolean talking = host.computeOnServer(server -> Social.talking(server.getPlayerList().getPlayers().getFirst()));
        frames = film("talk", hold(shot, 100), frames);
        context.runOnClient(client -> client.gui.setScreen(null));
        context.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE);
        film("talk", hold(shot, 20), frames);
        if (!talking) {
            faults.add("talk：右键镇民没搭上话");
        }
    }

    /** 入夜走进一户人家，看床上睡着的人。 */
    private void home(WildSettlement town) {
        int tried = 0;
        for (WildHouse house : town.houses()) {
            if (!house.id().startsWith("home") || house.anchors("bed").isEmpty() || tried >= HOMES_TRIED) {
                continue;
            }
            tried++;
            BlockPos outside = house.outside();
            host.runOnServer(server -> doors(server.overworld(), house));
            stand(new double[] {outside.getX() + 0.5, outside.getZ() + 0.5}, HOME);
            Optional<UUID> sleeper = host.computeOnServer(server -> Bodies.present(town.id()).stream()
                    .filter(mob -> mob.isSleeping() && house.contains(mob.blockPosition())).findFirst().map(Mob::getUUID));
            if (sleeper.isEmpty()) {
                report.append("home-night：").append(house.id()).append(" 里没有睡着的人\n");
                continue;
            }
            Vec3 bed = host.computeOnServer(server -> server.overworld().getEntity(sleeper.get()).position().add(0, 0.3, 0));
            Optional<List<BlockPos>> route = host.computeOnServer(server -> Bodies.route(server.overworld(), outside, BlockPos.containing(bed)));
            if (route.isEmpty()) {
                report.append("home-night：").append(house.id()).append(" 从门外走不到床边\n");
                continue;
            }
            List<double[]> corners = new ArrayList<>();
            for (BlockPos cell : route.get()) {
                if (!corners.isEmpty() && Vec3.atBottomCenterOf(cell).distanceTo(new Vec3(bed.x, cell.getY(), bed.z)) < 2.2) {
                    break;
                }
                corners.add(new double[] {cell.getX() + 0.5, cell.getZ() + 0.5, cell.getY()});
            }
            if (corners.size() < 2) {
                corners.add(new double[] {corners.getFirst()[0] + 0.01, corners.getFirst()[1], corners.getFirst()[2]});
            }
            List<Shot> shots = walk(corners, INDOORS, bed);
            int frames = film("home-night", shots);
            film("home-night", hold(shots.getLast(), 80), frames);
            report.append("home-night：").append(house.id()).append(" 床上有人\n");
            return;
        }
        faults.add("home-night：没有哪户人家床上有人");
    }

    /** 整镇人到齐（身体到上限）时本仓每刻花多久，和没有身体时比。 */
    private void measure(WildSettlement town) {
        host.runCommand("time set 6000");
        stand(new double[] {town.center().getX() + 0.5, town.center().getZ() + 0.5}, MEASURE);
        host.runOnServer(server -> Bodies.cost());
        context.waitTicks(MEASURE);
        String with = host.computeOnServer(server -> {
            Bodies.Cost cost = Bodies.cost();
            return String.format(Locale.ROOT, "镇中心，身体 %d：本仓每刻平均 %.3f 毫秒、最长 %.3f 毫秒；服务端每刻平均 %.2f 毫秒",
                    Bodies.present(town.id()).size(), cost.mean() / 1e6, cost.worst() / 1e6, server.getAverageTickTimeNanos() / 1e6);
        });
        report.append(with).append('\n');
        // 旁观的不算到场：身体全收回去，再量一遍当底数。
        host.runCommand("gamemode spectator @a");
        context.waitTicks(200);
        host.runOnServer(server -> Bodies.cost());
        context.waitTicks(MEASURE);
        String without = host.computeOnServer(server -> {
            Bodies.Cost cost = Bodies.cost();
            return String.format(Locale.ROOT, "同一处，身体 %d：本仓每刻平均 %.3f 毫秒、最长 %.3f 毫秒；服务端每刻平均 %.2f 毫秒",
                    Bodies.present(town.id()).size(), cost.mean() / 1e6, cost.worst() / 1e6, server.getAverageTickTimeNanos() / 1e6);
        });
        report.append(without).append('\n');
        host.runCommand("gamemode creative @a");
        // 入夜那一刻（13000 刻）在场的人都要动身回床：人回齐以后跨过去量，看最长一刻。
        host.runCommand("time set 12600");
        context.waitTicks(300);
        host.runOnServer(server -> Bodies.cost());
        context.waitTicks(MEASURE);
        String dusk = host.computeOnServer(server -> {
            Bodies.Cost cost = Bodies.cost();
            return String.format(Locale.ROOT, "跨过入夜（12900 到 13500 刻），身体 %d：本仓每刻平均 %.3f 毫秒、最长 %.3f 毫秒；服务端每刻平均 %.2f 毫秒",
                    Bodies.present(town.id()).size(), cost.mean() / 1e6, cost.worst() / 1e6, server.getAverageTickTimeNanos() / 1e6);
        });
        report.append(dusk).append('\n');
        write();
    }

    /** 把这座屋的门都推开（拍走进去用）。 */
    private static void doors(ServerLevel level, WildHouse house) {
        var box = house.bounds();
        for (BlockPos at : BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ())) {
            BlockState state = level.getBlockState(at);
            if (state.getBlock() instanceof DoorBlock door && !door.isOpen(state)) {
                door.setOpen(null, level, state, at.immutable(), true);
            }
        }
    }
}
