package kr.jhrpg.core;

/** 무기 = 직업. 들고 있는 무기에 따라 쓸 수 있는 스킬이 정해진다. */
public enum WeaponType {
    SWORD("검과 방패"),
    GREATSWORD("대검"),
    DAGGER("단검"),
    SPEAR("창"),
    AXE("도끼"),
    BOW("활"),
    STAFF("스태프");

    public final String displayName;

    WeaponType(String displayName) {
        this.displayName = displayName;
    }
}
