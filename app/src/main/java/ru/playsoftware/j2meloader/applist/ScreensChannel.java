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

package ru.playsoftware.j2meloader.applist;

import static ru.playsoftware.j2meloader.util.Constants.ACTION_EDIT_PROFILE;
import static ru.playsoftware.j2meloader.util.Constants.PREF_DEFAULT_PROFILE;

import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.URLSpan;
import android.text.util.Linkify;
import android.util.Log;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.text.HtmlCompat;
import androidx.core.text.util.LinkifyCompat;
import androidx.fragment.app.FragmentActivity;
import androidx.preference.PreferenceManager;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import javax.microedition.util.ContextHolder;

import io.flutter.embedding.engine.FlutterEngine;
import io.flutter.plugin.common.MethodCall;
import io.flutter.plugin.common.MethodChannel;
import io.reactivex.Completable;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.schedulers.Schedulers;
import ru.playsoftware.j2meloader.BuildConfig;
import ru.playsoftware.j2meloader.R;
import ru.playsoftware.j2meloader.config.Config;
import ru.playsoftware.j2meloader.config.ConfigActivity;
import ru.playsoftware.j2meloader.config.Profile;
import ru.playsoftware.j2meloader.settings.BackupManager;

/**
 * Java side of the launcher's Flutter Profiles, Backup, About, Help and Licenses pages
 * (channel "j2me/screens"). Replaces ProfilesActivity, BackupActivity and the info dialogs;
 * profiles stay folders on disk and backups still go through {@link BackupManager}.
 * Must be created in the activity's onCreate (it registers activity result launchers).
 */
public class ScreensChannel implements MethodChannel.MethodCallHandler {
	private static final String TAG = ScreensChannel.class.getSimpleName();
	public static final String CHANNEL = "j2me/screens";

	/** Android strings the pages use, sent by resource name. */
	private static final int[] STRINGS = {
			R.string.profiles, R.string.add_profile_description, R.string.enter_name,
			R.string.enter_new_name, R.string.set_as_default, R.string.edit, R.string.action_context_rename, R.string.action_context_delete,
			R.string.no_data_for_display, R.string.pref_backup, R.string.pref_backup_summary,
			R.string.pref_export_data, R.string.pref_import_data, R.string.backup_export_title,
			R.string.backup_import_title, R.string.backup_export_done, R.string.backup_import_done,
			R.string.backup_import_confirm, R.string.backup_export_failed, R.string.backup_import_failed,
			R.string.error, R.string.error_no_picker, R.string.about, R.string.help, R.string.licenses,
			R.string.more, R.string.app_name,
	};
	/** Link lines of the About page, each "<BR>Label: <a href=...>text</a>". */
	private static final int[] ABOUT_LINKS = {
			R.string.about_github, R.string.about_upstream,
	};

	private final FragmentActivity activity;
	private final SharedPreferences preferences;
	private static final Handler mainHandler = new Handler(Looper.getMainLooper());
	/** Delay between the "import done" message and the restart, so it can be read. */
	private static final long REBIRTH_DELAY_MS = 1500;
	private final ActivityResultLauncher<Intent> editProfileLauncher;
	private final ActivityResultLauncher<String> exportLauncher;
	private final ActivityResultLauncher<String[]> importLauncher;
	private MethodChannel channel;
	/** The instance whose handler is on the shared engine; an old activity's late onDestroy must not remove it. */
	private static ScreensChannel current;
	/** Answered when the SAF picker returns (true = a file was chosen). */
	private MethodChannel.Result pendingPick;
	private Uri pickedUri;
	/*
	 * The export/import runs in process scope: MainActivity can be recreated while it works, and an
	 * import must always reach its restart (the DB and settings were replaced under the app).
	 * Its Dart caller is on the cached engine, so the result is answered whenever it ends.
	 */
	private static boolean running;
	private static MethodChannel.Result pendingRun;
	private static int lastPercent = -1;

	public ScreensChannel(FragmentActivity activity) {
		this.activity = activity;
		preferences = PreferenceManager.getDefaultSharedPreferences(activity);
		// Whatever happened in ConfigActivity (saved, cancelled), the page re-reads the folder
		editProfileLauncher = activity.registerForActivityResult(
				new ActivityResultContracts.StartActivityForResult(),
				r -> invoke("profilesChanged", null));
		exportLauncher = activity.registerForActivityResult(
				new ActivityResultContracts.CreateDocument("application/zip"), this::onPicked);
		importLauncher = activity.registerForActivityResult(
				new ActivityResultContracts.OpenDocument(), this::onPicked);
	}

	public void attach(FlutterEngine engine) {
		channel = new MethodChannel(engine.getDartExecutor().getBinaryMessenger(), CHANNEL);
		channel.setMethodCallHandler(this);
		current = this;
	}

	public void detach() {
		// Dart may be waiting on the picker; this activity can no longer answer it. A running
		// backup is not stopped: it answers its caller itself.
		answerPick(false);
		if (channel != null) {
			if (current == this) {
				channel.setMethodCallHandler(null);
				current = null;
			}
			channel = null;
		}
	}

	private void invoke(String method, Object args) {
		if (channel != null) channel.invokeMethod(method, args);
	}

	/** To whichever instance is attached now. */
	private static void invokeCurrent(String method, Object args) {
		if (current != null) current.invoke(method, args);
	}

	@Override
	public void onMethodCall(@NonNull MethodCall call, @NonNull MethodChannel.Result result) {
		switch (call.method) {
			case "strings" -> result.success(strings());
			case "profiles" -> result.success(profiles());
			case "profileAdd" -> {
				String name = call.argument("name");
				String error = checkName(name, null);
				if (error == null) editProfile(cleanName(name));
				result.success(error);
			}
			case "profileRename" -> result.success(renameProfile(call.argument("name"), call.argument("newName")));
			case "profileDelete" -> {
				String name = call.argument("name");
				if (isProfileName(name)) {
					new Profile(name).delete();
					if (name.equals(preferences.getString(PREF_DEFAULT_PROFILE, null))) {
						preferences.edit().remove(PREF_DEFAULT_PROFILE).apply();
					}
				}
				result.success(null);
			}
			case "profileSetDefault" -> {
				String name = call.argument("name");
				boolean isDefault = Boolean.TRUE.equals(call.argument("default"));
				if (isDefault && isProfileName(name)) {
					preferences.edit().putString(PREF_DEFAULT_PROFILE, name).apply();
				} else if (!isDefault && Objects.equals(name, preferences.getString(PREF_DEFAULT_PROFILE, null))) {
					preferences.edit().remove(PREF_DEFAULT_PROFILE).apply();
				}
				result.success(null);
			}
			case "profileEdit" -> {
				String name = call.argument("name");
				if (isProfileName(name)) editProfile(name);
				result.success(null);
			}
			case "backupPick" -> pick("import".equals(call.argument("op")), result);
			case "backupRun" -> run("import".equals(call.argument("op")), result);
			case "about" -> result.success(about());
			case "help" -> result.success(htmlRuns(activity.getString(R.string.help_message)));
			case "licenses" -> result.success(htmlRuns(ContextHolder.getAssetAsString("licenses.html")));
			case "openUrl" -> result.success(openUrl(call.argument("url")));
			case "share" -> result.success(share(call.argument("text")));
			default -> result.notImplemented();
		}
	}

	private Map<String, String> strings() {
		Map<String, String> strings = new HashMap<>();
		for (int resId : STRINGS) {
			strings.put(activity.getResources().getResourceEntryName(resId), activity.getString(resId));
		}
		strings.put("ok", activity.getString(android.R.string.ok));
		strings.put("cancel", activity.getString(android.R.string.cancel));
		return strings;
	}

	// region Profiles

	private List<Map<String, Object>> profiles() {
		List<Profile> list = new ArrayList<>();
		File[] dirs = new File(Config.getProfilesDir()).listFiles();
		if (dirs != null) {
			for (File dir : dirs) list.add(new Profile(dir.getName()));
		}
		Collections.sort(list);
		String def = preferences.getString(PREF_DEFAULT_PROFILE, null);
		List<Map<String, Object>> out = new ArrayList<>(list.size());
		for (Profile p : list) {
			boolean isDefault = p.getName().equals(def);
			Map<String, Object> m = new HashMap<>();
			m.put("name", p.getName());
			m.put("label", isDefault ? activity.getString(R.string.default_label, p.getName()) : p.getName());
			m.put("default", isDefault);
			// A folder without a config (e.g. an interrupted save) can only be renamed or deleted
			m.put("editable", p.getConfig().exists() || p.hasOldConfig());
			out.add(m);
		}
		return out;
	}

	private static String cleanName(String name) {
		return name == null ? "" : name.trim().replaceAll("[/\\\\:*?\"<>|]", "");
	}

	private static boolean isProfileName(String name) {
		return name != null && !name.isEmpty() && name.equals(cleanName(name))
				&& new File(Config.getProfilesDir(), name).exists();
	}

	/** Same checks as the old EditNameDialog; null when [name] can be used. */
	private String checkName(String name, String oldName) {
		String clean = cleanName(name);
		if (clean.isEmpty()) {
			return activity.getString(R.string.error_name);
		}
		if (clean.equals(oldName)) {
			return null;
		}
		if (new File(Config.getProfilesDir(), clean + Config.MIDLET_CONFIG_FILE).exists()
				|| (oldName != null && new File(Config.getProfilesDir(), clean).exists())) {
			return activity.getString(R.string.not_saved_exists);
		}
		return null;
	}

	private String renameProfile(String oldName, String newName) {
		if (!isProfileName(oldName)) return activity.getString(R.string.error);
		String error = checkName(newName, oldName);
		String clean = cleanName(newName);
		if (error != null || clean.equals(oldName)) return error;
		if (!new Profile(oldName).renameTo(clean)) return activity.getString(R.string.error);
		if (oldName.equals(preferences.getString(PREF_DEFAULT_PROFILE, null))) {
			preferences.edit().putString(PREF_DEFAULT_PROFILE, clean).apply();
		}
		return null;
	}

	private void editProfile(String name) {
		Intent intent = new Intent(ACTION_EDIT_PROFILE, Uri.parse(name),
				activity.getApplicationContext(), ConfigActivity.class);
		editProfileLauncher.launch(intent);
	}

	// endregion

	// region Backup

	private void pick(boolean isImport, MethodChannel.Result result) {
		answerPick(false);
		pendingPick = result;
		pickedUri = null;
		try {
			if (isImport) {
				importLauncher.launch(new String[]{
						"application/zip",
						"application/x-zip-compressed",
						"application/octet-stream"
				});
			} else {
				exportLauncher.launch("J2ME-backup-"
						+ new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date()) + ".zip");
			}
		} catch (ActivityNotFoundException e) {
			Log.e(TAG, "Can't open file picker", e);
			FlutterBridge.toast(activity.getString(R.string.error_no_picker));
			answerPick(false);
		}
	}

	private void onPicked(Uri uri) {
		pickedUri = uri;
		answerPick(uri != null);
	}

	private void answerPick(boolean picked) {
		if (pendingPick != null) {
			MethodChannel.Result r = pendingPick;
			pendingPick = null;
			r.success(picked);
		}
	}

	/** Runs the export/import on the file picked last; answers true/false when it ends. */
	private void run(boolean isImport, MethodChannel.Result result) {
		Uri uri = pickedUri;
		pickedUri = null;
		if (uri == null || running) {
			result.success(false);
			return;
		}
		running = true;
		pendingRun = result;
		lastPercent = -1;
		Context context = activity.getApplicationContext();
		BackupManager.ProgressListener listener = percent -> mainHandler.post(() -> {
			if (percent != lastPercent) {
				lastPercent = percent;
				invokeCurrent("backupProgress", percent);
			}
		});
		// Never disposed, see [running]
		//noinspection ResultOfMethodCallIgnored
		Completable.fromAction(() -> {
					if (isImport) {
						BackupManager.importFromZip(context, uri, listener);
					} else {
						BackupManager.exportToZip(context, uri, listener);
					}
				})
				.subscribeOn(Schedulers.io())
				.observeOn(AndroidSchedulers.mainThread())
				.subscribe(() -> {
					running = false;
					if (isImport) {
						// Imported files replace the DB and settings under the running app: restart it.
						// The message is shown by Java, the backup page may be gone by now.
						answerRun(null);
						FlutterBridge.toast(context.getString(R.string.backup_import_done));
						mainHandler.postDelayed(() -> triggerRebirth(context), REBIRTH_DELAY_MS);
					} else {
						answerRun(true);
					}
				}, throwable -> {
					Log.e(TAG, "Backup operation failed", throwable);
					running = false;
					answerRun(false);
				});
	}

	private static void answerRun(Boolean ok) {
		if (pendingRun != null) {
			MethodChannel.Result r = pendingRun;
			pendingRun = null;
			r.success(ok);
		}
	}

	private static void triggerRebirth(Context context) {
		Intent intent = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
		if (intent != null) {
			ComponentName componentName = intent.getComponent();
			// Has FLAG_ACTIVITY_NEW_TASK, so the application context can start it
			Intent mainIntent = Intent.makeRestartActivityTask(componentName);
			// Required for API 34 and later (safer intents)
			mainIntent.setPackage(context.getPackageName());
			context.startActivity(mainIntent);
		}
		Runtime.getRuntime().exit(0);
	}

	// endregion

	// region About, Help, Licenses

	private Map<String, Object> about() {
		Map<String, Object> r = new HashMap<>();
		r.put("version", "v" + BuildConfig.VERSION_NAME);
		r.put("icon", appIcon());
		// The translations end with a <BR>: no empty line at the bottom of the card
		r.put("description", htmlRuns(activity.getString(R.string.about_message).replaceAll("(?i)(<br>\\s*)+$", "")));
		List<Map<String, String>> links = new ArrayList<>();
		for (int resId : ABOUT_LINKS) {
			Spanned sp = HtmlCompat.fromHtml(activity.getString(resId), HtmlCompat.FROM_HTML_MODE_LEGACY);
			URLSpan[] urls = sp.getSpans(0, sp.length(), URLSpan.class);
			if (urls.length == 0) continue;
			String text = sp.toString().trim();
			int colon = text.indexOf(": ");
			Map<String, String> link = new HashMap<>();
			link.put("label", colon > 0 ? text.substring(0, colon) : text);
			link.put("text", colon > 0 ? text.substring(colon + 2) : urls[0].getURL());
			link.put("url", urls[0].getURL());
			links.add(link);
		}
		r.put("links", links);
		r.put("copyright", HtmlCompat.fromHtml(activity.getString(R.string.about_copyright),
				HtmlCompat.FROM_HTML_MODE_LEGACY).toString().trim());
		return r;
	}

	private byte[] appIcon() {
		Drawable d = ContextCompat.getDrawable(activity, R.mipmap.ic_launcher);
		if (d == null) return null;
		int size = 192;
		Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
		d.setBounds(0, 0, size, size);
		d.draw(new Canvas(bitmap));
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
		bitmap.recycle();
		return out.toByteArray();
	}

	/**
	 * The simple HTML of the help/about strings and licenses.html as styled runs
	 * ({t: text, b: bold, i: italic, u: link or null, s: size factor}) for a Flutter Text.rich.
	 */
	private static List<Map<String, Object>> htmlRuns(String html) {
		List<Map<String, Object>> runs = new ArrayList<>();
		if (html == null) return runs;
		SpannableStringBuilder s = new SpannableStringBuilder(
				HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_LEGACY));
		while (s.length() > 0 && Character.isWhitespace(s.charAt(s.length() - 1))) s.delete(s.length() - 1, s.length());
		while (s.length() > 0 && Character.isWhitespace(s.charAt(0))) s.delete(0, 1);
		// Plain URLs become links too (the old About dialog ran Linkify); it would drop <a> links, so only without them
		if (s.getSpans(0, s.length(), URLSpan.class).length == 0) {
			LinkifyCompat.addLinks(s, Linkify.WEB_URLS);
		}
		int len = s.length();
		Map<String, Object> last = null;
		for (int i = 0, next; i < len; i = next) {
			next = s.nextSpanTransition(i, len, Object.class);
			boolean bold = false, italic = false;
			String url = null;
			double scale = 1;
			for (Object span : s.getSpans(i, next, Object.class)) {
				if (span instanceof StyleSpan st) {
					bold |= (st.getStyle() & Typeface.BOLD) != 0;
					italic |= (st.getStyle() & Typeface.ITALIC) != 0;
				} else if (span instanceof URLSpan u) {
					url = u.getURL();
				} else if (span instanceof RelativeSizeSpan r) {
					scale *= r.getSizeChange();
				}
			}
			String text = s.subSequence(i, next).toString();
			if (last != null && last.get("b").equals(bold) && last.get("i").equals(italic)
					&& Objects.equals(last.get("u"), url) && last.get("s").equals(scale)) {
				last.put("t", last.get("t") + text);
				continue;
			}
			last = new HashMap<>();
			last.put("t", text);
			last.put("b", bold);
			last.put("i", italic);
			last.put("u", url);
			last.put("s", scale);
			runs.add(last);
		}
		return runs;
	}

	private boolean share(String text) {
		if (text == null) return false;
		Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
				.putExtra(Intent.EXTRA_TEXT, text);
		try {
			activity.startActivity(Intent.createChooser(send, null));
			return true;
		} catch (ActivityNotFoundException e) {
			Log.w(TAG, "No app to share with", e);
			return false;
		}
	}

	private boolean openUrl(String url) {
		if (url == null) return false;
		try {
			activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
			return true;
		} catch (ActivityNotFoundException e) {
			Log.w(TAG, "No app for " + url, e);
			return false;
		}
	}

	// endregion
}
