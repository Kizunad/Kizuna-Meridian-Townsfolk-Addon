package dev.kizuna.meridian.townsfolk.world;

import dev.kizuna.meridian.townsfolk.rules.Routes;
import dev.kizuna.meridian.townsfolk.rules.Spot;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 世界里哪些格站得住人：脚下那块托得住，脚和头两格不挡人（木门算不挡，走到跟前会开），不是水和岩浆。
 * 一次找路用一个，看过的格记着。没载入的区块一律站不住。
 */
final class WorldGround implements Routes.Ground {
    private final ServerLevel level;
    private final Map<Long, Boolean> seen = new HashMap<>();
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

    WorldGround(ServerLevel level) {
        this.level = level;
    }

    @Override
    public boolean stand(int x, int y, int z) {
        return seen.computeIfAbsent(BlockPos.asLong(x, y, z), ignored -> look(x, y, z));
    }

    private boolean look(int x, int y, int z) {
        if (!level.hasChunk(x >> 4, z >> 4)) {
            return false;
        }
        return open(x, y, z) && open(x, y + 1, z) && holds(x, y - 1, z);
    }

    private boolean open(int x, int y, int z) {
        BlockState state = level.getBlockState(cursor.set(x, y, z));
        if (!state.getFluidState().isEmpty()) {
            return false;
        }
        return state.is(BlockTags.WOODEN_DOORS) || state.getCollisionShape(level, cursor).isEmpty();
    }

    private boolean holds(int x, int y, int z) {
        BlockState state = level.getBlockState(cursor.set(x, y, z));
        // 门板、栅栏门、活板门托不住人：从二楼的活板门窗口走出去会摔。
        if (state.is(BlockTags.DOORS) || state.is(BlockTags.TRAPDOORS) || state.is(BlockTags.FENCE_GATES)) {
            return false;
        }
        return state.getFluidState().isEmpty() && !state.getCollisionShape(level, cursor).isEmpty();
    }

    /** spot 自己站得住就是它；站不住（凳子、床、压着半砖）就找挨着的一格，先同层四边，再上下一格。 */
    Optional<Spot> beside(Spot spot) {
        if (stand(spot.x(), spot.y(), spot.z())) {
            return Optional.of(spot);
        }
        int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}, {2, 0}, {-2, 0}, {0, 2}, {0, -2}};
        for (int rise : new int[] {0, 1, -1}) {
            for (int[] side : sides) {
                if (stand(spot.x() + side[0], spot.y() + rise, spot.z() + side[1])) {
                    return Optional.of(spot.offset(side[0], rise, side[1]));
                }
            }
        }
        return Optional.empty();
    }
}
