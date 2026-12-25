package dev.kizuna.meridian.townsfolk.world;

import dev.kizuna.meridian.townsfolk.rules.Census;
import dev.kizuna.meridian.townsfolk.rules.Folk;
import dev.kizuna.meridian.townsfolk.rules.House;
import dev.kizuna.meridian.townsfolk.rules.Spot;
import dev.kizuna.meridian.townsfolk.rules.Town;
import dev.kizuna.meridian.wildhouses.api.WildHouse;
import dev.kizuna.meridian.wildhouses.api.WildSettlement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;

/** 野外房屋登记的镇换成规则包认的样子，连同算好的名册；一座镇算一次，停服清掉。 */
final class TownMaps {
    record Mapped(Town town, List<Folk> roll, Spot center) { }

    private static final Map<String, Mapped> KNOWN = new HashMap<>();

    private TownMaps() { }

    static Mapped of(WildSettlement settlement) {
        return KNOWN.computeIfAbsent(settlement.id(), ignored -> map(settlement));
    }

    /** 已经换算过的镇；这一趟还没人走近过的为空。 */
    static java.util.Optional<Mapped> known(String town) {
        return java.util.Optional.ofNullable(KNOWN.get(town));
    }

    static void clear() {
        KNOWN.clear();
    }

    private static Mapped map(WildSettlement settlement) {
        List<House> houses = new ArrayList<>();
        for (WildHouse house : settlement.houses()) {
            Map<String, List<Spot>> anchors = new LinkedHashMap<>();
            for (WildHouse.Anchor anchor : house.anchors()) {
                anchors.computeIfAbsent(anchor.name(), ignored -> new ArrayList<>()).add(spot(anchor.pos()));
            }
            houses.add(new House(house.id(), spot(house.entrance()), spot(house.outside()), anchors));
        }
        Town town = new Town(settlement.id(), houses, settlement.gates().stream().map(TownMaps::spot).toList());
        return new Mapped(town, Census.roll(settlement.id(), houses), spot(settlement.center()));
    }

    static Spot spot(BlockPos pos) {
        return new Spot(pos.getX(), pos.getY(), pos.getZ());
    }

    static BlockPos pos(Spot spot) {
        return new BlockPos(spot.x(), spot.y(), spot.z());
    }
}
