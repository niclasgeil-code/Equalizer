package de.mein.equalizer;
import android.app.Activity;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.FrameLayout;
/** Nur fuer den Probelauf: zeigt das Widget so, wie der Startbildschirm es zeichnet. */
public class TestActivity extends Activity {
    @Override protected void onResume() {
        super.onResume();
        FrameLayout f = new FrameLayout(this);
        f.setBackgroundColor(0xFF7A8FA0);
        float d = getResources().getDisplayMetrics().density;
        f.addView(EqWidget.view(this).apply(this, f), new FrameLayout.LayoutParams((int) (200 * d), (int) (120 * d)));
        f.setPadding((int) (40 * d), (int) (100 * d), 0, 0);
        setContentView(f, new ViewGroup.LayoutParams(-1, -1));
    }
}
