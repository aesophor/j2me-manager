package ru.playsoftware.j2meloader.base;

import static ru.playsoftware.j2meloader.util.Constants.PREF_BLACK_BACKGROUND;

import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.View;

import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.preference.PreferenceManager;

import ru.playsoftware.j2meloader.R;

public class BaseActivity extends AppCompatActivity {
	/** Set by {@link FlutterEngines#bindWindow} for activities that show a FlutterView. */
	private boolean forwardIme;

	@Override
	protected void onCreate(@Nullable Bundle savedInstanceState) {
		SharedPreferences sp = PreferenceManager.getDefaultSharedPreferences(getApplicationContext());
		if (sp.getBoolean(PREF_BLACK_BACKGROUND, false)) {
			getTheme().applyStyle(R.style.ThemeOverlay_App_Dark, true);
		}
		super.onCreate(savedInstanceState);
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
			EdgeToEdge.enable(
					this,
					SystemBarStyle.dark(ContextCompat.getColor(this, R.color.primary)),
					SystemBarStyle.dark(Color.BLACK)
			);
			View view = findViewById(android.R.id.content);
			ViewCompat.setOnApplyWindowInsetsListener(view, (v, windowInsets) -> {
				int bars = WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout();
				Insets insets = windowInsets.getInsets(bars);
				// The only owner of the system bar insets: the content view is padded for them here
				v.setPadding(insets.left, insets.top, insets.right, insets.bottom);
				if (!forwardIme) {
					// Native screens lay out inside the padding and need nothing more
					return WindowInsetsCompat.CONSUMED;
				}
				// FlutterView reads the soft keyboard from the insets it gets, so pass that on. The bars
				// and cutout are zeroed (they are already padded, a second inset is the empty band
				// above the title bar); the keyboard is measured from the padded bottom edge.
				Insets ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime());
				return new WindowInsetsCompat.Builder(windowInsets)
						.setInsets(bars, Insets.NONE)
						.setDisplayCutout(null)
						.setInsets(WindowInsetsCompat.Type.ime(),
								Insets.of(0, 0, 0, Math.max(ime.bottom - insets.bottom, 0)))
						.build();
			});
		}
	}

	/** Let the keyboard inset reach a FlutterView in the content view (system bars stay consumed). */
	void forwardImeInsets() {
		if (forwardIme) return;
		forwardIme = true;
		View content = findViewById(android.R.id.content);
		if (content != null) ViewCompat.requestApplyInsets(content);
	}
}
