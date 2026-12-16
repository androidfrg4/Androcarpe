package com.androidfrg4.androcarpe;

import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;

public class AppInfo {

    public final String label;
    public final String packageName;
    public final ResolveInfo resolve;
    public final Drawable icon;

    public AppInfo(String label, String packageName, ResolveInfo resolve, Drawable icon) {
        this.label = label;
        this.packageName = packageName;
        this.resolve = resolve;
        this.icon = icon;
    }
}
