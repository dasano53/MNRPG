package kr.jhrpg.plugin;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.stream.Collectors;

import static net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed;

/**
 * 서버 전체의 진행도. config.yml 의 level-cap-raids 에 적힌 토벌을 누군가 처음 깨면 모두의 레벨 상한이 오른다.
 * 깬 기록은 progress.yml 에 남는다: cleared.<던전 id> = {date, players}
 */
final class Progress {
    private final JhRpgPlugin plugin;
    private final File file;
    private final YamlConfiguration data;

    Progress(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "progress.yml");
        this.data = YamlConfiguration.loadConfiguration(file);
    }

    private boolean cleared(String raid) { return data.contains("cleared." + raid); }

    int levelCap() {
        var cfg = plugin.config();
        int cap = cfg.levelCap();
        for (var e : cfg.capRaids().entrySet()) if (cleared(e.getKey())) cap = Math.max(cap, e.getValue());
        return cap;
    }

    /** 지금 상한을 올려 줄 토벌 (id, 새 상한). 더 없으면 null */
    Map.Entry<String, Integer> next() {
        int cap = levelCap();
        return plugin.config().capRaids().entrySet().stream().filter(e -> e.getValue() > cap).min(Map.Entry.comparingByValue()).orElse(null);
    }

    /** 토벌을 깼을 때. 상한이 오르면 서버 전체에 알리고, 쌓아 둔 경험치로 오를 사람은 바로 오른다 */
    void onClear(DungeonConfig.DungeonDef def, List<Player> party) {
        if (!plugin.config().capRaids().containsKey(def.id()) || cleared(def.id())) return;
        var names = party.stream().map(Player::getName).toList();
        int before = levelCap();
        data.set("cleared." + def.id() + ".date", LocalDate.now().toString());
        data.set("cleared." + def.id() + ".players", names);
        try {
            data.save(file);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "progress.yml 저장 실패: 서버를 다시 켜면 레벨 상한이 되돌아갑니다", e);
        }
        for (var p : party) p.sendMessage(Weapons.line("[첫 토벌] ", NamedTextColor.GOLD).append(Weapons.line(def.name() + " 서버 최초 토벌 보상: "
                + String.join(", ", Mobs.rollDrops(plugin, p, plugin.dungeonConfig().firstClear())), NamedTextColor.WHITE)));
        int cap = levelCap();
        if (cap <= before) return;
        var text = plugin.config().message("cap-raised", unparsed("players", names.stream().collect(Collectors.joining(", "))),
                unparsed("name", def.name()), unparsed("cap", String.valueOf(cap)));
        plugin.getServer().broadcast(text);
        for (var p : plugin.getServer().getOnlinePlayers()) {
            p.playSound(p.getLocation(), org.bukkit.Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 0.8f);
            plugin.combat().grantExp(p, 0);
        }
    }
}
