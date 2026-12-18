package fr.alaska.launcher;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.List;

/** Adaptateur de la grille d'applications. */
public class AppsAdapter extends BaseAdapter {

    private final List<AppInfo> apps;
    private final LayoutInflater inflater;
    private int labelColor = 0xFFF5F7FA;

    public AppsAdapter(Context context, List<AppInfo> apps) {
        this.apps = apps;
        this.inflater = LayoutInflater.from(context);
    }

    /** Couleur des libellés, synchronisée avec le thème. */
    public void setLabelColor(int color) {
        if (labelColor != color) {
            labelColor = color;
            notifyDataSetChanged();
        }
    }

    /** Libellé affiché d'une appli à partir de son paquet. */
    public String labelFor(String packageName) {
        for (AppInfo app : apps) {
            if (app.packageName.equals(packageName)) {
                return app.label;
            }
        }
        return packageName;
    }

    @Override
    public int getCount() {
        return apps.size();
    }

    @Override
    public AppInfo getItem(int position) {
        return apps.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        View view = convertView;
        if (view == null) {
            view = inflater.inflate(R.layout.item_app, parent, false);
        }
        AppInfo app = getItem(position);
        ImageView icon = view.findViewById(R.id.app_icon);
        TextView label = view.findViewById(R.id.app_label);
        icon.setImageDrawable(app.icon);
        label.setText(app.label);
        label.setTextColor(labelColor);
        return view;
    }
}
