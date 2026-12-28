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

    /** 一个人不在场时替他记着的实体标签（谁打过他）。换了任就不作数。 */
    private record Kept(String town, int index, int generation, List<String> marks) {
        static final Codec<Kept> CODEC = RecordCodecBuilder.create(b -> b.group(
                Codec.STRING.fieldOf("town").forGetter(Kept::town),
                Codec.INT.fieldOf("index").forGetter(Kept::index),
                Codec.INT.fieldOf("generation").forGetter(Kept::generation),
                Codec.STRING.listOf().fieldOf("marks").forGetter(Kept::marks)
        ).apply(b, Kept::new));
    }

    private record Saved(List<Entry> slots, List<Kept> kept) {
        static final Codec<Saved> CODEC = RecordCodecBuilder.create(b -> b.group(
                Entry.CODEC.listOf().fieldOf("slots").forGetter(Saved::slots),
                Kept.CODEC.listOf().optionalFieldOf("kept", List.of()).forGetter(Saved::kept)
        ).apply(b, Saved::new));

        /** 头一版只存空位，整份就是一个列表，没有替人记着的。读得进来，存回去是新的写法。 */
        static final Codec<Saved> ANY = Codec.withAlternative(CODEC, Entry.CODEC.listOf(), slots -> new Saved(slots, List.of()));
    }

    static final SavedDataType<TownRolls> TYPE = new SavedDataType<>(
            Identifier.parse("meridian_townsfolk:rolls_v1"), () -> new TownRolls(new Saved(List.of(), List.of())),
            Saved.ANY.xmap(TownRolls::new, TownRolls::saved), null);

    private final Map<String, Map<Integer, Vacancy>> towns = new HashMap<>();
    private final Map<String, Map<Integer, Kept>> kept = new HashMap<>();

    private TownRolls(Saved saved) {
        for (Entry entry : saved.slots()) {
            towns.computeIfAbsent(entry.town(), ignored -> new HashMap<>())
                    .put(entry.index(), new Vacancy(entry.generation(), entry.until()));
        }
        for (Kept entry : saved.kept()) {
            kept.computeIfAbsent(entry.town(), ignored -> new HashMap<>()).put(entry.index(), entry);
        }
    }

    private Saved saved() {
        List<Kept> marks = new ArrayList<>();
        kept.values().forEach(slots -> marks.addAll(slots.values()));
        return new Saved(entries(), marks);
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

    /** 这个位置上的人死在 day 这天：空出来，过几天换新人。替他记着的也不留。 */
    public void slain(String town, int index, long day) {
        towns.computeIfAbsent(town, ignored -> new HashMap<>()).put(index, vacancy(town, index).slain(day));
        Map<Integer, Kept> slots = kept.get(town);
        if (slots != null) {
            slots.remove(index);
        }
        setDirty();
    }

    /** 这个人（第 generation 任）走远收回时身上带着的标签：替他记着。空的就是没什么要记。 */
    public void keep(String town, int index, int generation, List<String> marks) {
        Map<Integer, Kept> slots = kept.computeIfAbsent(town, ignored -> new HashMap<>());
        Kept before = marks.isEmpty() ? slots.remove(index) : slots.put(index, new Kept(town, index, generation, List.copyOf(marks)));
        if (before != null || !marks.isEmpty()) {
            setDirty();
        }
    }

    /** 替这个人（第 generation 任）记着的标签；换过任的、没记过的为空。 */
    public List<String> marks(String town, int index, int generation) {
        Map<Integer, Kept> slots = kept.get(town);
        Kept entry = slots == null ? null : slots.get(index);
        return entry == null || entry.generation() != generation ? List.of() : entry.marks();
    }
}
