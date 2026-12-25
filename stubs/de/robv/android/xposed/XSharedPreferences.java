package de.robv.android.xposed;

import java.io.File;

public class XSharedPreferences {
    public XSharedPreferences(String packageName, String prefFileName) {}
    public XSharedPreferences(String packageName) {}
    public boolean makeWorldReadable() { return false; }
    public File getFile() { return null; }
    public boolean hasFileChanged() { return false; }
    public void reload() {}
    public String getString(String key, String defValue) { return defValue; }
    public int getInt(String key, int defValue) { return defValue; }
    public long getLong(String key, long defValue) { return defValue; }
    public boolean getBoolean(String key, boolean defValue) { return defValue; }
}
