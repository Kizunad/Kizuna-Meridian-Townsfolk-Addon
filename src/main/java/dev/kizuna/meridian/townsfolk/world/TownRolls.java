package dev.kizuna.meridian.townsfolk.world;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.kizuna.meridian.townsfolk.rules.FolkRules.Vacancy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * 镇民名册里会变的那一点：谁死了、位置空到哪天、换到第几任。名册本身由镇的屋子算出来，不存。
 * 一个世界一份，记在主世界。
 */
public final class TownRolls extends SavedData {
    private record Entry(String town, int index, int generation, long until) {
        static final Codec<Entry> CODEC = RecordCodecBuilder.create(b -> b.group(
                Codec.STRING.fieldOf("town").forGetter(Entry::town),
                Codec.INT.fieldOf("index").forGetter(Entry::index),
                Codec.INT.fieldOf("generation").forGetter(Entry::generation),
                Codec.LONG.fieldOf("until").forGetter(Entry::until)
        ).apply(b, Entry::new));
    }

    static final SavedDataType<TownRolls> TYPE = new SavedDataType<>(
            Identifier.parse("meridian_townsfolk:rolls_v1"), () -> new TownRolls(List.of()),
            Entry.CODEC.listOf().xmap(TownRolls::new, TownRolls::entries), null);

    private final Map<String, Map<Integer, Vacancy>> towns = new HashMap<>();

    private TownRolls(List<Entry> saved) {
        for (Entry entry : saved) {
            towns.computeIfAbsent(entry.town(), ignored -> new HashMap<>())
                    .put(entry.index(), new Vacancy(entry.generation(), entry.until()));
        }
    }

    private List<Entry> entries() {
        List<Entry> entries = new ArrayList<>();
        towns.forEach((town, slots) -> slots.forEach((index, vacancy) ->
                entries.add(new Entry(town, index, vacancy.generation(), vacancy.until()))));
        return entries;
    }

    public static TownRolls get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    /** 这个位置现在的情形：第几任、空到哪天。没出过事的是 {@link Vacancy#NONE}。 */
    public Vacancy vacancy(String town, int index) {
        Map<Integer, Vacancy> slots = towns.get(town);
        return slots == null ? Vacancy.NONE : slots.getOrDefault(index, Vacancy.NONE);
    }

    /** 这个位置上的人死在 day 这天：空出来，过几天换新人。 */
    public void slain(String town, int index, long day) {
        towns.computeIfAbsent(town, ignored -> new HashMap<>()).put(index, vacancy(town, index).slain(day));
        setDirty();
    }
}
