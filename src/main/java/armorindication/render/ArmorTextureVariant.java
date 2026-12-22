package armorindication.render;

public enum ArmorTextureVariant {
    NONE, SPECIAL, SPECIAL_MENDING;

    public boolean isCustom() {
        return this != NONE;
    }
}
