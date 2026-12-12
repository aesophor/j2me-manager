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
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.ProgressBar;

import androidx.annotation.Nullable;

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
	private AlertDialog shown;

	public NativeDialogRenderer(Activity activity, HostedDialog dialog, Runnable onShown) {
		this.activity = activity;
		this.dialog = dialog;
		this.onShown = onShown;
	}

	@Override
	public void render(@Nullable HostedDialog.Spec spec, int seq) {
		if (activity.isFinishing() || activity.isDestroyed()) return;
		AlertDialog old = shown;
		shown = null;
		if (spec == null) {
			if (old != null) old.dismiss();
			return;
		}
		// The activity's DeviceDefault theme picks the system's own dialog style
		AlertDialog.Builder b = new AlertDialog.Builder(activity);
		b.setTitle(spec.title());
		b.setIcon(icon(spec));
		String text = spec.message() != null ? spec.message() : spec.status();
		if (text != null) b.setView(content(b, text, spec.busy(), spec.fillMs()));
		// AlertDialog's own order: [neutral] … [negative] [positive]
		int n = spec.buttonCount();
		String cancelId = null;
		int disabled = 0;
		for (int i = 0; i < n; i++) {
			String id = spec.buttonId(i);
			String label = spec.buttonLabel(i);
			DialogInterface.OnClickListener click = (d, w) -> dialog.choose(seq, id);
			if (HostedDialog.DISABLED.equals(spec.buttonKind(i))) disabled = i == n - 1
					? DialogInterface.BUTTON_POSITIVE : i == 0
					? DialogInterface.BUTTON_NEGATIVE : DialogInterface.BUTTON_NEUTRAL;
			if (i == n - 1) {
				b.setPositiveButton(label, click);
			} else if (i == 0) {
				b.setNegativeButton(label, click);
			} else {
				b.setNeutralButton(label, click);
			}
			if (("cancel".equals(id) || "close".equals(id)) && !HostedDialog.DISABLED.equals(spec.buttonKind(i))) {
				cancelId = id;
			}
		}
		// Back and a tap outside do what Cancel (or Done) does; with neither, they do nothing
		String backId = cancelId;
		b.setCancelable(backId != null);
		if (backId != null) b.setOnCancelListener(d -> dialog.choose(seq, backId));
		AlertDialog d = b.create();
		d.setCanceledOnTouchOutside(backId != null);
		d.setOnShowListener(x -> onShown.run());
		if (old != null && d.getWindow() != null) d.getWindow().setWindowAnimations(0);
		d.show();
		if (disabled != 0) d.getButton(disabled).setEnabled(false);
		shown = d;
		if (old != null) {
			// Gone once the new one is drawn: no frame without a dialog (and its dim) between them
			if (old.getWindow() != null) old.getWindow().setWindowAnimations(0);
			activity.getWindow().getDecorView().postDelayed(old::dismiss, 100);
		}
	}

	/** Closes the dialog (the activity is going away). */
	public void release() {
		if (shown != null) shown.dismiss();
		shown = null;
	}

	private Drawable icon(HostedDialog.Spec spec) {
		int size = Math.round(32 * activity.getResources().getDisplayMetrics().density);
		String path = spec.icon();
		if (path != null && new File(path).isFile()) {
			Bitmap bitmap = BitmapFactory.decodeFile(path);
			if (bitmap != null) {
				return new BitmapDrawable(activity.getResources(),
						Bitmap.createScaledBitmap(bitmap, size, size, true));
			}
		}
		if ("error".equals(spec.symbol()) || "warning".equals(spec.symbol())) {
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
