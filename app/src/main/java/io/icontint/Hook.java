package io.icontint;

import android.app.Application;
import android.content.Context;
import android.graphics.drawable.Drawable;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * LSPosed (legacy Xposed API) entry point scoped strictly to One UI Home
 * (`com.sec.android.app.launcher`).
 */
public class Hook implements IXposedHookLoadPackage {
    private static final String TARGET_PACKAGE = "com.sec.android.app.launcher";
    private static final String STATE_FILE = ".icontint_cache_state";

    // Icon loaders call each other (e.g. LauncherActivityInfo -> ApplicationPackageManager -> sem*).
    // Only the outermost call (depth == 1) tints, and depth stays > 0 while tinting to block re-entrancy.
    private static final ThreadLocal<int[]> DEPTH = new ThreadLocal<int[]>() {
        @Override
        protected int[] initialValue() {
            return new int[1];
        }
    };

    private static final Set<String> SEEN_METHODS = Collections.synchronizedSet(new HashSet<String>());
    private static volatile boolean sCacheSynced;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if (!TARGET_PACKAGE.equals(lpparam.packageName)) return;

        // 1. Invalidate ONLY One UI Home's icon-cache DBs before HoneySpace opens them
        //    whenever tint settings/color/rev change (never touches workspace/folder layout DBs).
        hookIconCacheSync();

        // 2. Hook all Drawable-returning *Icon* methods (excluding getUserBadge*),
        //    including Samsung sem* methods, on ApplicationPackageManager & LauncherActivityInfo.
        int pmCount = hookIconMethods("android.app.ApplicationPackageManager", lpparam.classLoader);
        int laiCount = hookIconMethods("android.content.pm.LauncherActivityInfo", lpparam.classLoader);
        int total = pmCount + laiCount;

        Config.Snapshot cfg = Config.readForHook();
        XposedBridge.log("IconTint: hooked " + total + " methods "
                + "(ApplicationPackageManager=" + pmCount
                + ", LauncherActivityInfo=" + laiCount + "); "
                + "enabled=" + cfg.enabled
                + " mode=" + Config.colorModeToName(cfg.colorMode)
                + " style=" + Config.styleToName(cfg.style)
                + " alpha=" + cfg.opacityPct + "%"
                + " rim=" + cfg.rimPct + "%"
                + " color=#" + Tint.formatHex(cfg.tint)
                + " bg=#" + Tint.formatHex(cfg.bg));
    }

    private void hookIconCacheSync() {
        XC_MethodHook syncHook = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (sCacheSynced) return;
                if (!(param.thisObject instanceof Application)) return;
                sCacheSynced = true;
                try {
                    final Context ctx = (Context) param.thisObject;
                    onLauncherContextReady(ctx);
                } catch (Throwable t) {
                    XposedBridge.log("IconTint: cache sync error (non-fatal)");
                    XposedBridge.log(t);
                }
            }
        };
        try {
            // Runs in ActivityThread before ContentProviders and Application.onCreate() open any icon DB.
            XposedHelpers.findAndHookMethod(Application.class, "attach", Context.class, syncHook);
        } catch (Throwable ignored) {
            try {
                XposedHelpers.findAndHookMethod(Application.class, "onCreate", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (sCacheSynced) return;
                        sCacheSynced = true;
                        try {
                            onLauncherContextReady((Context) param.thisObject);
                        } catch (Throwable t) {
                            XposedBridge.log("IconTint: cache sync error (non-fatal)");
                            XposedBridge.log(t);
                        }
                    }
                });
            } catch (Throwable t) {
                XposedBridge.log("IconTint: failed to hook Application lifecycle for cache sync");
                XposedBridge.log(t);
            }
        }
    }

    private static void onLauncherContextReady(final Context ctx) {
        Config.attachContext(ctx);
        syncLauncherIconCache(ctx);
        WallpaperColorExtractor.registerLiveListener(ctx, new WallpaperColorExtractor.OnAccentChangedListener() {
            @Override
            public void onWallpaperAccentChanged(int newAccentRgb) {
                try {
                    Config.Snapshot cfg = Config.readForHook();
                    if (!cfg.enabled || !cfg.autoWallpaper) return;
                    XposedBridge.log("IconTint: wallpaper changed -> auto accent #"
                            + Tint.formatHex(newAccentRgb) + ", invalidating icon cache");
                    syncLauncherIconCache(ctx);
                } catch (Throwable t) {
                    XposedBridge.log(t);
                }
            }
        });
    }

    /**
     * Deletes ONLY icon-cache SQLite databases (and icon cache subdirectories) when
     * the tint configuration signature has changed since last launcher start.
     * Workspace layout DBs (launcher.db / honey.db / favorites / grid) are explicitly protected.
     */
    private static void syncLauncherIconCache(Context ctx) {
        if (ctx == null) return;
        Config.Snapshot cfg = Config.readForHook();
        File stateFile = new File(ctx.getCacheDir(), STATE_FILE);
        String previous = readSmallFile(stateFile);
        if (cfg.signature.equals(previous)) {
            return;
        }

        List<String> cleared = new ArrayList<String>();
        String[] dbs = ctx.databaseList();
        if (dbs != null) {
            StringBuilder allDbs = new StringBuilder();
            for (String db : dbs) {
                if (allDbs.length() > 0) allDbs.append(", ");
                allDbs.append(db);
                if (isSafeIconCacheDb(db)) {
                    try {
                        if (ctx.deleteDatabase(db)) {
                            cleared.add("db:" + db);
                        }
                        // Also remove WAL/SHM/journal sidecars if deleteDatabase left them
                        File dbFile = ctx.getDatabasePath(db);
                        deleteQuietly(new File(dbFile.getPath() + "-wal"));
                        deleteQuietly(new File(dbFile.getPath() + "-shm"));
                        deleteQuietly(new File(dbFile.getPath() + "-journal"));
                    } catch (Throwable t) {
                        XposedBridge.log(t);
                    }
                }
            }
            XposedBridge.log("IconTint: launcher DBs present: [" + allDbs + "]");
        }

        // Clean icon-related cache subdirectories only
        File cacheDir = ctx.getCacheDir();
        File[] children = cacheDir != null ? cacheDir.listFiles() : null;
        if (children != null) {
            for (File f : children) {
                String lower = f.getName().toLowerCase(Locale.ROOT);
                if (STATE_FILE.equals(f.getName())) continue;
                if (lower.contains("icon") || lower.contains("live_icon")) {
                    deleteRecursive(f);
                    cleared.add("cache:" + f.getName());
                }
            }
        }

        writeSmallFile(stateFile, cfg.signature);
        XposedBridge.log("IconTint: config changed (" + cfg.signature + "), cleared icon cache: " + cleared);
    }

    /**
     * Strict allowlist/denylist so we ONLY touch icon cache DBs (e.g. app_icons.db, icon.db,
     * icon_cache.db) and NEVER risk wiping home screen layout/folders/widgets.
     */
    static boolean isSafeIconCacheDb(String dbName) {
        if (dbName == null || dbName.isEmpty()) return false;
        String lower = dbName.toLowerCase(Locale.ROOT);
        if (lower.endsWith("-wal") || lower.endsWith("-shm") || lower.endsWith("-journal")) {
            return false; // handled via base DB name
        }
        if (!lower.contains("icon")) return false;
        if (lower.contains("workspace") || lower.contains("favorite")
                || lower.contains("grid") || lower.contains("folder")
                || lower.contains("widget") || lower.contains("setting")) {
            return false;
        }
        return true;
    }

    private int hookIconMethods(String className, ClassLoader cl) {
        int hooked = 0;
        Class<?> clazz;
        try {
            clazz = XposedHelpers.findClass(className, cl);
        } catch (Throwable t) {
            XposedBridge.log("IconTint: class not found: " + className);
            XposedBridge.log(t);
            return 0;
        }

        final String simpleClass = clazz.getSimpleName();
        List<String> hookedNames = new ArrayList<String>();

        for (final Method m : clazz.getDeclaredMethods()) {
            try {
                int mods = m.getModifiers();
                if (Modifier.isAbstract(mods) || m.isBridge() || m.isSynthetic()) continue;
                if (!Drawable.class.isAssignableFrom(m.getReturnType())) continue;

                final String methodName = m.getName();
                if (!methodName.contains("Icon") || methodName.startsWith("getUserBadge")) continue;

                final String label = simpleClass + "." + methodName
                        + "(" + m.getParameterTypes().length + ")";

                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        DEPTH.get()[0]++;
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        int[] depth = DEPTH.get();
                        int cur = depth[0];
                        if (cur <= 0) {
                            depth[0] = 0;
                            return;
                        }
                        if (cur > 1) {
                            depth[0] = cur - 1;
                            return;
                        }
                        // cur == 1: outermost hooked call. Keep depth[0] == 1 while tinting
                        // so any nested Drawable.draw() -> PackageManager call will NOT re-enter.
                        try {
                            if (param.hasThrowable()) return;
                            Object res = param.getResult();
                            if (!(res instanceof Drawable)) return;

                            Config.Snapshot cfg = Config.readForHook();
                            if (!cfg.enabled) return;

                            Drawable src = (Drawable) res;
                            if (IconTinter.isAlreadyTinted(src)) return;

                            // Guard sequential calls like semGetDrawableForIconTray(alreadyTinted, mode):
                            // only allow AdaptiveIconDrawable background fixup when its foreground holds our marker.
                            if (hasTintedDrawableArg(param.args)) {
                                boolean needsBgFix = android.os.Build.VERSION.SDK_INT >= 26
                                        && src instanceof android.graphics.drawable.AdaptiveIconDrawable
                                        && IconTinter.containsTintedMarker(
                                                ((android.graphics.drawable.AdaptiveIconDrawable) src).getForeground());
                                if (!needsBgFix) return;
                            }

                            StringBuilder mode = new StringBuilder();
                            Drawable tinted = IconTinter.tint(src, cfg, IconTinter.DEFAULT_SIZE, mode);
                            if (tinted != null && tinted != src) {
                                param.setResult(tinted);
                                if (SEEN_METHODS.add(label)) {
                                    XposedBridge.log("IconTint: triggered " + label
                                            + " -> " + mode
                                            + " (src=" + src.getClass().getSimpleName() + ")");
                                }
                            }
                        } catch (Throwable t) {
                            // Never crash One UI Home; leave original icon intact.
                            XposedBridge.log("IconTint: fallback to original icon in " + label);
                            XposedBridge.log(t);
                        } finally {
                            depth[0] = 0;
                        }
                    }
                });

                hooked++;
                hookedNames.add(label);
            } catch (Throwable t) {
                XposedBridge.log("IconTint: skip method " + simpleClass + "." + m.getName() + ": " + t);
            }
        }

        XposedBridge.log("IconTint: " + simpleClass + " hooked (" + hooked + "): " + hookedNames);
        return hooked;
    }

    private static boolean hasTintedDrawableArg(Object[] args) {
        if (args == null) return false;
        for (Object arg : args) {
            if (arg instanceof Drawable && IconTinter.containsTintedMarker((Drawable) arg)) {
                return true;
            }
        }
        return false;
    }

    private static String readSmallFile(File f) {
        if (f == null || !f.isFile()) return "";
        FileInputStream in = null;
        try {
            in = new FileInputStream(f);
            byte[] buf = new byte[256];
            int n = in.read(buf);
            return n > 0 ? new String(buf, 0, n, StandardCharsets.UTF_8).trim() : "";
        } catch (Throwable ignored) {
            return "";
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
        }
    }

    private static void writeSmallFile(File f, String text) {
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(f);
            out.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (Throwable ignored) {
        } finally {
            if (out != null) try { out.close(); } catch (Throwable ignored) {}
        }
    }

    private static void deleteQuietly(File f) {
        try {
            if (f != null && f.exists()) f.delete();
        } catch (Throwable ignored) {
        }
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) {
                for (File child : kids) deleteRecursive(child);
            }
        }
        deleteQuietly(f);
    }
}
