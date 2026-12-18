package fr.alaska.launcher;

import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;

/** Une application installée : nom, paquet, icône. */
public class AppInfo {

    public final String label;
    public final String packageName;
    public final Drawable icon;

    public AppInfo(String label, String packageName, Drawable icon) {
        this.label = label;
        this.packageName = packageName;
        this.icon = icon;
    }

    /** Fabrique une AppInfo depuis le résultat d'une recherche d'applications. */
    public static AppInfo from(ResolveInfo info, android.content.pm.PackageManager pm) {
        return new AppInfo(
                info.loadLabel(pm).toString(),
                info.activityInfo.packageName,
                info.loadIcon(pm));
    }
}
