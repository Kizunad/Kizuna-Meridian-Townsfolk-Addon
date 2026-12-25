package dev.kizuna.meridian.townsfolk;

import dev.kizuna.meridian.humanoid.fabric.HumanoidReactions;
import dev.kizuna.meridian.story.api.StoryEncounters;
import dev.kizuna.meridian.town.world.TownStructure;
import dev.kizuna.meridian.townsfolk.rules.FolkRules;
import dev.kizuna.meridian.townsfolk.world.Bodies;
import dev.kizuna.meridian.townsfolk.world.Outfits;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;

/** 镇上的人：名册、日程、落身体。掌柜归商人附属，这里只带他们的登记数据。 */
public final class TownsfolkMod implements ModInitializer {
    public static final String MOD_ID = "meridian_townsfolk";

    @Override
    public void onInitialize() {
        Outfits.register();
        Bodies.watch(TownStructure.KIND, Bodies.Tuning.TOWN);
        ServerTickEvents.END_SERVER_TICK.register(Bodies::tick);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> Bodies.clear());
        // 重进服、区块重载回来的镇民身体和座：镇民是记录，没人认的清掉，走近了照名册重新落。
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity.entityTags().contains(Bodies.TAG) || entity.entityTags().contains("meridian_townsfolk.seat")) {
                Bodies.orphan(entity);
            }
        });
        // 坐着、睡着的人挨了打先起身，怎么逃怎么还手归生人的反应；这里不接手。
        HumanoidReactions.STRUCK.register((mob, attacker, source) -> {
            Bodies.struck(mob);
            return false;
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof Mob mob && entity.level() instanceof ServerLevel level && Bodies.slain(level, mob)
                    && source.getEntity() instanceof ServerPlayer killer) {
                StoryEncounters.book(killer, new StoryEncounters.Deed("townsfolk/" + mob.getUUID(), "slain",
                        FolkRules.SLAIN, "townsfolk.slain", ""));
            }
        });
    }
}
