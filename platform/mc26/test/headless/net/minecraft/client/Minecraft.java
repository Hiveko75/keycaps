package net.minecraft.client;

public final class Minecraft {
    private static final Minecraft GAME = new Minecraft();
    public final Options options = new Options();
    public static Minecraft getInstance() { return GAME; }
    public Minecraft getLanguageManager() { return this; }
    public String getSelected() { return "en_us"; }
    public Minecraft getWindow() { return this; }
    public int getGuiScale() { return 2; }
    public Minecraft getSoundManager() { return this; }
    public void play(Object sound) { clicks++; }
    private int clicks;
    public int clicks() { return clicks; }
}
