package fr.alaska.launcher;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.widget.ScrollView;
import android.widget.TextView;

/** Écran d'erreur : affiche la cause exacte d'un plantage au lieu de fermer l'app. */
public class ErrorActivity extends Activity {

    public static String stack;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        String report = stack == null ? "Erreur inconnue" : stack;
        String info = ClientConfig.APP_NAME + " a rencontré une erreur.\n"
                + "Android " + android.os.Build.VERSION.RELEASE
                + " (API " + android.os.Build.VERSION.SDK_INT + ")\n\n"
                + "Photographiez cet écran et envoyez-le à l'assistant.\n\n"
                + report;

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#0B0D10"));
        TextView text = new TextView(this);
        text.setText(info);
        text.setTextColor(Color.parseColor("#F5F7FA"));
        text.setTextSize(12f);
        text.setTypeface(Typeface.MONOSPACE);
        text.setTextIsSelectable(true);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        text.setPadding(pad, pad, pad, pad);
        scroll.addView(text);
        setContentView(scroll);
    }
}
