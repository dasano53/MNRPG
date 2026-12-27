package kr.jhrpg.plugin;

import kr.jhrpg.core.PlayerProfile;
import com.destroystokyo.paper.event.player.PlayerConnectionCloseEvent;
import org.bukkit.Bukkit;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/** 접속 중인 플레이어의 프로필 캐시. 접속 전에 비동기로 읽고, 나갈 때 비동기로 저장한다. */
public final class Profiles implements Listener {
    private final JhRpgPlugin plugin;
    private final ProfileStore store;
    private final Map<UUID, PlayerProfile> cache = new ConcurrentHashMap<>();

    public Profiles(JhRpgPlugin plugin, ProfileStore store) {
        this.plugin = plugin;
        this.store = store;
    }

    public PlayerProfile get(Player p) {
        return cache.get(p.getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void preLogin(AsyncPlayerPreLoginEvent e) {
        if (e.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) return;
        // 같은 계정이 아직 접속 중이면 그 프로필이 최신이다. DB 값으로 덮으면 나갈 때 옛 값이 저장된다
        if (cache.containsKey(e.getUniqueId())) return;
        try {
            cache.put(e.getUniqueId(), store.load(e.getUniqueId()));
        } catch (Exception ex) {
            plugin.getLogger().log(Level.SEVERE, "프로필 로드 실패: " + e.getUniqueId(), ex);
            // 데이터가 날아간 채로 들어와서 덮어쓰는 사고를 막는다
            e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    net.kyori.adventure.text.Component.text("플레이어 데이터를 불러오지 못했습니다. 잠시 후 다시 접속해 주세요."));
        }
    }

    @EventHandler
    public void join(PlayerJoinEvent e) {
        var profile = get(e.getPlayer());
        if (profile == null) { // /reload 등으로 캐시가 비었을 때
            e.getPlayer().kick(net.kyori.adventure.text.Component.text("플레이어 데이터가 없습니다. 다시 접속해 주세요."));
            return;
        }
        plugin.skills().grantStarterSkills(profile);
        plugin.weapons().refreshInventory(e.getPlayer());
        applyAttributes(e.getPlayer());
        profile.setMana(plugin.config().formula().maxMana(profile));
        plugin.combat().grantExp(e.getPlayer(), 0); // 없는 사이 상한이 올랐으면 쌓아 둔 경험치로 오른다
    }

    /** 화이트리스트 등에 막혀 들어오지 못한 사람의 프로필은 저장하지 않고 버린다 */
    @EventHandler
    public void closed(PlayerConnectionCloseEvent e) {
        if (Bukkit.getPlayer(e.getPlayerUniqueId()) == null) cache.remove(e.getPlayerUniqueId());
    }

    @EventHandler
    public void quit(PlayerQuitEvent e) {
        var profile = cache.remove(e.getPlayer().getUniqueId());
        if (profile != null) saveAsync(profile);
    }

    /** 스탯이 바뀌면 최대 체력 등을 다시 적용한다. */
    public void applyAttributes(Player p) {
        var profile = get(p);
        var maxHp = p.getAttribute(Attribute.MAX_HEALTH);
        if (profile == null || maxHp == null) return;
        maxHp.setBaseValue(plugin.config().formula().maxHp(profile) + plugin.gear().stats(p).hp());
        if (p.getHealth() > maxHp.getValue()) p.setHealth(maxHp.getValue());
    }

    public void saveAsync(PlayerProfile profile) {
        plugin.getServer().getAsyncScheduler().runNow(plugin, t -> save(profile));
    }

    public void saveAllAsync() {
        cache.values().forEach(this::saveAsync);
    }

    /** 지금 스레드에서 전부 저장 (서버 종료 시, 순위를 읽기 전) */
    public void saveAllNow() {
        cache.values().forEach(this::save);
    }

    public void loadOnline() {
        for (var p : plugin.getServer().getOnlinePlayers()) {
            try {
                var profile = store.load(p.getUniqueId());
                cache.put(p.getUniqueId(), profile);
                plugin.skills().grantStarterSkills(profile);
                applyAttributes(p);
            } catch (Exception ex) {
                plugin.getLogger().log(Level.SEVERE, "프로필 로드 실패: " + p.getName(), ex);
            }
        }
    }

    private void save(PlayerProfile profile) {
        try {
            store.save(profile);
        } catch (Exception ex) {
            plugin.getLogger().log(Level.SEVERE, "프로필 저장 실패: " + profile.id, ex);
        }
    }
}
