package dev.kizuna.meridian.townsfolk;

import com.mojang.authlib.GameProfile;
import dev.kizuna.meridian.social.talk.TalkWire;
import dev.kizuna.meridian.technique.fabric.testing.RecordingConnection;
import dev.kizuna.meridian.technique.fabric.testing.TestPlayers;
import dev.kizuna.meridian.townsfolk.rules.Role;
import dev.kizuna.meridian.townsfolk.world.Bodies;
import dev.kizuna.meridian.wildhouses.api.WildHouse;
import dev.kizuna.meridian.wildhouses.api.WildSettlement;
import dev.kizuna.meridian.wildhouses.world.SettlementRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 一块测试场地当一座小镇：石头地面，几间只有功能点的「屋」，一名登录进来的假玩家。
 * 镇登记成测试自己的聚落种类：只认站在场地里的玩家，不讲登场（当场就位），不等整地。
 */
final class Plot {
    /** 上限照常的测试镇。 */
    static final Identifier KIND = Identifier.fromNamespaceAndPath("meridian_townsfolk_gametest", "plot");
    /** 同时只许两个人在场的测试镇。 */
    static final Identifier CROWDED = Identifier.fromNamespaceAndPath("meridian_townsfolk_gametest", "crowded");
    private static final int NAME = 8;
    /** Human 每 tick 检查必装的界面通道，缺了就暂停身体；动画库缺了通道会把人断开；搭话的几条不在就不发包。 */
    private static final List<Identifier> CHANNELS = List.of(Identifier.parse("meridian:body_view"),
            Identifier.parse("meridian:gathering_response"), Identifier.parse("meridian:opening_response"),
            Identifier.parse("meridian_progression:event"), Identifier.parse("kizuna_players_animation:play"),
            Identifier.parse("kizuna_players_animation:stop"), TalkWire.State.TYPE.id(), TalkWire.Close.TYPE.id(),
            TalkWire.Hint.TYPE.id(), TalkWire.Aside.TYPE.id());
    /** 测试连接不在服务端的连接列表里，玩家每 tick 的处理由这里替他调。 */
    private static final List<ServerPlayer> LIVE = new ArrayList<>();

    static {
        Bodies.watch(KIND, new Bodies.Tuning(0, 64, 96, 12, false /* staged */, false /* graded */));
        Bodies.watch(CROWDED, new Bodies.Tuning(0, 64, 96, 2, false /* staged */, false /* graded */));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            LIVE.removeIf(player -> player.isRemoved() || player.hasDisconnected());
            List.copyOf(LIVE).forEach(ServerPlayer::doTick);
        });
    }

    final GameTestHelper test;
    private final Identifier kind;
    private final List<WildHouse> houses = new ArrayList<>();
    private final List<BlockPos> gates = new ArrayList<>();
    private ServerPlayer player;
    private RecordingConnection connection;
    private String town;

    Plot(GameTestHelper test, Identifier kind) {
        this.test = test;
        this.kind = kind;
        for (int x = 0; x < 8; x++) {
            for (int z = 0; z < 8; z++) {
                test.setBlock(x, 0, z, Blocks.STONE);
            }
        }
    }

    BlockPos at(int x, int z) {
        return test.absolutePos(new BlockPos(x, 1, z));
    }

    /** 一间屋：正门在 (doorX, doorZ)、朝北开，后面是「功能点名, x, z」三个一组。屋占整块场地。 */
    Plot house(String id, int doorX, int doorZ, Object... anchors) {
        List<WildHouse.Anchor> list = new ArrayList<>();
        for (int i = 0; i < anchors.length; i += 3) {
            list.add(new WildHouse.Anchor((String) anchors[i], at((int) anchors[i + 1], (int) anchors[i + 2])));
        }
        houses.add(new WildHouse(id, box(), at(doorX, doorZ), Direction.NORTH, false /* door */, list));
        return this;
    }

    /** 在这一格摆一张床，床头朝南占 (x, z+1)；返回床尾那格。 */
    BlockPos bed(int x, int z) {
        var foot = Blocks.BED.pick(net.minecraft.world.item.DyeColor.RED).defaultBlockState().setValue(BedBlock.FACING, Direction.SOUTH).setValue(BedBlock.PART, BedPart.FOOT);
        test.setBlock(x, 1, z, foot);
        test.setBlock(x, 1, z + 1, foot.setValue(BedBlock.PART, BedPart.HEAD));
        return at(x, z);
    }

    private BoundingBox box() {
        AABB bounds = test.getBounds();
        return new BoundingBox((int) bounds.minX, (int) bounds.minY, (int) bounds.minZ,
                (int) bounds.maxX - 1, (int) bounds.maxY - 1, (int) bounds.maxZ - 1);
    }

    /** 登记这座镇，把时辰定在第 day 天第 tick 刻，再让一名玩家站进来。返回镇编号。 */
    String open(long day, int tick, int playerX, int playerZ) {
        ServerLevel level = test.getLevel();
        BlockPos center = at(4, 4);
        town = WildSettlement.idOf(kind, center);
        test.assertTrue(SettlementRegistry.of(level).record(new WildSettlement(town, kind, center, box(), houses, gates)),
                "这块场地上已经登记过镇");
        Bodies.pin(town, day, tick);
        UUID id = UUID.randomUUID();
        player = new ServerPlayer(level.getServer(), level,
                new GameProfile(id, "folk_" + id.toString().substring(0, NAME)), ClientInformation.createDefault());
        connection = new RecordingConnection(CHANNELS);
        TestPlayers.logIn(player, connection);
        player.setGameMode(GameType.SURVIVAL);
        come(playerX, playerZ);
        LIVE.add(player);
        return town;
    }

    ServerPlayer player() {
        return player;
    }

    String town() {
        return town;
    }

    void pin(long day, int tick) {
        Bodies.pin(town, day, tick);
    }

    /** 玩家站到场地里的这一格。 */
    void come(int x, int z) {
        Vec3 feet = Vec3.atBottomCenterOf(at(x, z));
        player.snapTo(feet.x, feet.y, feet.z, 0, 0);
    }

    /** 玩家离开这座镇（升到场地上空，出了镇界）。 */
    void leave() {
        Vec3 feet = Vec3.atBottomCenterOf(at(4, 4));
        player.snapTo(feet.x, feet.y + 60, feet.z, 0, 0);
        player.setNoGravity(true);
    }

    List<Mob> present() {
        return Bodies.present(town);
    }

    List<Mob> present(Role role) {
        return present().stream().filter(mob -> Bodies.sighting(mob).orElseThrow().folk().role() == role).toList();
    }

    /** 在场的这类人里的头一个；一个都没有算这条没过（空表上直接取会把整台测试服带崩）。 */
    Mob one(Role role) {
        List<Mob> found = present(role);
        test.assertTrue(!found.isEmpty(), "场上还没有 " + role.key() + "：" + state());
        return found.getFirst();
    }

    /** 这类人到齐 count 个、都站定（坐下、睡下）了才往下走；没到齐算这一刻没过，等着重试。 */
    List<Mob> settled(Role role, int count) {
        List<Mob> found = present(role);
        test.assertTrue(found.size() == count, role.key() + " 该有 " + count + " 个：" + state());
        for (Mob mob : found) {
            test.assertTrue(Bodies.sighting(mob).orElseThrow().at().isPresent(), role.key() + " 还没站定：" + state());
        }
        return found;
    }

    /** 报错里带的场面。 */
    String state() {
        return Bodies.brief(town);
    }

    void close() {
        leave();
        List<Mob> left = List.copyOf(present());
        Bodies.dismiss(town);
        Bodies.pin(town, 0, -1);
        LIVE.remove(player);
        connection.disconnectFromClient();
        left.forEach(Mob::discard);
        test.succeed();
    }
}
