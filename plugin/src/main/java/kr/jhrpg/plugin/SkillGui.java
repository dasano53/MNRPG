package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import kr.jhrpg.core.SkillBook;
import kr.jhrpg.core.WeaponType;
import kr.jhrpg.plugin.RpgConfig.SkillDef;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * 권능 장착 창 (상자형).
 * 위: 무기 계열 고르기 / 가운데: 장착 칸 4개 (F, ⇧F, Q, ⇧Q — 누르면 해제) / 아래: 그 무기의 권능 목록
 * 권능을 누르면 빈 칸에 장착하고, 칸이 다 찼거나 이미 장착했으면 장착 칸이 빛나면서 넣을 칸을 고른다.
 */
public final class SkillGui {
    private final JhRpgPlugin plugin;

    public SkillGui(JhRpgPlugin plugin) {
        this.plugin = plugin;
    }

    public void open(Player p) {
        var equipped = plugin.weapons().equipped(p);
        open(p, equipped != null ? equipped : WeaponType.SWORD);
    }

    /** 배경 그림(tools/gen_gui.py)의 줄: 문양(닫기·도움말), 무기, 장착 칸, 권능 목록 */
    private static final int TOP_ROW = 0, WEAPON_ROW = 1, ALTAR_ROW = 3, LIST_ROW = 5, ROWS = 6;

    /** 장착 칸 4개는 1, 3, 5, 7 열에 있다 */
    private static int altarCol(int i) { return 1 + i * 2; }

    private void open(Player p, WeaponType weapon) { open(p, weapon, null, 0); }

    /** 한 쪽에 보이는 권능 수 (배경 가운데의 칸) */
    private static final int PAGE = 7;

    /** @param picked 칸을 옮기려고 고른 권능 (없으면 null)
     *  @param page   권능 목록의 쪽 (0부터) */
    private void open(Player p, WeaponType weapon, SkillDef picked, int page) {
        var profile = plugin.profiles().get(p);
        if (profile == null) return;
        var book = profile.skills();
        var loadout = book.loadout(weapon);
        var types = WeaponType.values();

        var art = new ChestUi.Art(ChestUi.SKILL_TOP + weapon.ordinal(), ChestUi.SKILL_BODY + weapon.ordinal())
                .put(6 + (1 + weapon.ordinal()) * 18, ChestUi.TAB, ChestUi.TAB_W);
        if (picked != null)
            for (int i = 0; i < SkillBook.SLOTS; i++) art.put(3 + altarCol(i) * 18, ChestUi.ALTAR, ChestUi.ALTAR_W);
        var ui = new ChestUi.Page(ROWS, art)
                .exit(TOP_ROW, p, plugin.menu())
                .set(8, TOP_ROW, ChestUi.blank(List.of(
                        line("권능 쓰는 법", NamedTextColor.GOLD),
                        line("F / Shift+F / Q / Shift+Q 로 1~4번 칸 사용", NamedTextColor.WHITE),
                        line("해당 계열 무기를 주 손에 들었을 때만 쓸 수 있다.", NamedTextColor.GRAY),
                        line("검과 방패 외의 무기는 보조 손을 비워야 한다.", NamedTextColor.GRAY),
                        line("희귀 이상 권능은 스킬 카드로 배운다.", NamedTextColor.GRAY),
                        line("짝이 되는 권능을 이어 쓰면 연계가 나간다.", NamedTextColor.GREEN))), null);

        for (int i = 0; i < types.length; i++) {
            var type = types[i];
            var icon = ChestUi.label(plugin.weapons().icon(type), List.of(
                    line(type.displayName, TextColor.color(plugin.config().weapons().get(type).color())),
                    type == weapon ? line("지금 보는 무기", NamedTextColor.GRAY) : line("누르면 이 무기의 권능 보기", NamedTextColor.YELLOW)));
            ui.set(1 + i, WEAPON_ROW, icon, pl -> { click(pl); open(pl, type); });
        }

        for (int i = 0; i < SkillBook.SLOTS; i++) {
            int slot = i;
            var def = loadout[i] == null ? null : plugin.config().skillById().get(loadout[i]);
            var key = "[" + Skills.KEY_LABELS[i] + "] ";
            var hint = picked != null ? line("누르면 이 칸에 " + picked.name() + " 넣기", NamedTextColor.YELLOW)
                    : def != null ? line("누르면 해제", NamedTextColor.YELLOW)
                    : line("아래 권능을 눌러 장착", NamedTextColor.GRAY);
            ItemStack icon;
            if (def == null) {
                icon = ChestUi.blank(List.of(line(key + "빈 칸", NamedTextColor.GRAY), hint));
            } else {
                var text = describe(def);
                text.set(0, line(key, NamedTextColor.GRAY).append(text.getFirst()));
                text.add(hint);
                icon = ChestUi.icon("skill/" + def.id(), text);
            }
            ui.set(altarCol(i), ALTAR_ROW, icon, pl -> {
                if (picked != null) book.equip(weapon, slot, picked.id());
                else book.unequip(weapon, slot);
                click(pl);
                open(pl, weapon, null, page);
            });
        }

        var skills = plugin.config().skills().get(weapon);
        if (page > 0) ui.set(0, LIST_ROW, ChestUi.icon("gui/prev", List.of(line("앞쪽 권능", NamedTextColor.YELLOW))), pl -> { click(pl); open(pl, weapon, picked, page - 1); });
        if ((page + 1) * PAGE < skills.size()) ui.set(8, LIST_ROW, ChestUi.icon("gui/next", List.of(line("다음 권능", NamedTextColor.YELLOW))), pl -> { click(pl); open(pl, weapon, picked, page + 1); });
        for (int i = 0; i < PAGE && page * PAGE + i < skills.size(); i++) {
            var def = skills.get(page * PAGE + i);
            boolean known = book.knows(def.id());
            boolean equipped = Arrays.asList(loadout).contains(def.id());
            var text = describe(def);
            text.add(!known ? line("미습득 — 스킬 카드가 필요하다", NamedTextColor.RED)
                    : def == picked ? line("위에서 넣을 칸을 고르세요 (다시 누르면 취소)", NamedTextColor.AQUA)
                    : equipped ? line("장착 중 — 누르면 칸 옮기기", NamedTextColor.GREEN)
                    : line("누르면 장착", NamedTextColor.YELLOW));
            var icon = ChestUi.icon("skill/" + def.id() + (known ? "" : "_locked"), text);
            if (known && equipped) icon.editMeta(m -> m.setEnchantmentGlintOverride(true));
            ui.set(1 + i, LIST_ROW, icon, pl -> pick(pl, weapon, def, picked, page));
        }
        ui.open(p);
    }

    /** 빈 칸이 있으면 바로 장착하고, 칸이 다 찼거나 이미 장착했으면 넣을 칸을 고르게 한다. */
    private void pick(Player p, WeaponType weapon, SkillDef def, SkillDef picked, int page) {
        var profile = plugin.profiles().get(p);
        if (profile == null) return;
        var book = profile.skills();
        if (!book.knows(def.id())) {
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1f, 0.5f);
            return;
        }
        click(p);
        int empty = book.firstEmpty(weapon);
        if (empty >= 0 && !Arrays.asList(book.loadout(weapon)).contains(def.id())) {
            book.equip(weapon, empty, def.id());
            open(p, weapon, null, page);
        } else {
            open(p, weapon, def == picked ? null : def, page);
        }
    }

    private static void click(Player p) {
        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.4f);
    }

    private List<Component> describe(SkillDef def) {
        var lines = new ArrayList<Component>();
        lines.add(line("[" + def.grade().displayName + "] " + def.name(), def.grade().color));
        lines.add(line(def.desc(), NamedTextColor.WHITE));
        lines.add(line(numbers(def), NamedTextColor.DARK_AQUA));
        if (def.invulnSec() > 0) lines.add(line(String.format("무적 %.1f초", def.invulnSec()), NamedTextColor.AQUA));
        var links = plugin.config().links();
        for (var l : links.byTo().values())
            if (l.from() == def || l.to() == def) {
                lines.add(line("연계 " + l.name() + " : 피해 " + Math.round(l.power() * 100) + "%", NamedTextColor.GREEN));
                lines.add(line("  " + l.from().name() + " → " + l.to().name() + " (" + links.window() / 1000 + "초 안에)", NamedTextColor.GRAY));
            }
        return lines;
    }

    /** 재사용·마나와 그 권능의 세기 한 줄 */
    static String numbers(SkillDef def) {
        double pct = def.power() * 100, sec = def.durationSec();
        var power = switch (def.type()) {
            case HEAL -> "회복 " + Weapons.num(def.power());
            case BARRIER -> "보호막 " + Weapons.num(def.power()) + " · " + Weapons.num(sec) + "초";
            case GUARD -> "받는 피해 -" + Weapons.num(pct) + "% · " + Weapons.num(sec) + "초";
            case BUFF -> "주는 피해 +" + Weapons.num(pct) + "% · " + Weapons.num(sec) + "초";
            default -> "피해 " + Math.round(pct) + "%" + (def.hits() > 1 ? " x " + def.hits() + (def.type() == RpgConfig.SkillType.VOLLEY || def.type() == RpgConfig.SkillType.RAIN ? "발" : "번") : "");
        };
        return String.format("재사용 %.0f초 · 마나 %.0f · ", def.cooldownSec(), def.mana()) + power;
    }

    static ItemStack cardIcon(SkillDef def) {
        return cardIcon(def.grade());
    }

    /** 등급별 카드 그림 (어떤 권능인지는 정해지지 않은 카드) */
    @SuppressWarnings("UnstableApiUsage")
    static ItemStack cardIcon(RpgConfig.Grade grade) {
        var item = ItemStack.of(Material.PAPER);
        item.setData(DataComponentTypes.ITEM_MODEL, Key.key("jhrpg:skill_card/" + grade.name().toLowerCase()));
        return item;
    }
}
