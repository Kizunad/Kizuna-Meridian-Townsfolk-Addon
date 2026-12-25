package dev.kizuna.meridian.townsfolk.world;

import dev.kizuna.meridian.humanoid.fabric.HumanoidApproaches;
import dev.kizuna.meridian.humanoid.fabric.HumanoidReactions;
import dev.kizuna.meridian.humanoid.fabric.HumanoidTravels;
import dev.kizuna.meridian.humanoid.fabric.HumanoidVisitors;
import dev.kizuna.meridian.social.Social;
import dev.kizuna.meridian.townsfolk.rules.Daybook;
import dev.kizuna.meridian.townsfolk.rules.Folk;
import dev.kizuna.meridian.townsfolk.rules.FolkRules;
import dev.kizuna.meridian.townsfolk.rules.FolkRules.Candidate;
import dev.kizuna.meridian.townsfolk.rules.FolkRules.Vacancy;
import dev.kizuna.meridian.townsfolk.rules.Routes;
import dev.kizuna.meridian.townsfolk.rules.Spot;
import dev.kizuna.meridian.townsfolk.rules.Station;
import dev.kizuna.meridian.townsfolk.rules.Station.Stance;
import dev.kizuna.meridian.wildhouses.api.WildSettlement;
import dev.kizuna.meridian.wildhouses.api.WildSettlements;
import dev.kizuna.meridian.wildhouses.world.SettlementGroundwork;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 镇民的身体：玩家走近镇子，离他近的那些人按名册和日程落到各自该在的地方；走远了收回成记录。
 * 一座镇同时在场的有上限，全服每几刻最多落一个。到了换地方的时辰，在场的人自己走过去。
 *
 * <p>搭话时人归江湖往来留着，挨打时归生人的反应管，这两种时候这里不动他；完了再照日程接上。
 */
public final class Bodies {
    /**
     * 一类聚落怎么落身体。
     *
     * @param margin 玩家进到镇界外这么多格以内才开始
     * @param near   在外头的人该在的那格离玩家这么近才给身体；屋里的人是它的八分之三（{@link FolkRules#indoors}）
     * @param far    在外头的身体离所有玩家这么远就收回；屋里的同样是八分之三
     * @param cap    同时在场的上限
     * @param staged 讲不讲登场：讲的不在玩家眼前凭空出现（没人看见的当场就位，看得见的从远处走来）
     * @param graded 等不等整地：等的要到野外房屋把这座聚落的整地、清树做完才放人
     */
    public record Tuning(int margin, int near, int far, int cap, boolean staged, boolean graded) {
        public static final Tuning TOWN = new Tuning(FolkRules.MARGIN, FolkRules.NEAR, FolkRules.FAR, FolkRules.CAP,
                true /* staged */, true /* graded */);
    }

    /** 每个镇民身体都带；后面接「镇编号|名册序号|第几任」的另有一条。 */
    public static final String TAG = "meridian_townsfolk.folk";
    static final String WHO = "meridian_townsfolk.who=";
    /** 江湖往来留人的标签：谈着、告辞手势没做完都带着。 */
    private static final String HELD = "meridian_social.held";
    private static final Logger LOG = LoggerFactory.getLogger("meridian_townsfolk");

    private static final Map<Identifier, Tuning> WATCHED = new HashMap<>();
    private static final Map<String, Stage> STAGES = new TreeMap<>();
    private static final Map<UUID, Body> BY_ID = new HashMap<>();
    /** 重进服、区块重载回来的没人认的身体和凳子，下一刻清掉（载入回调里不能删实体）。 */
    private static final Set<Entity> ORPHANS = new HashSet<>();
    /** 测试把某座镇的时辰定住：{日, 当天第几刻}。 */
    private static final Map<String, long[]> PINNED = new HashMap<>();
    private static int cursor;

    private Bodies() { }

    static final class Body {
        final String town;
        final Folk folk;
        final int generation;
        final UUID id;
        final Mob mob;
        /** 已经在这儿站定（坐下、睡下）了；路上、刚落地、被打断的为空。 */
        Station at;
        Station want;
        /** 上回挑去处时他最想去的那处：变了才重挑，免得同一个时辰里来回换。 */
        Station head;
        /** 站定时脚下那格（坐着、睡着的是起身后站的那格）。 */
        Spot cell;
        boolean moving;
        long retryAt;

        Body(String town, Folk folk, int generation, UUID id, Mob mob) {
            this.town = town;
            this.folk = folk;
            this.generation = generation;
            this.id = id;
            this.mob = mob;
        }
    }

    private static final class Stage {
        final String town;
        final ServerLevel level;
        final Tuning tuning;
        final Map<Integer, Body> bodies = new TreeMap<>();
        final Map<Integer, Station> wants = new HashMap<>();
        final Map<Integer, Folk> folks = new HashMap<>();
        final Map<Integer, Integer> generations = new HashMap<>();
        final List<Integer> waiting = new ArrayList<>();

        Stage(String town, ServerLevel level, Tuning tuning) {
            this.town = town;
            this.level = level;
            this.tuning = tuning;
        }
    }

    /** 这类聚落里住着镇民。模组初始化时登记。 */
    public static void watch(Identifier kind, Tuning tuning) {
        WATCHED.put(kind, tuning);
    }

    /** 测试用：把这座镇的时辰定在第 day 天的第 tick 刻；tick 给负数放开。 */
    public static void pin(String town, long day, int tick) {
        if (tick < 0) {
            PINNED.remove(town);
        } else {
            PINNED.put(town, new long[] {day, tick});
        }
    }

    /** 这座镇此刻在场的镇民。 */
    public static List<Mob> present(String town) {
        Stage stage = STAGES.get(town);
        return stage == null ? List.of() : stage.bodies.values().stream().map(body -> body.mob).toList();
    }

    /** 这个身体是名册上的谁、此刻在做什么；不是镇民为空。 */
    public static Optional<Sighting> sighting(Mob mob) {
        Body body = BY_ID.get(mob.getUUID());
        return body == null ? Optional.empty()
                : Optional.of(new Sighting(body.town, body.folk, Optional.ofNullable(body.at), body.want));
    }

    /** {@link #sighting} 的结果：at 是已经站定的那处，还在路上为空。 */
    public record Sighting(String town, Folk folk, Optional<Station> at, Station want) { }

    /** 把这座镇在场的人全收回成记录；玩家还在镇边的话，下一秒会照名册重新落。 */
    public static void dismiss(String town) {
        Stage stage = STAGES.remove(town);
        if (stage != null) {
            for (Body body : List.copyOf(stage.bodies.values())) {
                absorb(stage, body);
            }
        }
    }

    static boolean known(UUID id) {
        return BY_ID.containsKey(id);
    }

    public static void orphan(Entity entity) {
        ORPHANS.add(entity);
    }

    public static void clear() {
        STAGES.clear();
        BY_ID.clear();
        ORPHANS.clear();
        PINNED.clear();
        Seats.clear();
        TownMaps.clear();
    }

    /** 本仓每刻花的工夫（纳秒）：量了多少刻、一共、最长的一刻。走位本身的寻路归生人，不在这里头。 */
    public record Cost(long ticks, long total, long worst) {
        public double mean() {
            return ticks == 0 ? 0 : (double) total / ticks;
        }
    }

    private static long costTicks;
    private static long costTotal;
    private static long costWorst;

    /** 读走这一段的耗时并清零。 */
    public static Cost cost() {
        Cost cost = new Cost(costTicks, costTotal, costWorst);
        costTicks = 0;
        costTotal = 0;
        costWorst = 0;
        return cost;
    }

    /** 这座镇名册上有几个人；没见过这座镇是 0。 */
    public static int roll(String town) {
        return TownMaps.known(town).map(mapped -> mapped.roll().size()).orElse(0);
    }

    /** 这座镇此刻的场面，一行字：谁在场、各在做什么、还有几个等着落。排查和测试报错用。 */
    public static String brief(String town) {
        Stage stage = STAGES.get(town);
        if (stage == null) {
            return "没开场";
        }
        StringBuilder line = new StringBuilder("在场 ").append(stage.bodies.size()).append("：");
        for (Body body : stage.bodies.values()) {
            line.append(body.folk.role().key()).append('#').append(body.folk.index()).append(
                    body.at != null ? "@" + body.at.chore() : body.moving ? "→" + body.want.chore() : "·" + (body.want == null ? "?" : body.want.chore()))
                    .append(' ');
        }
        return line.append("；等着落 ").append(stage.waiting).toString();
    }

    /** 这个镇民在某天某刻最想去的那一处（不算别人占没占）；镇还没量过是空。排查和测试用。 */
    public static Optional<Station> wish(String town, Folk folk, long day, int tick) {
        return TownMaps.known(town).map(mapped -> Daybook.wishes(folk, mapped.town(), day, tick).getFirst());
    }

    /** 镇民从 from 走到 to 的落脚格，走不通是空。排查和录像用，和镇民自己找路是同一套。 */
    public static Optional<List<BlockPos>> route(ServerLevel level, BlockPos from, BlockPos to) {
        WorldGround ground = new WorldGround(level);
        Optional<Spot> start = ground.beside(TownMaps.spot(from));
        Optional<Spot> end = ground.beside(TownMaps.spot(to));
        if (start.isEmpty() || end.isEmpty()) {
            return Optional.empty();
        }
        return Routes.find(ground, start.get(), end.get(), FolkRules.ROUTE_BUDGET)
                .map(path -> path.stream().map(TownMaps::pos).toList());
    }

    public static void tick(MinecraftServer server) {
        long began = System.nanoTime();
        work(server);
        long spent = System.nanoTime() - began;
        costTicks++;
        costTotal += spent;
        costWorst = Math.max(costWorst, spent);
    }

    private static void work(MinecraftServer server) {
        for (Entity orphan : ORPHANS) {
            if (!orphan.isRemoved() && !BY_ID.containsKey(orphan.getUUID()) && !Seats.known(orphan)) {
                orphan.discard();
            }
        }
        ORPHANS.clear();
        int now = server.getTickCount();
        if (now % 20 == 0) {
            for (ServerLevel level : server.getAllLevels()) {
                survey(level);
            }
            for (Stage stage : List.copyOf(STAGES.values())) {
                for (Body body : List.copyOf(stage.bodies.values())) {
                    drive(stage, body, now);
                }
            }
        }
        if (now % FolkRules.SPAWN_GAP == 0 && !STAGES.isEmpty()) {
            List<Stage> stages = List.copyOf(STAGES.values());
            for (int i = 0; i < stages.size(); i++) {
                Stage stage = stages.get(Math.floorMod(cursor + i, stages.size()));
                if (!stage.waiting.isEmpty()) {
                    cursor = Math.floorMod(cursor + i + 1, stages.size());
                    embody(stage, stage.waiting.removeFirst());
                    break;
                }
            }
        }
    }

    // ---------- 谁该在场 ----------

    private static void survey(ServerLevel level) {
        Map<String, List<ServerPlayer>> near = new HashMap<>();
        Map<String, WildSettlement> towns = new HashMap<>();
        for (WildSettlement settlement : WildSettlements.all(level)) {
            Tuning tuning = WATCHED.get(settlement.kind());
            if (tuning == null) {
                continue;
            }
            var reach = settlement.bounds().inflatedBy(tuning.margin());
            for (ServerPlayer player : level.players()) {
                if (!player.isSpectator() && player.isAlive() && reach.isInside(player.blockPosition())) {
                    near.computeIfAbsent(settlement.id(), ignored -> new ArrayList<>()).add(player);
                    towns.put(settlement.id(), settlement);
                }
            }
        }
        for (Stage stage : List.copyOf(STAGES.values())) {
            if (stage.level == level && !near.containsKey(stage.town)) {
                // 镇边一个玩家都没有了：全收回。
                for (Body body : List.copyOf(stage.bodies.values())) {
                    absorb(stage, body);
                }
                STAGES.remove(stage.town);
            }
        }
        near.forEach((town, players) -> {
            WildSettlement settlement = towns.get(town);
            // 整地、清树还没做完的镇先不放人。
            if (WATCHED.get(settlement.kind()).graded() && !SettlementGroundwork.done(level, town)) {
                return;
            }
            Stage stage = STAGES.computeIfAbsent(town, ignored -> new Stage(town, level, WATCHED.get(settlement.kind())));
            refresh(stage, settlement, players);
        });
    }

    private static long[] clock(ServerLevel level, String town) {
        long[] pinned = PINNED.get(town);
        if (pinned != null) {
            return pinned;
        }
        long time = level.getOverworldClockTime();
        return new long[] {Math.floorDiv(time, (long) Daybook.DAY), Math.floorMod(time, (long) Daybook.DAY)};
    }

    private static void refresh(Stage stage, WildSettlement settlement, List<ServerPlayer> players) {
        TownMaps.Mapped mapped = TownMaps.of(settlement);
        long[] clock = clock(stage.level, stage.town);
        long day = clock[0];
        int tick = (int) clock[1];
        TownRolls rolls = TownRolls.get(stage.level);
        Map<Spot, Integer> claimed = new HashMap<>();
        stage.wants.clear();
        stage.folks.clear();
        stage.generations.clear();
        // 在场的人先挑：他最想去的那处没变就留在原来挑的地方，不因为别人来了就挪窝。
        for (Body body : stage.bodies.values()) {
            List<Station> wishes = Daybook.wishes(body.folk, mapped.town(), day, tick);
            Station head = wishes.getFirst();
            Station want = head.equals(body.head) && body.want != null && wishes.contains(body.want)
                    && free(claimed, body.want, body.folk.index()) ? body.want : firstFree(wishes, claimed, body.folk.index());
            body.head = head;
            body.want = want;
            claim(claimed, want, body.folk.index());
            stage.wants.put(body.folk.index(), want);
        }
        List<Candidate> candidates = new ArrayList<>();
        for (Body body : stage.bodies.values()) {
            // 该不露面了的（入夜没有床的）不算进来，下面就收回。
            if (!body.want.gone()) {
                // 还在路上的人在街上看得见，算在外头；进了屋站定了才按屋里的算。
                boolean outdoors = Daybook.outdoors(body.want) || !body.want.equals(body.at);
                // 望得到他本人，或者他正往一处望得到的地方走（刚从自家屋里出来、还隔着墙的）：都算望得到，不让别人挤掉。
                Spot goal = body.want.spot();
                boolean inView = inView(stage, players, body.mob.position()) || (!body.want.equals(body.at) && Daybook.outdoors(body.want)
                        && inView(stage, players, new Vec3(goal.x() + 0.5, goal.y(), goal.z() + 0.5)));
                candidates.add(new Candidate(body.folk.index(), nearest(players, body.mob.position()), true, outdoors, inView));
            }
        }
        for (Folk base : mapped.roll()) {
            if (stage.bodies.containsKey(base.index())) {
                continue;
            }
            Vacancy vacancy = rolls.vacancy(stage.town, base.index());
            if (!vacancy.present(day)) {
                continue;
            }
            Folk folk = base.successor(vacancy.generation());
            Station want = firstFree(Daybook.wishes(folk, mapped.town(), day, tick), claimed, base.index());
            if (want.gone()) {
                continue;
            }
            claim(claimed, want, base.index());
            stage.wants.put(base.index(), want);
            stage.folks.put(base.index(), folk);
            stage.generations.put(base.index(), vacancy.generation());
            Spot spot = want.spot();
            Vec3 at = new Vec3(spot.x() + 0.5, spot.y(), spot.z() + 0.5);
            boolean outdoors = Daybook.outdoors(want);
            candidates.add(new Candidate(base.index(), nearest(players, at), false, outdoors,
                    outdoors && inView(stage, players, at)));
        }
        Tuning tuning = stage.tuning;
        List<Integer> chosen = FolkRules.choose(candidates, tuning.cap(), tuning.near(), tuning.far());
        for (Body body : List.copyOf(stage.bodies.values())) {
            if (!chosen.contains(body.folk.index())) {
                absorb(stage, body);
            }
        }
        stage.waiting.clear();
        for (int index : chosen) {
            if (!stage.bodies.containsKey(index)) {
                stage.waiting.add(index);
            }
        }
    }

    private static boolean free(Map<Spot, Integer> claimed, Station station, int index) {
        return station.gone() || claimed.getOrDefault(station.spot(), index) == index;
    }

    private static Station firstFree(List<Station> wishes, Map<Spot, Integer> claimed, int index) {
        for (Station wish : wishes) {
            if (free(claimed, wish, index)) {
                return wish;
            }
        }
        // 想去的都有人了：自家门口多站一个不碍事。
        return wishes.getLast();
    }

    private static void claim(Map<Spot, Integer> claimed, Station station, int index) {
        if (!station.gone()) {
            claimed.putIfAbsent(station.spot(), index);
        }
    }

    private static long nearest(List<ServerPlayer> players, Vec3 at) {
        double best = Double.MAX_VALUE;
        for (ServerPlayer player : players) {
            double dx = player.getX() - at.x;
            double dz = player.getZ() - at.z;
            best = Math.min(best, dx * dx + dz * dz);
        }
        return (long) Math.min(best, Long.MAX_VALUE / 2);
    }

    /** 人头的高度：望不望得到按这儿量。 */
    private static final double HEAD = 1.6;

    /**
     * 这一处和哪名玩家之间没有方块挡着（near 格以内）：同一条街上、一眼望得到的。不看玩家脸朝哪边——
     * 他一回头就看见了，名额不跟着他转头来回换。
     */
    private static boolean inView(Stage stage, List<ServerPlayer> players, Vec3 feet) {
        Vec3 head = feet.add(0, HEAD, 0);
        double reach = stage.tuning.near();
        for (ServerPlayer player : players) {
            Vec3 eye = player.getEyePosition();
            double dx = eye.x - head.x;
            double dz = eye.z - head.z;
            if (dx * dx + dz * dz > reach * reach) {
                continue;
            }
            var sight = new ClipContext(eye, head, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player);
            if (stage.level.clip(sight).getType() == HitResult.Type.MISS) {
                return true;
            }
        }
        return false;
    }

    // ---------- 落身体、收回 ----------

    static UUID bodyId(String town, int index, int generation) {
        String name = "meridian_townsfolk:folk/" + town + "/" + index + (generation > 0 ? "/" + generation : "");
        return UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
    }

    private static void embody(Stage stage, int index) {
        Station want = stage.wants.get(index);
        Folk folk = stage.folks.get(index);
        if (want == null || folk == null || want.gone() || stage.bodies.containsKey(index)) {
            return;
        }
        WorldGround ground = new WorldGround(stage.level);
        Optional<Spot> cell = ground.beside(want.spot());
        if (cell.isEmpty()) {
            return;
        }
        int generation = stage.generations.getOrDefault(index, 0);
        UUID id = bodyId(stage.town, index, generation);
        BlockPos feet = TownMaps.pos(cell.get());
        var form = Outfits.form(folk.role());
        var name = Outfits.name(folk.role());
        Optional<? extends Mob> arrived;
        if (stage.tuning.staged()) {
            // 该在的那格有人看着：不从远处凭空走来，先落在自家屋里没人看见的地方，由他自己开门走过去（下一秒 drive 就动身）。
            // 自家也被看着、或没有屋的（守卫），才照老办法从远处走来。
            Optional<BlockPos> indoors = HumanoidVisitors.seen(stage.level, feet) ? backstage(stage, ground, folk) : Optional.empty();
            ServerPlayer watcher = stage.level.getNearestPlayer(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5, -1, false)
                    instanceof ServerPlayer player ? player : null;
            if (indoors.isPresent()) {
                arrived = HumanoidVisitors.arrive(stage.level, indoors.get(), id, name, form);
            } else if (watcher != null) {
                arrived = HumanoidVisitors.enter(watcher, id, name, form, feet);
            } else {
                arrived = Optional.empty();
            }
        } else {
            arrived = HumanoidVisitors.arrive(stage.level, feet, id, name, form);
        }
        if (arrived.isEmpty()) {
            return;
        }
        Mob mob = arrived.get();
        mob.addTag(TAG);
        mob.addTag(WHO + stage.town + "|" + index + "|" + generation);
        Outfits.dress(mob, folk);
        Social.assign(mob, Outfits.person(folk.role()));
        HumanoidReactions.assign(mob, Outfits.reaction(folk.role()), stage.town, feet);
        Body body = new Body(stage.town, folk, generation, id, mob);
        body.want = want;
        stage.bodies.put(index, body);
        BY_ID.put(id, body);
    }

    /** 这个人自家屋里此刻没人看见、站得住的一格：做活的地方、屋里空地、床边，依次看。没有为空。 */
    private static Optional<BlockPos> backstage(Stage stage, WorldGround ground, Folk folk) {
        var home = TownMaps.known(stage.town).flatMap(mapped -> mapped.town().house(folk.home()));
        if (home.isEmpty()) {
            return Optional.empty();
        }
        for (String anchor : List.of(dev.kizuna.meridian.townsfolk.rules.House.WORK, dev.kizuna.meridian.townsfolk.rules.House.WALK,
                dev.kizuna.meridian.townsfolk.rules.House.BED)) {
            for (Spot spot : home.get().at(anchor)) {
                Optional<BlockPos> cell = ground.beside(spot).map(TownMaps::pos);
                if (cell.isPresent() && !HumanoidVisitors.seen(stage.level, cell.get())) {
                    return cell;
                }
            }
        }
        return Optional.empty();
    }

    private static void absorb(Stage stage, Body body) {
        forget(stage, body);
        HumanoidTravels.release(body.id);
        if (body.mob.isAlive()) {
            Seats.rise(body.mob, body.cell);
            HumanoidVisitors.depart(stage.level, body.id);
        }
    }

    private static void forget(Stage stage, Body body) {
        stage.bodies.remove(body.folk.index(), body);
        BY_ID.remove(body.id, body);
    }

    /** 这个镇民死了：位置空出来，过几天补人。返回他是不是在册的镇民。 */
    public static boolean slain(ServerLevel level, Mob mob) {
        Body body = BY_ID.get(mob.getUUID());
        if (body == null) {
            return false;
        }
        Stage stage = STAGES.get(body.town);
        if (stage != null) {
            forget(stage, body);
        } else {
            BY_ID.remove(body.id, body);
        }
        Seats.rise(mob, null);
        TownRolls.get(level).slain(body.town, body.folk.index(), clock(level, body.town)[0]);
        LOG.info("镇民 {} #{}（{}）死了，位置空出", body.town, body.folk.index(), body.folk.role().key());
        return true;
    }

    /** 挨了打：坐着的站起来、睡着的醒，之后怎么逃怎么还手归生人的反应。 */
    public static void struck(Mob mob) {
        Body body = BY_ID.get(mob.getUUID());
        if (body != null) {
            unsettle(body);
        }
    }

    // ---------- 站定、换地方 ----------

    private static void drive(Stage stage, Body body, int now) {
        Mob mob = body.mob;
        if (mob.isRemoved() || !mob.isAlive()) {
            // 死了的由死亡回调记账；别处收走的（走远消失、区块卸了）只放掉记录，下回再落。
            forget(stage, body);
            return;
        }
        if (HumanoidVisitors.withdrawing(mob)) {
            // 走不到站位、转成撤走的：由他走远消失。
            forget(stage, body);
            return;
        }
        if (HumanoidApproaches.phase(body.id).filter(HumanoidApproaches.Phase.ARRIVED::equals).isPresent()) {
            HumanoidApproaches.release(body.id);
        }
        if (!HumanoidVisitors.ready(mob) || mob.entityTags().contains(HELD) || Social.talk(mob).isPresent()) {
            return;
        }
        if (HumanoidReactions.busy(mob)) {
            if (body.moving) {
                HumanoidTravels.release(body.id);
            }
            unsettle(body);
            return;
        }
        if (body.moving || body.want == null || body.want.equals(body.at) || now < body.retryAt) {
            return;
        }
        Station target = body.want;
        if (target.gone()) {
            return;
        }
        if (body.at != null && body.at.spot().equals(target.spot()) && body.at.stance() == target.stance()
                && (target.stance() == Station.Stance.SIT || target.stance() == Station.Stance.SLEEP)) {
            // 名目换了，还是同一处、同一个坐卧（守夜的天亮了接着在那张凳子上歇着）：不必起身再坐下。
            body.at = target;
            return;
        }
        unsettle(body);
        WorldGround ground = new WorldGround(stage.level);
        Spot from = TownMaps.spot(BlockPos.containing(mob.getX(), mob.getY() + 0.5, mob.getZ()));
        Optional<Spot> to = ground.beside(target.spot());
        Optional<Spot> start = ground.beside(from);
        if (to.isEmpty() || start.isEmpty()) {
            body.retryAt = now + FolkRules.RETRY;
            return;
        }
        if (start.get().steps(to.get()) <= 1) {
            settle(stage, body, target, to.get());
            return;
        }
        Optional<List<Spot>> path = Routes.find(ground, start.get(), to.get(), FolkRules.ROUTE_BUDGET);
        if (path.isEmpty()) {
            body.retryAt = now + FolkRules.RETRY;
            return;
        }
        List<HumanoidTravels.Stop> stops = Routes.stops(path.get(), FolkRules.STOP_EVERY).stream()
                .map(spot -> HumanoidTravels.Stop.fixed(TownMaps.pos(spot))).toList();
        var journey = new HumanoidTravels.Journey(stops, Outfits.haste(body.folk), HumanoidTravels.Finish.HAND_BACK);
        if (!HumanoidTravels.take(mob, journey)) {
            body.retryAt = now + FolkRules.RETRY;
            return;
        }
        body.moving = true;
        Spot cell = to.get();
        HumanoidTravels.whenOver(body.id, (walker, outcome) -> {
            body.moving = false;
            if (BY_ID.get(body.id) != body) {
                return;
            }
            switch (outcome) {
                case ARRIVED -> {
                    // 路上时辰变了、去处换了的，到了先站着，下一秒再动身。
                    if (target.equals(body.want)) {
                        settle(stage, body, target, cell);
                    }
                }
                case BLOCKED, RELEASED -> body.retryAt = stage.level.getServer().getTickCount() + FolkRules.RETRY;
                default -> forget(stage, body);
            }
        });
    }

    private static void settle(Stage stage, Body body, Station station, Spot cell) {
        Mob mob = body.mob;
        body.at = station;
        body.cell = cell;
        BlockPos feet = TownMaps.pos(cell);
        // 被打跑以后躲够了走回这里。
        HumanoidReactions.assign(mob, Outfits.reaction(body.folk.role()), stage.town, feet);
        HumanoidVisitors.halt(mob);
        Vec3 look = door(stage, station, cell)
                .orElseGet(() -> Outfits.look(body.folk, station, cell, TownMaps.known(stage.town).map(TownMaps.Mapped::center)));
        switch (station.stance()) {
            case SIT -> Seats.sit(stage.level, mob, TownMaps.pos(station.spot()), look);
            case SLEEP -> Seats.sleep(stage.level, mob, TownMaps.pos(station.spot()));
            default -> Seats.face(mob, look);
        }
    }

    /** 站在别家门口的（看铺子、送货、串门、逛街逛到铺面前）脸朝那扇门；别的事为空。 */
    private static Optional<Vec3> door(Stage stage, Station station, Spot cell) {
        if (!List.of("browse", "deliver", "visit", "stroll").contains(station.chore())) {
            return Optional.empty();
        }
        return TownMaps.known(stage.town).flatMap(mapped -> mapped.town().house(station.house()))
                .map(house -> new Vec3(house.entrance().x() - cell.x(), 0, house.entrance().z() - cell.z()))
                .filter(look -> look.horizontalDistanceSqr() > 1.0E-4);
    }

    private static void unsettle(Body body) {
        if (body.at != null) {
            Seats.rise(body.mob, body.cell);
            body.at = null;
        }
    }
}
