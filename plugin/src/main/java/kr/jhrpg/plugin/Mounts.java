package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Equippable;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Horse;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * 탈것 (/탈것, 말방울 우클릭): 골드로 말을 한 번 사면 대륙 어디서나 불러 탄다. 목록은 config.yml 의 mounts, 그림은 tools/gen_mounts.py.
 * 다치거나 싸우면 내리고, 싸운 뒤 CALM_MS 동안은 부르지 못한다. 말은 내리는 순간 사라지고 저장되지 않는다.
 * 저장: 플레이어 PDC jhrpg:mounts = "id;id", jhrpg:mount_last = 마지막에 탄 말
 */
final class Mounts implements Listener, CommandExecutor {
    /** speed, jump: 말의 속성값. 달리는 사람은 초속 5.6칸, 말은 speed x 43 칸쯤 */
    record Mount(String id, String name, String text, TextColor color, int level, long price, double speed, double jump) {
        static Map<String, Mount> load(FileConfiguration c) {
            var out = new LinkedHashMap<String, Mount>();
            for (var m : c.getMapList("mounts")) {
                var id = String.valueOf(m.get("id"));
                var color = TextColor.fromHexString(String.valueOf(m.get("color")));
                if (color == null || !id.matches("[a-z_]+") || !(m.get("level") instanceof Number level) || !(m.get("price") instanceof Number price) || !(m.get("speed") instanceof Number speed) || !(m.get("jump") instanceof Number jump)
                        || price.longValue() < 0 || speed.doubleValue() <= 0) throw new IllegalArgumentException("config.yml: mounts 의 " + id + " 을(를) 확인하세요 (id, color, level, price, speed, jump)");
                if (out.put(id, new Mount(id, String.valueOf(m.get("name")), String.valueOf(m.get("text")), color, level.intValue(), price.longValue(), speed.doubleValue(), jump.doubleValue())) != null)
                    throw new IllegalArgumentException("config.yml: mounts 에 같은 id 가 두 번 있음: " + id);
            }
            return out;
        }
    }

    private static final long CALM_MS = 5000;
    private static final double RUN = 5.6, PER_SPEED = 43;

    private final JhRpgPlugin plugin;
    private final NamespacedKey ownKey, lastKey, bellKey;
    private final Map<UUID, Horse> riding = new HashMap<>();
    /** 마지막으로 때리거나 맞은 때 */
    private final Map<UUID, Long> fought = new HashMap<>();

    Mounts(JhRpgPlugin plugin) {
        this.plugin = plugin;
        ownKey = new NamespacedKey(plugin, "mounts");
        lastKey = new NamespacedKey(plugin, "mount_last");
        bellKey = new NamespacedKey(plugin, "mount_bell");
    }

    void shutdown() { for (var id : List.copyOf(riding.keySet())) off(id); }

    boolean riding(Player p) { return riding.containsKey(p.getUniqueId()); }

    private List<String> owned(Player p) {
        var s = p.getPersistentDataContainer().getOrDefault(ownKey, PersistentDataType.STRING, "");
        return s.isEmpty() ? List.of() : List.of(s.split(";"));
    }

    // ── 타기와 내리기 ──

    /** 부를 수 없는 까닭. 부를 수 있으면 null */
    private String refuse(Player p) {
        var at = p.getLocation();
        if (!Continent.here(p.getWorld())) return "말은 대륙에서만 부를 수 있습니다.";
        if (p.isDead() || p.isInsideVehicle() || p.getGameMode() == GameMode.SPECTATOR) return "지금은 탈 수 없습니다.";
        if (plugin.archery().playing(p)) return "활터 놀이가 끝난 뒤에 불러 주세요.";
        if (!calm(p)) return "싸우는 동안에는 말이 다가오지 않습니다. 잠시 뒤에 불러 주세요.";
        if (at.getBlock().isLiquid() || !at.clone().subtract(0, 0.6, 0).getBlock().isSolid()) return "단단한 땅 위에 서서 불러 주세요.";
        if (at.getWorld().hasCollisionsIn(new BoundingBox(at.getX() - 0.6, at.getY() + 1.05, at.getZ() - 0.6, at.getX() + 0.6, at.getY() + 2.9, at.getZ() + 0.6))) return "말이 설 자리가 좁습니다. 넓은 곳에서 불러 주세요.";
        return null;
    }

    private void ride(Player p, Mount m) {
        var why = refuse(p);
        if (why != null) {
            p.sendMessage(line(why, NamedTextColor.RED));
            return;
        }
        var horse = p.getWorld().spawn(p.getLocation(), Horse.class, h -> {
            h.setPersistent(false);
            h.getPersistentDataContainer().set(ownKey, PersistentDataType.STRING, m.id);
            h.setAdult();
            h.setInvulnerable(true);
            h.setTamed(true);
            h.setOwner(p);
            h.setStyle(Horse.Style.NONE);
            h.setColor(Horse.Color.BROWN);
            h.getAttribute(Attribute.MOVEMENT_SPEED).setBaseValue(m.speed);
            h.getAttribute(Attribute.JUMP_STRENGTH).setBaseValue(m.jump);
            h.getAttribute(Attribute.SAFE_FALL_DISTANCE).setBaseValue(12); // 산길을 뛰어내려도 다치지 않게
            h.getInventory().setSaddle(ItemStack.of(Material.SADDLE));
            var coat = ItemStack.of(Material.IRON_HORSE_ARMOR); // 털과 마구 그림을 말 갑옷 자리에 입힌다
            coat.setData(DataComponentTypes.EQUIPPABLE, Equippable.equippable(EquipmentSlot.BODY).assetId(Key.key("jhrpg", "mount_" + m.id)).build());
            h.getInventory().setArmor(coat);
        });
        if (!horse.addPassenger(p)) {
            horse.remove();
            p.sendMessage(line("지금은 탈 수 없습니다.", NamedTextColor.RED));
            return;
        }
        riding.put(p.getUniqueId(), horse);
        p.getPersistentDataContainer().set(lastKey, PersistentDataType.STRING, m.id);
        puff(horse);
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_HORSE_AMBIENT, 0.8f, 1f);
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_HORSE_SADDLE, 0.7f, 1f);
        p.sendActionBar(line(m.name + "  ", m.color).append(line("웅크리기: 내리기 · 점프 꾹: 높이 뛰기", NamedTextColor.GRAY)));
    }

    private static void puff(Horse h) { h.getWorld().spawnParticle(Particle.CLOUD, h.getLocation().add(0, 0.8, 0), 16, 0.6, 0.5, 0.6, 0.03); }

    /** 말에서 내리거나 앉은 자리에서 일어난다. 말은 사라진다 */
    void off(Player p) {
        off(p.getUniqueId());
        plugin.rest().up(p);
    }

    /** 싸움을 멈춘 지 조금 지났는지 */
    boolean calm(Player p) { return System.currentTimeMillis() - fought.getOrDefault(p.getUniqueId(), 0L) >= CALM_MS; }

    private void off(UUID id) {
        var horse = riding.remove(id);
        if (horse == null) return;
        puff(horse);
        horse.eject();
        horse.remove();
    }

    /** 말방울과 /탈것 타기: 타고 있으면 내리고, 아니면 마지막에 탄 말을 부른다 */
    private void toggle(Player p) {
        if (riding(p)) {
            off(p);
            return;
        }
        var own = owned(p);
        var all = plugin.mountList();
        var last = all.get(p.getPersistentDataContainer().getOrDefault(lastKey, PersistentDataType.STRING, ""));
        if (last == null || !own.contains(last.id)) last = own.stream().map(all::get).filter(java.util.Objects::nonNull).findFirst().orElse(null);
        if (last == null) open(p);
        else ride(p, last);
    }

    // ── 창 ──

    @Override
    public boolean onCommand(CommandSender sender, Command c, String l, String[] a) {
        if (!(sender instanceof Player p) || plugin.profiles().get(p) == null) return true;
        if (a.length > 0 && a[0].equals("타기")) toggle(p);
        else open(p);
        return true;
    }

    private void open(Player p) {
        var profile = plugin.profiles().get(p);
        var own = owned(p);
        var body = new ArrayList<DialogBody>();
        var buttons = new ArrayList<ActionButton>();
        for (var m : plugin.mountList().values()) {
            boolean mine = own.contains(m.id), high = profile.level() >= m.level;
            body.add(Ui.item(Town.prop("mount/" + m.id), List.of(line(m.name, m.color).append(line("  달리기의 " + Math.round(m.speed * PER_SPEED / RUN * 10) / 10.0 + "배", NamedTextColor.WHITE)),
                    line(m.text, NamedTextColor.GRAY),
                    mine ? line("내 말", NamedTextColor.GREEN) : line("Lv." + m.level, high ? NamedTextColor.GREEN : NamedTextColor.RED).append(line("  " + String.format("%,dG", m.price), profile.gold() >= m.price ? NamedTextColor.GOLD : NamedTextColor.RED)))));
            buttons.add(plugin.ui().button(mine ? m.name + " 타기" : m.name + " 사기", mine ? NamedTextColor.GREEN : high ? NamedTextColor.YELLOW : NamedTextColor.DARK_GRAY, 120, mine ? q -> call(q, m) : q -> ask(q, m)));
        }
        if (riding(p)) buttons.add(plugin.ui().button("내리기", NamedTextColor.YELLOW, 120, this::off));
        if (!own.isEmpty() && !hasBell(p)) buttons.add(plugin.ui().button("말방울 받기", NamedTextColor.AQUA, 120, q -> {
            if (hasBell(q)) return;
            if (q.getInventory().firstEmpty() == -1) q.sendMessage(line("가방에 빈 칸이 없습니다.", NamedTextColor.RED));
            else bell(q);
        }));
        plugin.ui().show(p, Board.Art.MOUNTS, null, body, List.of(), buttons, 3, null);
    }

    private void call(Player p, Mount m) {
        off(p);
        ride(p, m);
    }

    private void ask(Player p, Mount m) {
        var profile = plugin.profiles().get(p);
        String why = owned(p).contains(m.id) ? "이미 산 말입니다." : profile.level() < m.level ? "Lv." + m.level + " 부터 탈 수 있습니다." : profile.gold() < m.price ? "골드가 부족합니다. (" + String.format("%,dG", m.price) + " 필요)" : null;
        if (why != null) {
            p.sendMessage(line(why, NamedTextColor.RED));
            return;
        }
        plugin.ui().confirm(p, Board.Art.MOUNTS, List.of(Ui.item(Town.prop("mount/" + m.id), List.of(line(m.name, m.color).append(line("  " + String.format("%,dG", m.price), NamedTextColor.GOLD)), line("이 말을 살까요?", NamedTextColor.WHITE)))),
                line("사기", NamedTextColor.GREEN), q -> buy(q, m), line("취소", NamedTextColor.GRAY), this::open);
    }

    private void buy(Player p, Mount m) {
        var profile = plugin.profiles().get(p);
        var own = new ArrayList<>(owned(p));
        if (own.contains(m.id) || profile.level() < m.level || !profile.spendGold(m.price)) return;
        own.add(m.id);
        p.getPersistentDataContainer().set(ownKey, PersistentDataType.STRING, String.join(";", own));
        p.getPersistentDataContainer().set(lastKey, PersistentDataType.STRING, m.id);
        p.saveData(); // 골드와 말이 어긋나지 않게 함께 적는다
        plugin.profiles().saveAsync(profile);
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.6f, 1.3f);
        p.sendMessage(line("[탈것] ", NamedTextColor.GOLD).append(line(m.name, m.color)).append(line(": 이제 내 말입니다. 말방울을 우클릭하거나 /탈것 으로 부르세요.", NamedTextColor.WHITE)));
        if (!hasBell(p) && p.getInventory().firstEmpty() != -1) bell(p);
        open(p);
    }

    // ── 말방울 ──

    private boolean isBell(ItemStack i) { return i != null && i.getPersistentDataContainer().has(bellKey); }

    private boolean hasBell(Player p) {
        for (var i : p.getInventory().getContents()) if (isBell(i)) return true;
        return false;
    }

    private void bell(Player p) {
        var item = Town.prop("mount/bell");
        item.setData(DataComponentTypes.MAX_STACK_SIZE, 1);
        ChestUi.label(item, List.of(line("말방울", NamedTextColor.GOLD), line("우클릭: 마지막에 탄 말을 부르거나 내리기", NamedTextColor.GRAY), line("잃어버려도 /탈것 에서 다시 받습니다", NamedTextColor.DARK_GRAY)));
        item.editMeta(m -> m.getPersistentDataContainer().set(bellKey, PersistentDataType.BYTE, (byte) 1));
        p.getInventory().addItem(item);
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (!e.getAction().isRightClick() || !isBell(e.getItem())) return;
        e.setCancelled(true);
        if (e.getHand() != EquipmentSlot.HAND || plugin.profiles().get(e.getPlayer()) == null) return;
        e.getPlayer().playSound(e.getPlayer().getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.8f, 1.4f);
        toggle(e.getPlayer());
    }

    /** 레벨이 올라 탈 수 있게 된 말을 알린다 */
    void onLevel(Player p, int from, int to) {
        for (var m : plugin.mountList().values()) if (from < m.level && to >= m.level && !owned(p).contains(m.id))
            p.sendMessage(line("[탈것] ", NamedTextColor.GOLD).append(line(m.name, m.color)).append(line(": 이제 탈 수 있는 레벨입니다. /탈것", NamedTextColor.WHITE)));
    }

    // ── 이벤트 ──

    private boolean ours(org.bukkit.entity.Entity e) { return e instanceof Horse h && riding.containsValue(h); }

    /** 웅크려 내리거나, 다른 곳으로 옮겨지거나, 깊은 물에 빠졌을 때 */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDismount(EntityDismountEvent e) {
        if (e.getEntity() instanceof Player p && e.getDismounted().equals(riding.get(p.getUniqueId()))) p.getScheduler().run(plugin, t -> off(p), () -> off(p.getUniqueId()));
    }

    /** 타고 있는 동안 서버가 갑자기 꺼졌으면 말이 사람 자료에 남아 함께 돌아온다 */
    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        e.getPlayer().getScheduler().run(plugin, t -> {
            if (e.getPlayer().getVehicle() instanceof Horse h && h.getPersistentDataContainer().has(ownKey) && !ours(h)) h.remove();
        }, null);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        off(e.getPlayer());
        fought.remove(e.getPlayer().getUniqueId());
    }

    private void fight(Player p) {
        fought.put(p.getUniqueId(), System.currentTimeMillis());
        off(p);
    }

    /** 권능을 쓸 때 (Skills) */
    void onSkill(Player p) { fight(p); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p) {
            if (e instanceof EntityDamageByEntityEvent) fight(p);
            else off(p);
        }
        if (!(e instanceof EntityDamageByEntityEvent by)) return;
        var from = by.getDamager() instanceof Projectile s && s.getShooter() instanceof Player shooter ? shooter : by.getDamager();
        if (from instanceof Player p && p != e.getEntity()) fight(p);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onShoot(ProjectileLaunchEvent e) {
        if (e.getEntity().getShooter() instanceof Player p && riding(p)) fight(p);
    }

    /** 말을 탄 채 가방을 열면 말의 짐칸이 열린다. 안장을 빼지 못하게 막고 메뉴를 연다 */
    @EventHandler
    public void onInventory(InventoryOpenEvent e) {
        if (!(e.getInventory().getHolder(false) instanceof Horse h) || !ours(h)) return;
        e.setCancelled(true);
        if (e.getPlayer() instanceof Player p) p.getScheduler().run(plugin, t -> plugin.menu().open(p), null);
    }

    /** 끈을 묶거나 먹이를 주지 못한다 */
    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEntityEvent e) { if (ours(e.getRightClicked())) e.setCancelled(true); }
}
