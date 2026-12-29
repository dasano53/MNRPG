package kr.jhrpg.plugin;

import kr.jhrpg.plugin.DungeonConfig.DungeonDef;
import kr.jhrpg.plugin.DungeonConfig.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * 되돌아보기: 보스에게 져서 돌아온 사람에게 보스가 얼마나 남았는지, 무엇에 쓰러졌고 어떻게 피하는지 보여 주고 바로 다시 도전하게 한다.
 * 던전과 단계마다 보스를 가장 많이 깎은 판을 플레이어 데이터에 적어 두고, 깨면 지운다.
 */
final class Defeat {
    /** 쓰러진 까닭. tip: 피하는 법 (보스의 공격이 아니면 null) */
    record Cause(String name, String tip) {}

    private final JhRpgPlugin plugin;
    private final NamespacedKey bestKey;

    Defeat(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.bestKey = new NamespacedKey(plugin, "best_try");
    }

    /** 이 사람을 쓰러뜨린 것. 때린 것이 없으면 null */
    static Cause cause(Entity by) {
        if (by == null || by instanceof Player) return null;
        var boss = Boss.of(by);
        if (boss == null) return new Cause(by.getName(), null);
        return boss.cause == null ? new Cause("맨몸 공격", "예고가 없을 때는 보스에게서 두세 걸음 떨어지세요") : of(boss.cause);
    }

    /** 새 공격을 만들면 여기에 이름과 피하는 법도 적는다 */
    static Cause of(Pattern pattern) {
        return switch (pattern) {
            case SLAM -> new Cause("대지 강타", "보스 둘레의 원 밖으로 물러나세요");
            case CHARGE -> new Cause("돌진", "붉은 길에서 옆으로 비켜서세요");
            case METEOR -> new Cause("고드름", "발밑에 원이 생기면 곧바로 벗어나세요");
            case FISSURE -> new Cause("균열 참격", "갈라질 길의 옆으로 비켜서세요");
            case RING -> new Cause("불의 고리", "바깥이 터질 때는 보스 곁으로 파고드세요. 안쪽이 이어서 터지면 다시 나오세요");
            case SWORDS -> new Cause("검의 비", "발밑의 원에서 벗어나 계속 움직이세요");
            case GAZE -> new Cause("해의 눈", "번쩍이기 전에 보스에게서 등을 돌리세요");
            case BREATH -> new Cause("불숨", "왼쪽부터 쓸고 가니 옆구리나 이미 지나간 쪽으로 도세요");
            case SHARE -> new Cause("용의 낙인", "원 안에 모두 모여 나눠 맞으세요");
            case LEAP -> new Cause("덮치기", "떨어질 자리의 원에서 벗어나세요. 이어서 또 뜁니다");
            case BLIZZARD -> new Cause("눈보라", "멈추면 얼어붙으니 계속 움직이세요");
            case GLACIER -> new Cause("빙벽", "얼음벽에 하나 뚫린 틈으로 지나가세요");
            case CLEAVE -> new Cause("갈라 베기", "반쪽을 피한 뒤 곧바로 반대쪽으로 넘어가세요");
            case QUAKE -> new Cause("땅울림", "돌 물결이 닿는 순간 뛰어넘으세요");
            case ROOTS -> new Cause("뿌리 소용돌이", "뿌리 줄기 사이에서 함께 돌며 피하세요");
            case SEEDS -> new Cause("씨앗", "시간이 다 되기 전에 씨앗을 밟아 뭉개세요");
            case MIRAGE -> new Cause("분신", "분신이 지나갈 길에서 옆으로 비켜서세요");
            case FOXFIRE -> new Cause("여우불", "꺼질 때까지 멈추지 말고 달아나세요");
            case MOONLIGHT -> new Cause("달빛", "달빛이 드는 원 안으로 들어가세요");
            case TAILS -> new Cause("꼬리치기", "한 칸을 피한 뒤 방금 맞은 칸으로 옮기세요");
            case WHIRLPOOL -> new Cause("소용돌이", "물살을 거슬러 원 밖으로 달아나세요");
            case BROADSIDE -> new Cause("일제 포격", "빈 줄에 섰다가 방금 터진 줄로 옮기세요");
            case ANCHOR -> new Cause("닻사슬", "초록 원 밖까지 달아나 사슬을 끊으세요");
            case ROLL -> new Cause("구르기", "굴러올 길의 옆으로 비켜서세요. 벽에 닿으면 다시 굴러옵니다");
            case BURROW -> new Cause("모래 잠행", "모래 물결이 발밑에 멈추기 전에 벗어나세요");
            case VENOM -> new Cause("독 뱉기", "떨어질 자리를 피하고 남은 웅덩이를 밟지 마세요");
            case SUNDIAL -> new Cause("해시계", "보스 가까이에서 빛줄기와 같은 쪽으로 도세요");
            case STRAFE -> new Cause("융단 폭격", "날아갈 길에서 비켜서고 불탄 자리를 밟지 마세요");
            case SCATTER -> new Cause("화산탄 표식", "원이 겹치지 않게 서로 떨어지세요");
            case COMET -> new Cause("혈월 낙하", "떨어질 자리에서 가장 먼 곳으로 달아나세요");
            case SHARDS -> new Cause("떠도는 파편", "파편이 벽에서 되돌아오니 지나간 뒤에도 비켜서세요");
            case TOMBS -> new Cause("비석과 칼바람", "바람이 불기 전에 비석 뒤로 숨으세요");
            case SHEAR -> new Cause("불가위", "앞과 뒤를 번갈아 자르니 반대쪽으로 돌아가세요");
            case STALK -> new Cause("뒤쫓는 뿌리", "밟은 자리마다 솟으니 되돌아가지 말고 앞으로 달리세요");
            case BLINK -> new Cause("그림자 걸음", "십자와 엑스자를 번갈아 베니 그 사이에 서세요");
            case SALVO -> new Cause("포문 순서", "번쩍인 차례를 외워 먼저 터진 칸으로 옮기세요");
            case ECLIPSE -> new Cause("일식", "떠도는 그늘을 따라 걸으세요");
            case LANCES -> new Cause("불벼락 창", "창이 지나갈 줄에서 비켜서세요. 마지막 창은 되돌아옵니다");
            case BOULDER -> new Cause("바위 던지기", "떨어질 자리의 원에서 벗어나세요");
            case STAMPEDE -> new Cause("폭주", "바위 뒤에 서면 바위에 부딪혀 정신을 잃습니다");
            case CAGE -> new Cause("뿌리 우리", "초록 틈으로 빠져나가세요");
            case GALE -> new Cause("꽃보라", "바람을 거슬러 달려 가시덤불에서 멀어지세요");
            case PINCER -> new Cause("큰턱", "몸에 바짝 붙거나 옆으로 도세요");
            case RECALL -> new Cause("되부르기", "쇳조각과 보스 사이에 서지 마세요");
        };
    }

    // ── 가장 잘한 판 ──

    /** "던전 id:단계" → 보스에게 남은 체력(%) */
    private Map<String, Integer> best(Player p) {
        var out = new LinkedHashMap<String, Integer>();
        for (var part : p.getPersistentDataContainer().getOrDefault(bestKey, PersistentDataType.STRING, "").split(";")) {
            int cut = part.lastIndexOf('=');
            if (cut > 0) out.put(part.substring(0, cut), Integer.parseInt(part.substring(cut + 1)));
        }
        return out;
    }

    private void save(Player p, Map<String, Integer> best) {
        p.getPersistentDataContainer().set(bestKey, PersistentDataType.STRING, best.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining(";")));
    }

    /** 깼으니 더 잘할 것이 없다 */
    void cleared(Player p, String key) {
        var best = best(p);
        if (best.remove(key) != null) save(p, best);
    }

    // ── 창 ──

    /** 판에서 나온 사람에게. key: 던전과 단계, left: 보스에게 남은 체력의 비율, falls: 쓰러진 까닭 차례로 */
    void show(Player p, DungeonDef def, int tier, String key, String boss, double left, List<Cause> falls) {
        int now = Math.max(1, (int) Math.round(left * 100));
        var best = best(p);
        Integer before = best.get(key);
        if (before == null || now < before) {
            best.put(key, now);
            save(p, best);
        }
        var text = new ArrayList<Component>();
        text.add(line(boss + "  ", NamedTextColor.GOLD).append(line("남은 체력 " + now + "%", NamedTextColor.RED)));
        if (before != null) text.add(now < before ? line("지금까지 가장 잘 싸웠습니다! (그전 " + before + "%)", NamedTextColor.GREEN) : line("가장 잘한 판  " + before + "%", NamedTextColor.GRAY));
        var times = new LinkedHashMap<Cause, Integer>();
        for (var c : falls) times.merge(c, 1, Integer::sum);
        times.forEach((c, n) -> {
            text.add(line("쓰러뜨린 것  ", NamedTextColor.GRAY).append(line(c.name() + (n > 1 ? "  " + n + "번" : ""), NamedTextColor.WHITE)));
            if (c.tip() != null) text.add(line(c.tip(), NamedTextColor.AQUA));
        });
        for (var t : text) p.sendMessage(Component.text("  ").append(t));
        p.sendMessage(Component.text("  " + Dungeons.PASS_MIN + "분 안에 다시 들어가면 보스 문 앞에서 시작합니다. ", NamedTextColor.GRAY)
                .append(Component.text("[다시 도전]", NamedTextColor.GREEN).clickEvent(ClickEvent.runCommand("/던전 다시 " + def.id() + " " + tier))));
        text.add(line(Dungeons.PASS_MIN + "분 안에는 보스 문 앞에서 시작합니다", NamedTextColor.GRAY));
        p.getScheduler().runDelayed(plugin, t -> { // 되살아나는 화면이 사라진 뒤
            if (!p.isOnline() || p.isDead() || plugin.dungeons().inside(p)) return;
            plugin.ui().confirm(p, Board.Art.DUNGEONS, List.of(Ui.text(text.toArray(Component[]::new))),
                    Component.text("다시 도전", NamedTextColor.GREEN), pl -> again(pl, def.id(), tier), Component.text("그만두기", NamedTextColor.GRAY), pl -> { });
        }, null, 15);
    }

    /** 파티원이면 파티장에게 다시 가자고 하고, 아니면 바로 들어간다. 파티가 이미 들어갔으면 따라간다 */
    void again(Player p, String id, int tier) {
        var party = plugin.parties().of(p);
        var def = plugin.dungeonConfig().dungeons().get(id);
        if (def == null || def.raid() || party == null || party.isLeader(p) || plugin.dungeons().inside(p) || plugin.dungeons().open(party, id)) {
            plugin.dungeons().enter(p, id, tier);
            return;
        }
        var leader = party.online().stream().filter(party::isLeader).findFirst().orElse(null);
        if (leader == null) {
            p.sendMessage(Component.text("[파티] 파티장이 접속해 있지 않습니다.", NamedTextColor.RED));
            return;
        }
        leader.sendMessage(Component.text("[파티] " + p.getName() + " 님이 " + def.name() + "에 다시 도전하고 싶어 합니다. ", NamedTextColor.YELLOW)
                .append(Component.text("[다시 도전]", NamedTextColor.GREEN).clickEvent(ClickEvent.runCommand("/던전 다시 " + id + " " + tier))));
        leader.playSound(leader.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.5f);
        p.sendMessage(Component.text("[파티] 파티장에게 다시 도전하자고 했습니다.", NamedTextColor.YELLOW));
    }
}
