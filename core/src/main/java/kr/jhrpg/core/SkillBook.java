package kr.jhrpg.core;

import java.util.*;

/**
 * 권능(스킬) 보유/장착 상태.
 * - 배운 스킬 id 목록
 * - 무기 계열마다 장착 칸 SLOTS 개 (그 무기를 들었을 때 쓰는 스킬)
 * 어떤 스킬이 어느 무기 것인지는 모른다 — 그 검사는 설정을 아는 쪽(plugin)이 한다.
 */
public final class SkillBook {
    public static final int SLOTS = 4;

    private final Set<String> learned = new LinkedHashSet<>();
    private final Map<WeaponType, String[]> loadouts = new EnumMap<>(WeaponType.class);

    public boolean knows(String id) { return learned.contains(id); }
    public Set<String> learned() { return Collections.unmodifiableSet(learned); }

    /** 새로 배웠으면 true, 이미 알던 스킬이면 false */
    public boolean learn(String id) { return learned.add(id); }

    /** 장착 칸 (빈 칸은 null) */
    public String slot(WeaponType weapon, int slot) {
        var arr = loadouts.get(weapon);
        return arr == null ? null : arr[slot];
    }

    public String[] loadout(WeaponType weapon) {
        var arr = loadouts.get(weapon);
        return arr == null ? new String[SLOTS] : arr.clone();
    }

    /** 배운 스킬만 장착할 수 있다. 같은 무기의 다른 칸에 있던 같은 스킬은 빠진다. */
    public boolean equip(WeaponType weapon, int slot, String id) {
        if (slot < 0 || slot >= SLOTS || !learned.contains(id)) return false;
        var arr = loadouts.computeIfAbsent(weapon, w -> new String[SLOTS]);
        for (int i = 0; i < SLOTS; i++) if (id.equals(arr[i])) arr[i] = null;
        arr[slot] = id;
        return true;
    }

    public void unequip(WeaponType weapon, int slot) {
        var arr = loadouts.get(weapon);
        if (arr != null && slot >= 0 && slot < SLOTS) arr[slot] = null;
    }

    /** 첫 빈 칸 번호, 없으면 -1 */
    public int firstEmpty(WeaponType weapon) {
        var arr = loadout(weapon);
        for (int i = 0; i < SLOTS; i++) if (arr[i] == null) return i;
        return -1;
    }

    // ── 저장 형식: learned = "a,b,c" / loadouts = "SWORD=a|b||;DAGGER=..." ──

    public String encodeLearned() {
        return String.join(",", learned);
    }

    public String encodeLoadouts() {
        var sb = new StringJoiner(";");
        loadouts.forEach((w, arr) -> {
            var parts = new String[SLOTS];
            for (int i = 0; i < SLOTS; i++) parts[i] = arr[i] == null ? "" : arr[i];
            sb.add(w.name() + "=" + String.join("|", parts));
        });
        return sb.toString();
    }

    /** 저장소에서 불러올 때만 쓴다. 모르는 무기 이름은 건너뛴다. */
    public void restore(String learnedText, String loadoutText) {
        learned.clear();
        loadouts.clear();
        if (learnedText != null) for (var id : learnedText.split(",")) if (!id.isBlank()) learned.add(id);
        if (loadoutText == null) return;
        for (var entry : loadoutText.split(";")) {
            var kv = entry.split("=", 2);
            if (kv.length != 2) continue;
            WeaponType w;
            try { w = WeaponType.valueOf(kv[0]); } catch (IllegalArgumentException e) { continue; }
            var parts = kv[1].split("\\|", -1);
            var arr = new String[SLOTS];
            for (int i = 0; i < SLOTS && i < parts.length; i++) arr[i] = parts[i].isEmpty() ? null : parts[i];
            loadouts.put(w, arr);
        }
    }
}
