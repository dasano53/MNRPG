package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.registry.data.dialog.ActionButton;
import kr.jhrpg.core.SkillBook;
import kr.jhrpg.core.WeaponType;
import kr.jhrpg.plugin.RpgConfig.SkillDef;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * 권능 장착 창 (Dialog).
 * 위: 무기 계열 바꾸기 / 가운데: 장착 칸 4개 (F, ⇧F, Q, ⇧Q — 누르면 해제) / 아래: 그 무기의 권능 목록
 * 권능을 누르면 빈 칸에 장착하고, 칸이 다 찼거나 이미 장착했으면 넣을 칸을 고르는 창이 뜬다.
 */
public final class SkillGui {
    private final JhRpgPlugin plugin;

    public SkillGui(JhRpgPlugin plugin) {
        this.plugin = plugin;
    }

    public void open(Player p) {
        var held = plugin.weapons().held(p);
        open(p, held != null ? held : WeaponType.SWORD);
    }

    private void open(Player p, WeaponType weapon) {
        var profile = plugin.profiles().get(p);
        if (profile == null) return;
        var book = profile.skills();
        var types = WeaponType.values();
        var prev = types[(weapon.ordinal() + types.length - 1) % types.length];
        var next = types[(weapon.ordinal() + 1) % types.length];

        var buttons = new ArrayList<ActionButton>();
        buttons.add(plugin.ui().button("◀ " + prev.displayName, NamedTextColor.GRAY, 150, pl -> { click(pl); open(pl, prev); }));
        buttons.add(plugin.ui().button(next.displayName + " ▶", NamedTextColor.GRAY, 150, pl -> { click(pl); open(pl, next); }));

        var loadout = book.loadout(weapon);
        for (int i = 0; i < SkillBook.SLOTS; i++) {
            var def = loadout[i] == null ? null : plugin.config().skillById().get(loadout[i]);
            var key = "[" + Skills.KEY_LABELS[i] + "] ";
            int slot = i;
            if (def == null) {
                buttons.add(plugin.ui().button(line(key + "빈 칸", NamedTextColor.GRAY),
                        List.of(line("아래 권능을 눌러 장착", NamedTextColor.GRAY)), 150, pl -> open(pl, weapon)));
            } else {
                var tip = new ArrayList<>(describe(def));
                tip.add(line("누르면 해제", NamedTextColor.YELLOW));
                buttons.add(plugin.ui().button(line(key + def.name(), def.grade().color), tip, 150, pl -> {
                    var pr = plugin.profiles().get(pl);
                    if (pr != null) pr.skills().unequip(weapon, slot);
                    click(pl);
                    open(pl, weapon);
                }));
            }
        }

        for (var def : plugin.config().skills().get(weapon)) {
            boolean known = book.knows(def.id());
            boolean equipped = Arrays.asList(loadout).contains(def.id());
            var tip = new ArrayList<>(describe(def));
            tip.add(!known ? line("미습득 — 스킬 카드가 필요하다", NamedTextColor.RED)
                    : equipped ? line("장착 중 — 누르면 칸 옮기기", NamedTextColor.GREEN)
                    : line("누르면 장착", NamedTextColor.YELLOW));
            var label = line((equipped ? "✔ " : "") + "[" + def.grade().displayName + "] " + def.name(),
                    known ? def.grade().color : NamedTextColor.GRAY);
            buttons.add(plugin.ui().button(label, tip, 150, pl -> pick(pl, weapon, def)));
        }

        plugin.ui().show(p, Board.Art.valueOf("SKILL_" + weapon.name()), List.of(Ui.text(
                line("권능은 해당 계열 무기를 주 손에 들었을 때만 쓸 수 있다.", NamedTextColor.WHITE),
                line("F / Shift+F / Q / Shift+Q 로 1~4번 칸 사용", NamedTextColor.GRAY),
                line("검과 방패 외의 무기는 보조 손을 비워야 한다. 희귀 이상 권능은 스킬 카드로 배운다.", NamedTextColor.GRAY))),
                buttons, 2, null);
    }

    private void pick(Player p, WeaponType weapon, SkillDef def) {
        var profile = plugin.profiles().get(p);
        if (profile == null) return;
        var book = profile.skills();
        if (!book.knows(def.id())) {
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1f, 0.5f);
            open(p, weapon);
            return;
        }
        int empty = book.firstEmpty(weapon);
        if (empty >= 0 && !Arrays.asList(book.loadout(weapon)).contains(def.id())) {
            book.equip(weapon, empty, def.id());
            click(p);
            open(p, weapon);
            return;
        }
        // 넣을 칸 고르기
        var loadout = book.loadout(weapon);
        var buttons = new ArrayList<ActionButton>();
        for (int i = 0; i < SkillBook.SLOTS; i++) {
            var cur = loadout[i] == null ? null : plugin.config().skillById().get(loadout[i]);
            int slot = i;
            buttons.add(plugin.ui().button(line("[" + Skills.KEY_LABELS[i] + "] " + (cur == null ? "빈 칸" : cur.name()),
                            cur == null ? NamedTextColor.GRAY : cur.grade().color),
                    List.of(line("이 칸에 " + def.name() + " 넣기", NamedTextColor.YELLOW)), 150, pl -> {
                        var pr = plugin.profiles().get(pl);
                        if (pr != null) pr.skills().equip(weapon, slot, def.id());
                        click(pl);
                        open(pl, weapon);
                    }));
        }
        plugin.ui().show(p, Board.Art.valueOf("SKILL_" + weapon.name()), List.of(Ui.text(line(def.name() + " 을(를) 넣을 칸을 고르세요.", def.grade().color))),
                buttons, 2, pl -> open(pl, weapon));
    }

    private static void click(Player p) {
        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.4f);
    }

    private static List<Component> describe(SkillDef def) {
        var lines = new ArrayList<Component>();
        lines.add(line(def.desc(), NamedTextColor.WHITE));
        lines.add(line(String.format("재사용 %.0f초 · 마나 %.0f · 계수 %.1f", def.cooldownSec(), def.mana(), def.power()), NamedTextColor.DARK_AQUA));
        if (def.invulnSec() > 0) lines.add(line(String.format("무적 %.1f초", def.invulnSec()), NamedTextColor.AQUA));
        return lines;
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
