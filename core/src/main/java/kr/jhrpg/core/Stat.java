package kr.jhrpg.core;

/** 전투 스탯은 레벨업마다 1, 생활 스탯은 5레벨마다 1 포인트를 받는다. */
public enum Stat {
    STR("힘", true),
    DEX("민첩", true),
    INT("지능", true),
    VIT("체력", true),
    MINING("광질", false),
    FARMING("약초", false),
    FISHING("낚시", false),
    COOKING("요리", false),
    SMITHING("대장", false);

    public final String displayName;
    public final boolean combat;

    Stat(String displayName, boolean combat) {
        this.displayName = displayName;
        this.combat = combat;
    }
}
