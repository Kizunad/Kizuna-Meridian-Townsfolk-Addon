package dev.kizuna.meridian.townsfolk.world;

import dev.kizuna.meridian.townsfolk.rules.Spot;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 坐、睡、起身、转身。坐是原版的骑乘坐姿：凳子上放一个看不见的座，人骑在上面；睡是原版的睡床。
 * 这两样是谁都一样的日常动作，不另做剪辑。
 */
final class Seats {
    /** 看不见的座带这个标签；重进服后没人坐的清掉。 */
    static final String TAG = "meridian_townsfolk.seat";
    /** 座比凳面（凳子那格半高）低这么多：坐下时人的胯在脚底上面这么高。 */
    private static final double HIP = 0.6;
    private static final Map<UUID, Entity> SEATS = new HashMap<>();

    private Seats() { }

    static boolean known(Entity entity) {
        return SEATS.containsValue(entity);
    }

    static void clear() {
        SEATS.clear();
    }

    /** 不再认这个人的座（座还留在世界里）；他没坐着为空。见 {@link Bodies#strand}。 */
    static Optional<Entity> strand(Mob mob) {
        return Optional.ofNullable(SEATS.remove(mob.getUUID()));
    }

    static void face(Mob mob, Vec3 look) {
        if (look.horizontalDistanceSqr() < 1.0E-4) {
            return;
        }
        float yaw = (float) (Mth.atan2(look.z, look.x) * Mth.RAD_TO_DEG) - 90.0F;
        mob.setYRot(yaw);
        mob.setYHeadRot(yaw);
        mob.setYBodyRot(yaw);
    }

    /** 坐到这一格的凳子上。凳子是楼梯的，背靠楼梯高的那一边；别的照 look。 */
    static void sit(ServerLevel level, Mob mob, BlockPos stool, Vec3 look) {
        rise(mob, null);
        BlockState state = level.getBlockState(stool);
        // 凳面多高：楼梯、半砖是半格，别的实心东西照它的顶，空格就是坐在地上。
        var shape = state.getCollisionShape(level, stool);
        double top = stool.getY() + (shape.isEmpty() ? 0
                : state.getBlock() instanceof StairBlock || state.is(BlockTags.SLABS) ? 0.5 : shape.max(Direction.Axis.Y));
        Entity seat = EntityTypes.ITEM_DISPLAY.create(level, EntitySpawnReason.TRIGGERED);
        if (seat == null) {
            return;
        }
        seat.setPos(stool.getX() + 0.5, top - HIP, stool.getZ() + 0.5);
        seat.addTag(TAG);
        SEATS.put(mob.getUUID(), seat);
        if (!level.addFreshEntity(seat)) {
            SEATS.remove(mob.getUUID());
            return;
        }
        if (state.getBlock() instanceof StairBlock) {
            Direction back = state.getValue(StairBlock.FACING);
            look = new Vec3(-back.getStepX(), 0, -back.getStepZ());
        }
        face(mob, look);
        mob.startRiding(seat, true /* force */, false /* sendEventAndTriggers */);
    }

    /** 睡到这一格（或挨着的）床上；找不到床就站着。 */
    static void sleep(ServerLevel level, Mob mob, BlockPos at) {
        rise(mob, null);
        BlockPos bed = bed(level, at);
        if (bed != null) {
            mob.startSleeping(bed);
        }
    }

    /**
     * 床头那一格：先看这一格自己，再看四周一圈。有没有人睡着看床上真有没有睡着的人，不看床自己记的「有人」——
     * 睡着的人被直接清掉（旧档里退服时睡着的镇民）那个记号不会消，照它看这张床就永远睡不上了；这样看，卡住的床躺上去自己就好。
     */
    private static BlockPos bed(ServerLevel level, BlockPos at) {
        for (BlockPos pos : BlockPos.withinManhattan(at, 1, 0, 1)) {
            BlockState state = level.getBlockState(pos);
            if (!state.is(BlockTags.BEDS)) {
                continue;
            }
            BlockPos head = state.getValue(BedBlock.PART) == BedPart.HEAD ? pos.immutable()
                    : pos.relative(state.getValue(BedBlock.FACING)).immutable();
            if (level.getBlockState(head).is(BlockTags.BEDS) && !taken(level, head)) {
                return head;
            }
        }
        return null;
    }

    /** 这张床（床头那格）上是不是真躺着人：镇民、玩家、原版村民都算。 */
    private static boolean taken(ServerLevel level, BlockPos head) {
        return !level.getEntitiesOfClass(LivingEntity.class, new AABB(head).inflate(1.5),
                sleeper -> sleeper.isSleeping() && sleeper.getSleepingPos().filter(head::equals).isPresent()).isEmpty();
    }

    /** 起身：从座上下来、从床上起来，站回 cell（为空就留在原地）。本来就站着的不动。 */
    static void rise(Mob mob, Spot cell) {
        Entity seat = SEATS.remove(mob.getUUID());
        boolean moved = false;
        if (seat != null) {
            mob.stopRiding();
            seat.discard();
            moved = true;
        }
        if (mob.isSleeping()) {
            mob.stopSleeping();
            moved = true;
        }
        if (moved && cell != null && mob.isAlive()) {
            mob.snapTo(cell.x() + 0.5, cell.y(), cell.z() + 0.5, mob.getYRot(), 0);
        }
    }
}
