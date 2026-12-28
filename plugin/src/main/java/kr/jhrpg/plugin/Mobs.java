package kr.jhrpg.plugin;

import kr.jhrpg.plugin.DungeonConfig.Drop;
import kr.jhrpg.plugin.DungeonConfig.MobDef;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.*;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

/** 설정(MobDef)대로 몬스터를 만들고, 드롭표(Drop)를 굴려 보상을 주는 공용 도구. 던전과 사냥터가 같이 쓴다. */
final class Mobs {
    /** 모든 RPG 몬스터에 붙는 몬스터 id (dungeons.yml 의 mobs 키). 의뢰 처치 집계에 쓴다. */
    static final NamespacedKey MOB_KEY = new NamespacedKey("jhrpg", "mob");

    /** 마인크래프트 체력 상한. 이보다 튼튼한 보스는 받는 피해를 줄여서 만든다 (Boss.toughness) */
    static final double MAX_HP = 1024;

    private Mobs() {}

    /** RPG 몬스터면 id, 아니면 null */
    static String idOf(org.bukkit.entity.Entity e) {
        return e.getPersistentDataContainer().get(MOB_KEY, PersistentDataType.STRING);
    }

    /** 몬스터 생성. tag 는 소환 직전에 불려서 PDC 표시 등을 붙인다. */
    static LivingEntity spawn(MobDef def, Location at, Consumer<LivingEntity> tag) {
        @SuppressWarnings("unchecked")
        var cls = (Class<? extends LivingEntity>) def.type().getEntityClass();
        return at.getWorld().spawn(at, cls, ent -> {
            ent.customName(Component.text(def.name(), def.boss() != null ? NamedTextColor.DARK_RED : NamedTextColor.RED));
            ent.setCustomNameVisible(def.boss() == null);
            setBase(ent, Attribute.MAX_HEALTH, Math.min(MAX_HP, def.hp()));
            ent.setHealth(Math.min(MAX_HP, def.hp()));
            setBase(ent, Attribute.ATTACK_DAMAGE, def.damage());
            setBase(ent, Attribute.MOVEMENT_SPEED, def.speed());
            setBase(ent, Attribute.FOLLOW_RANGE, 48);
            if (def.scale() != 1) setBase(ent, Attribute.SCALE, def.scale());
            if (def.boss() != null) setBase(ent, Attribute.KNOCKBACK_RESISTANCE, 0.9);
            ent.setRemoveWhenFarAway(false);
            ent.setPersistent(false);
            ent.setCanPickupItems(false);
            if (ent instanceof Zombie z) {
                z.setAdult();
                z.setShouldBurnInDay(false);
            }
            if (ent instanceof AbstractSkeleton s) s.setShouldBurnInDay(false);
            if (ent instanceof Mob mob && mob.getEquipment() != null) {
                var eq = mob.getEquipment();
                if (ent instanceof Zombie) eq.clear();
                for (var slot : EquipmentSlot.values()) {
                    if (slot != EquipmentSlot.BODY && slot != EquipmentSlot.SADDLE) eq.setDropChance(slot, 0f);
                }
            }
            ent.getPersistentDataContainer().set(MOB_KEY, PersistentDataType.STRING, def.id());
            tag.accept(ent);
        });
    }

    private static void setBase(LivingEntity e, Attribute a, double v) {
        var inst = e.getAttribute(a);
        if (inst != null) inst.setBaseValue(v);
    }

    /** 골드·경험치·드롭표 보상을 주고 받은 것의 이름 목록을 돌려준다 (던전 클리어, 의뢰 완료) */
    static List<String> grant(JhRpgPlugin plugin, Player p, DungeonConfig.Rewards r) {
        var got = new ArrayList<String>();
        var profile = plugin.profiles().get(p);
        if (profile == null) return got;
        if (r.gold() > 0) {
            profile.addGold(r.gold());
            got.add(r.gold() + "G");
        }
        if (r.exp() > 0) {
            plugin.combat().grantExp(p, r.exp());
            got.add("경험치 " + r.exp());
        }
        got.addAll(rollDrops(plugin, p, r.drops()));
        return got;
    }

    /** 드롭표를 하나씩 굴려 당첨된 아이템을 인벤토리에 넣는다(넘치면 바닥에). 받은 것의 이름 목록을 돌려준다. */
    static List<String> rollDrops(JhRpgPlugin plugin, Player p, List<Drop> drops) { return rollDrops(plugin, p, drops, null); }

    /** @param field 사냥터에서 쓰러뜨린 자리. 귀한 것은 가방 대신 여기에 빛기둥으로 세운다(Loot). null 이면 모두 가방으로 */
    static List<String> rollDrops(JhRpgPlugin plugin, Player p, List<Drop> drops, Location field) {
        var got = new ArrayList<String>();
        var rnd = ThreadLocalRandom.current();
        for (var drop : drops) {
            if (rnd.nextDouble() >= drop.chance()) continue;
            ItemStack item;
            String label;
            if (drop.item().equals("protect_scroll")) {
                item = plugin.enhanceGui().protectScroll(drop.amount());
                label = "장비 보호권 x" + drop.amount();
            } else if (drop.item().equals("gear")) {
                var def = plugin.gearConfig().gear().get(drop.id());
                item = plugin.gear().create(def);
                item.setAmount(drop.amount());
                label = def.name();
            } else if (drop.item().equals("core")) {
                var part = plugin.gearConfig().parts().get(drop.id());
                item = plugin.weapons().part(part, drop.amount());
                label = part.name() + " x" + drop.amount();
            } else {
                var pool = plugin.config().skillById().values().stream().filter(s -> s.grade() == drop.grade()).toList();
                if (pool.isEmpty()) continue;
                var skill = pool.get(rnd.nextInt(pool.size()));
                item = plugin.skills().card(skill);
                item.setAmount(drop.amount());
                label = "[" + drop.grade().displayName + "] " + skill.name() + " 권능 카드";
            }
            if (field != null && drop.chance() <= Loot.RARE) {
                plugin.loot().drop(p, item, field, drop.chance());
                continue;
            }
            for (var left : p.getInventory().addItem(item).values()) p.getWorld().dropItemNaturally(p.getLocation(), left);
            got.add(label);
        }
        return got;
    }
}
