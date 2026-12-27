package dev.kizuna.meridian.townsfolk.world;

import dev.kizuna.meridian.humanoid.fabric.HumanoidReactions;
import dev.kizuna.meridian.humanoid.fabric.HumanoidVisitors;
import dev.kizuna.meridian.humanoid.server.HumanoidTier;
import dev.kizuna.playeranimation.mobs.MobIdlePoses;
import dev.kizuna.meridian.story.fabric.StorySkins;
import dev.kizuna.meridian.townsfolk.TownsfolkMod;
import dev.kizuna.meridian.townsfolk.rules.Faces;
import dev.kizuna.meridian.townsfolk.rules.Folk;
import dev.kizuna.meridian.townsfolk.rules.Poses;
import dev.kizuna.meridian.townsfolk.rules.Role;
import dev.kizuna.meridian.townsfolk.rules.Spot;
import dev.kizuna.meridian.townsfolk.rules.Station;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** 各类镇民长什么样、叫什么、拿什么、挨打怎么办、走多快、站定了朝哪看。 */
public final class Outfits {
    /** 平民：挨打就逃，躲一阵走回原处。 */
    public static final String CIVILIAN = TownsfolkMod.MOD_ID + ":civilian";
    /** 镖师、带兵器的江湖人：挨打还手，血少了退。 */
    public static final String FIGHTER = TownsfolkMod.MOD_ID + ":fighter";
    /** 守卫：还手，附近有人行凶也过去。 */
    public static final String GUARD = TownsfolkMod.MOD_ID + ":guard";
    /** 躲够了、打完了，过这么多刻走回原处。 */
    private static final int BACK = 1200;

    /** 挑脸时看这么远之内别人长什么样，同一处不撞脸。 */
    private static final double CROWD = 24;
    /** 镇民能长的脸：剧情仓的群演，加上本仓自己画的几张（号衣只给本行穿）。 */
    private static final List<Faces.Face> FACES = Stream.concat(
            StorySkins.POOL.stream().map(skin -> new Faces.Face(skin, StorySkins.sexOf(skin), StorySkins.ageOf(skin), null)),
            Faces.OWN.stream().map(face -> new Faces.Face(keeperSkin(face.id()), face.sex(), face.age(), face.only()))).toList();

    private Outfits() { }

    /** 九家铺子的掌柜各穿一张自己的皮肤，茶馆那张留给茶馆有了柜台以后的掌柜；贴图在 textures/entity/npc/。 */
    public static final List<String> KEEPER_SKINS = List.of("town_smith", "town_apothecary", "town_bookseller",
            "town_grocer", "town_vintner", "town_teahouse", "town_pawnbroker", "town_innkeeper", "town_postmaster",
            "town_teastall");

    /** 本仓贴图在剧情皮肤表里的人物 ID（掌柜的、群演的都是）；商人登记的 {@code skin} 写这个。 */
    public static String keeperSkin(String name) {
        return TownsfolkMod.MOD_ID + ":" + name;
    }

    public static void register() {
        // 服务端和客户端都走这里：商人数据读进来之前，皮肤要先登记上。
        for (String name : KEEPER_SKINS) {
            StorySkins.register(keeperSkin(name), Identifier.fromNamespaceAndPath(TownsfolkMod.MOD_ID,
                    "textures/entity/npc/" + name + ".png"));
        }
        for (Faces.Face face : Faces.OWN) {
            StorySkins.register(keeperSkin(face.id()), Identifier.fromNamespaceAndPath(TownsfolkMod.MOD_ID,
                    "textures/entity/npc/" + face.id() + ".png"));
        }
        HumanoidReactions.define(CIVILIAN, new HumanoidReactions.Profile(HumanoidReactions.Kind.FLEE, null, BACK, 0, false));
        HumanoidReactions.define(FIGHTER, new HumanoidReactions.Profile(HumanoidReactions.Kind.FIGHT, null, BACK, 0.3F, false));
        HumanoidReactions.define(GUARD, new HumanoidReactions.Profile(HumanoidReactions.Kind.FIGHT, null, BACK, 0.25F, true));
    }

    static String reaction(Role role) {
        return role.watch() ? GUARD : role.fights() ? FIGHTER : CIVILIAN;
    }

    /** 搭话窗里他是哪位人物：{@code data/meridian_townsfolk/social/person/<类>.json}。 */
    static Identifier person(Role role) {
        return Identifier.fromNamespaceAndPath(TownsfolkMod.MOD_ID, role.key());
    }

    /** 都是村民的身子；会武的带着凡人档，挨打时照生人那套还手。 */
    static HumanoidVisitors.Guest<Villager> form(Role role) {
        return new HumanoidVisitors.Guest<>(EntityTypes.VILLAGER, role.fights() ? HumanoidTier.MORTAL : null);
    }

    /** 没名没姓的人，头顶只写他是做什么的。 */
    static Component name(Role role) {
        return Component.translatable("townsfolk." + TownsfolkMod.MOD_ID + "." + role.key() + ".name");
    }

    static void dress(Mob mob, Folk folk) {
        // 同一个人每回到场都是同一张脸；身边 CROWD 格内已经有人长这样就换下一张。
        var taken = mob.level().getEntitiesOfClass(Mob.class, mob.getBoundingBox().inflate(CROWD),
                        other -> other != mob && other.hasAttached(StorySkins.SKIN)).stream()
                .map(other -> other.getAttached(StorySkins.SKIN)).collect(Collectors.toSet());
        mob.setAttached(StorySkins.SKIN, Faces.pick(folk.seed(), folk.role(), FACES, taken));
        mob.addTag(StorySkins.PLAYER_SKELETON_TAG);
        String arm = switch (folk.role()) {
            case GUARD -> "meridian_story:broad_tipped_steel_saber";
            case ESCORT -> "meridian_story:white_wax_staff";
            case WANDERER -> "minecraft:iron_sword";
            default -> null;
        };
        if (arm != null) {
            BuiltInRegistries.ITEM.getOptional(Identifier.parse(arm))
                    .ifPresent(item -> mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(item)));
        }
    }

    /**
     * 站定以后摆什么：站着做活的按活计指定一种平和站姿（{@link Poses}），别的时候不指定，照各人自己平常的那一两种。
     * 坐着、睡着的不归平和待机管，指定了也不播。
     */
    static void pose(Mob mob, Station station) {
        List<String> before = mob.entityTags().stream().filter(tag -> tag.startsWith(MobIdlePoses.CALM_PREFIX)).toList();
        Optional<String> now = Poses.working(station).map(pose -> MobIdlePoses.CALM_PREFIX + pose);
        before.stream().filter(tag -> !now.filter(tag::equals).isPresent()).forEach(mob::removeTag);
        now.ifPresent(mob::addTag);
    }

    /** 走多快：常人步行上下一成，各人不同；挑担的慢一些。 */
    static double haste(Folk folk) {
        double own = 0.9 + Math.floorMod(folk.seed() >>> 20, 21L) / 100.0;
        return folk.role() == Role.PORTER ? own * 0.85 : own;
    }

    /**
     * 站定以后朝哪看（一个方向，不必是单位长）：站岗、歇脚的背对镇心朝外看，在别人门口的背对那扇门，
     * 看榜的对着榜，别的按各人的种子四面取一面。
     */
    static Vec3 look(Folk folk, Station station, Spot cell, Optional<Spot> center) {
        switch (station.chore()) {
            case "post", "pace", "lookout", "rest_load" -> {
                if (center.isPresent()) {
                    return new Vec3(cell.x() - center.get().x(), 0, cell.z() - center.get().z());
                }
            }
            case "read_board" -> {
                return new Vec3(station.spot().x() - cell.x(), 0, station.spot().z() - cell.z()).scale(-1);
            }
            default -> { }
        }
        int side = (int) Math.floorMod(folk.seed() >>> 12, 4L);
        return new Vec3(side == 0 ? 1 : side == 1 ? -1 : 0, 0, side == 2 ? 1 : side == 3 ? -1 : 0);
    }
}
