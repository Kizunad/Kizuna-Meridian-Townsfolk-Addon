package dev.kizuna.meridian.townsfolk.world;

import static org.junit.Assert.assertEquals;

import dev.kizuna.meridian.townsfolk.rules.FolkRules.Vacancy;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import org.junit.Test;

/** 名册的存档：头一版写下的读得进来，存回去再读还是那些。 */
public class TownRollsTest {
    private static final String TOWN = "minecraft:overworld/12,70,-40";

    private static TownRolls read(Tag saved) {
        return TownRolls.TYPE.codec().parse(NbtOps.INSTANCE, saved).getOrThrow();
    }

    private static Tag write(TownRolls rolls) {
        return TownRolls.TYPE.codec().encodeStart(NbtOps.INSTANCE, rolls).getOrThrow();
    }

    /** 头一版的写法：整份是一个列表，每条一个空位。 */
    private static ListTag firstVersion() {
        CompoundTag slot = new CompoundTag();
        slot.putString("town", TOWN);
        slot.putInt("index", 4);
        slot.putInt("generation", 2);
        slot.putLong("until", 37L);
        ListTag slots = new ListTag();
        slots.add(slot);
        return slots;
    }

    @Test
    public void theFirstVersionIsStillReadAndIsKeptWhenSavedAgain() {
        TownRolls old = read(firstVersion());
        assertEquals("老档里死过的人", new Vacancy(2, 37), old.vacancy(TOWN, 4));
        assertEquals("没出过事的位置", Vacancy.NONE, old.vacancy(TOWN, 5));

        old.keep(TOWN, 4, 2, List.of("grudge"));
        TownRolls again = read(write(old));
        assertEquals("存过一回以后", new Vacancy(2, 37), again.vacancy(TOWN, 4));
        assertEquals("后来替他记着的", List.of("grudge"), again.marks(TOWN, 4, 2));
    }

    @Test
    public void anEmptyFirstVersionReadsAsAnEmptyRoll() {
        assertEquals(Vacancy.NONE, read(new ListTag()).vacancy(TOWN, 0));
    }
}
