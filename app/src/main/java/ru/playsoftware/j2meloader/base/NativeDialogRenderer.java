/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package ru.playsoftware.j2meloader.base;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.ProgressBar;

import androidx.annotation.Nullable;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.LinearProgressIndicator;

import java.io.File;

import ru.playsoftware.j2meloader.R;

/**
 * Draws a {@link HostedDialog} as the platform's own AlertDialog; with a DeviceDefault activity
 * theme it looks like the system's dialogs on every device. Used by the install popup over File Manager.
 * Each new state replaces the dialog: the new one is shown before the old one goes, without
 * an animation, so the change is not seen as a close and reopen.
 */
public final class NativeDialogRenderer implements HostedDialog.Renderer {
	private final Activity activity;
	private final HostedDialog dialog;
	/** Run each time a dialog is on screen. */
	private final Runnable onShown;
	@Nullable
	private Dialog shown;

	public NativeDialogRenderer(Activity activity, HostedDialog dialog, Runnable onShown) {
		this.activity = activity;
		this.dialog = dialog;
		this.onShown = onShown;
	}

	@Override
	public void render(@Nullable HostedDialog.Spec spec, int seq) {
		if (activity.isFinishing() || activity.isDestroyed()) return;
		Dialog old = shown;
		shown = null;
		if (spec == null) {
			if (old != null) old.dismiss();
			return;
		}
		boolean expressive = Build.VERSION.SDK_INT >= 37;
		Dialog d;
		Setter buttons;
		if (expressive) {
			androidx.appcompat.app.AlertDialog a = buildExpressive(spec);
			d = a;
			buttons = a::setButton;
		} else {
			AlertDialog a = buildClassic(spec);
			d = a;
			buttons = a::setButton;
		}
		// AlertDialog's own order: [neutral] … [negative] [positive]
		int n = spec.buttonCount();
		String cancelId = null;
		int disabledId = 0;
		for (int i = 0; i < n; i++) {
			String id = spec.buttonId(i);
			boolean dismissive = "cancel".equals(id) || "close".equals(id);
			// Android 17 outlines Cancel and Done (negative), even when alone ("Preparing app…")
			int which = expressive && dismissive ? DialogInterface.BUTTON_NEGATIVE
					: i == n - 1 ? DialogInterface.BUTTON_POSITIVE
					: i == 0 ? DialogInterface.BUTTON_NEGATIVE : DialogInterface.BUTTON_NEUTRAL;
			buttons.set(which, spec.buttonLabel(i), (x, w) -> dialog.choose(seq, id));
			boolean disabled = HostedDialog.DISABLED.equals(spec.buttonKind(i));
			if (disabled) disabledId = which == DialogInterface.BUTTON_POSITIVE ? android.R.id.button1
					: which == DialogInterface.BUTTON_NEGATIVE ? android.R.id.button2 : android.R.id.button3;
			if (dismissive && !disabled) cancelId = id;
		}
		// Back and a tap outside do what Cancel (or Done) does; with neither, they do nothing
		String backId = cancelId;
		d.setCancelable(backId != null);
		if (backId != null) d.setOnCancelListener(x -> dialog.choose(seq, backId));
		d.setCanceledOnTouchOutside(backId != null);
		d.setOnShowListener(x -> onShown.run());
		if (old != null && d.getWindow() != null) d.getWindow().setWindowAnimations(0);
		d.show();
		if (expressive) spaceExpressive(d);
		if (disabledId != 0) {
			View button = d.findViewById(disabledId);
			if (button != null) button.setEnabled(false);
		}
		shown = d;
		if (old != null) {
			// Gone once the new one is drawn: no frame without a dialog (and its dim) between them
			if (old.getWindow() != null) old.getWindow().setWindowAnimations(0);
			activity.getWindow().getDecorView().postDelayed(old::dismiss, 100);
		}
	}

	/**
	 * Spacing measured on Android 17's installer that Material's dialog lays out differently:
	 * the title 6 dp lower, the buttons 8 dp apart with 4 dp above and 20 dp below them.
	 */
	private void spaceExpressive(Dialog d) {
		float dp = activity.getResources().getDisplayMetrics().density;
		View title = d.findViewById(androidx.appcompat.R.id.title_template);
		if (title != null) {
			title.setPaddingRelative(title.getPaddingStart(), title.getPaddingTop() + Math.round(6 * dp),
					title.getPaddingEnd(), title.getPaddingBottom());
		}
		View negative = d.findViewById(android.R.id.button2);
		if (negative != null && negative.getParent() instanceof ViewGroup bar) {
			bar.setPaddingRelative(bar.getPaddingStart(), Math.round(4 * dp), bar.getPaddingEnd(), Math.round(20 * dp));
			View positive = d.findViewById(android.R.id.button1);
			boolean pair = positive != null && positive.getVisibility() == View.VISIBLE;
			if (pair && negative.getLayoutParams() instanceof ViewGroup.MarginLayoutParams lp) {
				lp.setMarginEnd(Math.round(8 * dp));
				negative.setLayoutParams(lp);
			}
		}
	}

	private interface Setter {
		void set(int which, CharSequence label, DialogInterface.OnClickListener listener);
	}

	/** Android 14–16's installer: the platform's AlertDialog, icon and name as the title. */
	private AlertDialog buildClassic(HostedDialog.Spec spec) {
		// The activity's DeviceDefault theme picks the system's own dialog style
		AlertDialog.Builder b = new AlertDialog.Builder(activity);
		b.setTitle(spec.title());
		b.setIcon(icon(spec.icon(), spec.symbol(), 32));
		String text = spec.message() != null ? spec.message() : spec.status();
		if (text != null) b.setView(content(b, text, spec.busy(), spec.fillMs()));
		return b.create();
	}

	/**
	 * Android 17's installer: a Material 3 dialog in the system's colors, the question or state
	 * as the title, the app's icon and name under it, outlined and filled buttons.
	 */
	private androidx.appcompat.app.AlertDialog buildExpressive(HostedDialog.Spec spec) {
		Context ctx = new ContextThemeWrapper(activity, R.style.InstallPopupM3);
		MaterialAlertDialogBuilder b = new MaterialAlertDialogBuilder(ctx, R.style.InstallPopupM3_Dialog);
		b.setTitle(spec.title());
		b.setView(contentExpressive(b.getContext(), spec));
		return b.create();
	}

	/** Under the title: a message, the app's icon and name, a bar, each when the state has it. */
	private View contentExpressive(Context ctx, HostedDialog.Spec spec) {
		float dp = ctx.getResources().getDisplayMetrics().density;
		LinearLayout box = new LinearLayout(ctx);
		box.setOrientation(LinearLayout.VERTICAL);
		int pad = Math.round(24 * dp);
		// 24 dp under the last row, as the installer's
		box.setPadding(pad, 0, pad, pad);
		String text = spec.message() != null ? spec.message() : spec.status();
		if (text != null) {
			TextView view = new TextView(ctx);
			view.setTextAppearance(attr(ctx, com.google.android.material.R.attr.textAppearanceBodyMedium));
			view.setText(text);
			LinearLayout.LayoutParams lp = wrap();
			lp.topMargin = Math.round(16 * dp);
			box.addView(view, lp);
		}
		if (spec.appLabel() != null) {
			LinearLayout row = new LinearLayout(ctx);
			row.setOrientation(LinearLayout.HORIZONTAL);
			row.setGravity(Gravity.CENTER_VERTICAL);
			ImageView image = new ImageView(ctx);
			image.setImageDrawable(icon(spec.appIcon(), null, 40));
			int size = Math.round(40 * dp);
			row.addView(image, new LinearLayout.LayoutParams(size, size));
			TextView label = new TextView(ctx);
			label.setTextAppearance(attr(ctx, com.google.android.material.R.attr.textAppearanceBodyLarge));
			label.setText(spec.appLabel());
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
			lp.setMarginStart(Math.round(12 * dp));
			row.addView(label, lp);
			LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
					LinearLayout.LayoutParams.MATCH_PARENT, Math.round(64 * dp));
			// 16 dp under the title's text (its line is 2 dp taller than the installer's)
			rp.topMargin = Math.round(14 * dp);
			box.addView(row, rp);
		}
		if (spec.busy()) {
			LinearProgressIndicator bar = new LinearProgressIndicator(ctx);
			bar.setTrackColor(color(ctx, com.google.android.material.R.attr.colorOutlineVariant));
			if (spec.fillMs() > 0) {
				bar.setMax(1000);
				ObjectAnimator fill = ObjectAnimator.ofInt(bar, "progress", 0, 1000).setDuration(spec.fillMs());
				fill.setInterpolator(new LinearInterpolator());
				fill.start();
			} else {
				bar.setIndeterminate(true);
			}
			// Where the installer puts it (measured): under the title, or where the buttons were
			// under the app's name, the dialog keeping its height
			boolean underApp = spec.appLabel() != null;
			LinearLayout.LayoutParams lp = wrap();
			lp.topMargin = Math.round((underApp ? 42.3f : 33.5f) * dp);
			box.addView(bar, lp);
			box.setPadding(pad, 0, pad, Math.round((underApp && spec.buttonCount() == 0 ? 50.3f : 28.2f) * dp));
		}
		return box;
	}

	private static LinearLayout.LayoutParams wrap() {
		return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
				LinearLayout.LayoutParams.WRAP_CONTENT);
	}

	private static int color(Context ctx, int attr) {
		TypedValue v = new TypedValue();
		ctx.getTheme().resolveAttribute(attr, v, true);
		return v.data;
	}

	private static int attr(Context ctx, int attr) {
		TypedValue v = new TypedValue();
		ctx.getTheme().resolveAttribute(attr, v, true);
		return v.resourceId;
	}

	/** Closes the dialog (the activity is going away). */
	public void release() {
		if (shown != null) shown.dismiss();
		shown = null;
	}

	private Drawable icon(@Nullable String path, @Nullable String symbol, int sizeDp) {
		int size = Math.round(sizeDp * activity.getResources().getDisplayMetrics().density);
		if (path != null && new File(path).isFile()) {
			Bitmap bitmap = BitmapFactory.decodeFile(path);
			if (bitmap != null) {
				return new BitmapDrawable(activity.getResources(),
						Bitmap.createScaledBitmap(bitmap, size, size, true));
			}
		}
		if ("error".equals(symbol) || "warning".equals(symbol)) {
			return activity.getDrawable(android.R.drawable.ic_dialog_alert);
		}
		return activity.getDrawable(R.drawable.ic_install_download);
	}

	/**
	 * The body as the package installer lays it out: the text 8 dp under the title, then 24 dp
	 * before the buttons, or a bar under it: filling over [fillMs] ("Staging app…", like the
	 * system's copy progress) or endless ("Installing…").
	 */
	private View content(AlertDialog.Builder b, String text, boolean busy, long fillMs) {
		Context ctx = b.getContext();
		TypedArray a = ctx.obtainStyledAttributes(new int[]{android.R.attr.dialogPreferredPadding});
		int pad = a.getDimensionPixelSize(0, 0);
		a.recycle();
		float dp = ctx.getResources().getDisplayMetrics().density;
		LinearLayout box = new LinearLayout(ctx);
		box.setOrientation(LinearLayout.VERTICAL);
		box.setPadding(pad, Math.round(8 * dp), pad, busy ? 0 : pad);
		TextView view = new TextView(ctx);
		view.setTextAppearance(android.R.style.TextAppearance_Material_Subhead);
		view.setText(text);
		box.addView(view);
		if (busy) {
			ProgressBar bar = new ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal);
			if (fillMs > 0) {
				bar.setIndeterminate(false);
				bar.setMax(1000);
				ObjectAnimator fill = ObjectAnimator.ofInt(bar, "progress", 0, 1000).setDuration(fillMs);
				fill.setInterpolator(new LinearInterpolator());
				fill.start();
			} else {
				bar.setIndeterminate(true);
			}
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
					LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
			lp.topMargin = Math.round(8 * dp);
			box.addView(bar, lp);
		}
		return box;
	}
}
