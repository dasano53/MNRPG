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
 * 숨은 스승의 비기와 이름난 무기를 처음 얻은 사람도 적는다: secret.<직업>, relic.<무기> = {date, player}
 * 바람 활터의 최고 기록: range = {date, player, score}
 * 월척의 가장 긴 기록: fish.<물고기 id> = {date, player, size(mm)}
 * 던전 공략 기록: record.<던전 id>.<심연 단계, 보통은 0>.first 와 best = {date, players, sec}. 보통의 first 에는 동상(Honors)의 모습 looks 도 적는다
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

    private void save() {
        try {
            data.save(file);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "progress.yml 저장 실패: 서버를 다시 켜면 첫 토벌과 레벨 상한 기록이 되돌아갑니다", e);
        }
    }

    /** 숨은 스승의 비기를 서버에서 처음 이었으면 모두에게 알린다. 있는 곳은 말하지 않는다 */
    void onSecret(Player p, Masters.Master m) {
        first(p, "secret." + m.career().name(), "비기", "숨은 스승을 찾아 " + m.career().next + "의 비기 「" + m.secret() + "」을(를) 처음으로 이었습니다!");
    }

    void onRelic(Player p, Relics.Relic r) {
        first(p, "relic." + r.kind().id, "이름난 무기", "「" + r.name() + "」의 첫 주인이 되었습니다!");
    }

    /** 바람 활터의 서버 최고 기록 (이름, 점수). 없으면 null */
    Map.Entry<String, Integer> range() { return data.contains("range") ? Map.entry(data.getString("range.player", ""), data.getInt("range.score")) : null; }

    void onRange(Player p, int score) {
        var top = range();
        if (score <= (top == null ? 0 : top.getValue())) return;
        data.set("range.date", LocalDate.now().toString());
        data.set("range.player", p.getName());
        data.set("range.score", score);
        save();
        plugin.getServer().broadcast(Weapons.line("[바람 활터] ", NamedTextColor.LIGHT_PURPLE).append(Weapons.line(p.getName() + " 님이 " + score + "점으로 최고 기록을 세웠습니다!", NamedTextColor.WHITE)));
    }

    /** 이 물고기의 서버 최고 기록 (이름, mm). 없으면 null */
    Map.Entry<String, Integer> fish(String id) { return data.contains("fish." + id) ? Map.entry(data.getString("fish." + id + ".player", ""), data.getInt("fish." + id + ".size")) : null; }

    /** 가장 긴 놈이면 적고 모두에게 알린다 */
    boolean onFish(Player p, Angling.Fish f, int size) {
        var top = fish(f.id());
        if (top != null && size <= top.getValue()) return false;
        data.set("fish." + f.id() + ".date", LocalDate.now().toString());
        data.set("fish." + f.id() + ".player", p.getName());
        data.set("fish." + f.id() + ".size", size);
        save();
        plugin.getServer().broadcast(Weapons.line("[월척] ", NamedTextColor.LIGHT_PURPLE).append(Weapons.line(p.getName() + " 님이 " + f.name() + (top == null ? "의 첫 기록을 남겼습니다! " : "의 가장 긴 기록을 세웠습니다! "), NamedTextColor.WHITE))
                .append(Weapons.line((top == null ? "" : Angling.cm(top.getValue()) + " → ") + Angling.cm(size), NamedTextColor.YELLOW)));
        return true;
    }

    record Record(String date, List<String> players, int sec) {}

    /** 던전의 첫 공략(first) 또는 가장 빠른 공략. 없으면 null */
    Record record(String dungeon, int tier, boolean first) {
        var path = "record." + dungeon + "." + tier + (first ? ".first" : ".best");
        return data.contains(path) ? new Record(data.getString(path + ".date", ""), data.getStringList(path + ".players"), data.getInt(path + ".sec")) : null;
    }

    /** 보스를 sec 초 만에 쓰러뜨렸다. 첫 공략이거나 가장 빠르면 적고 모두에게, 아니면 그 자리의 사람에게만 알린다 */
    void onRecord(DungeonConfig.DungeonDef def, int tier, List<Player> party, int sec) {
        if (party.isEmpty()) return;
        var best = record(def.id(), tier, false);
        var now = new Record(LocalDate.now().toString(), party.stream().map(Player::getName).toList(), sec);
        var tag = Weapons.line("[공략 기록] ", NamedTextColor.LIGHT_PURPLE);
        if (best != null && sec >= best.sec()) {
            for (var p : party) p.sendMessage(tag.append(Weapons.line("이번 " + Records.time(sec) + ", 가장 빠른 기록 " + Records.time(best.sec()) + " (" + Records.names(best) + ")", NamedTextColor.GRAY)));
            return;
        }
        if (best == null) put(def.id(), tier, "first", now);
        put(def.id(), tier, "best", now);
        boolean statue = best == null && tier == 0;
        if (statue) data.set("record." + def.id() + ".0.first.looks", party.stream().limit(Honors.MAX).map(p -> Honors.Look.of(p).write()).toList());
        save();
        plugin.getServer().broadcast(tag.append(Weapons.line(Records.names(now) + " 님이 " + def.name() + (best == null ? "의 첫 공략 기록을 남겼습니다! " : "의 가장 빠른 기록을 세웠습니다! "), NamedTextColor.WHITE))
                .append(Weapons.line((best == null ? "" : Records.time(best.sec()) + " → ") + Records.time(sec), NamedTextColor.YELLOW)));
        if (!statue) return;
        plugin.honors().refresh(def.id());
        plugin.getServer().broadcast(Weapons.line("[기림길] ", NamedTextColor.LIGHT_PURPLE).append(Weapons.line("수도 광장의 회랑에 이들의 동상이 세워졌습니다.", NamedTextColor.WHITE)));
    }

    /** 보통 난이도를 처음 공략한 사람들의 그때 모습. 없으면 빈 목록 */
    List<Honors.Look> looks(String dungeon) { return data.getMapList("record." + dungeon + ".0.first.looks").stream().map(Honors.Look::read).toList(); }

    private void put(String dungeon, int tier, String kind, Record r) {
        var path = "record." + dungeon + "." + tier + "." + kind;
        data.set(path + ".date", r.date());
        data.set(path + ".players", r.players());
        data.set(path + ".sec", r.sec());
    }

    private void first(Player p, String path, String tag, String text) {
        if (data.contains(path)) return;
        data.set(path + ".date", LocalDate.now().toString());
        data.set(path + ".player", p.getName());
        save();
        plugin.getServer().broadcast(Weapons.line("[" + tag + "] ", NamedTextColor.LIGHT_PURPLE).append(Weapons.line(p.getName() + " 님이 " + text, NamedTextColor.WHITE)));
        for (var q : plugin.getServer().getOnlinePlayers()) q.playSound(q.getLocation(), org.bukkit.Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.7f, 1.2f);
    }

    /** 토벌을 깼을 때. 상한이 오르면 서버 전체에 알리고, 쌓아 둔 경험치로 오를 사람은 바로 오른다 */
    void onClear(DungeonConfig.DungeonDef def, List<Player> party) {
        if (!plugin.config().capRaids().containsKey(def.id()) || cleared(def.id())) return;
        var names = party.stream().map(Player::getName).toList();
        int before = levelCap();
        data.set("cleared." + def.id() + ".date", LocalDate.now().toString());
        data.set("cleared." + def.id() + ".players", names);
        save();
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
