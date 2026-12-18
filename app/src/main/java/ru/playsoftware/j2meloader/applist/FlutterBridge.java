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

import static ru.playsoftware.j2meloader.util.Constants.KEY_MIDLET_NAME;
import static ru.playsoftware.j2meloader.util.Constants.PREF_APPS_VIEW;
import static ru.playsoftware.j2meloader.util.Constants.PREF_APP_SORT;
import static ru.playsoftware.j2meloader.util.Constants.PREF_EMULATOR_DIR;
import static ru.playsoftware.j2meloader.util.Constants.PREF_LAST_PATH;

import android.app.ActivityManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.sqlite.SQLiteDiskIOException;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Environment;
import android.annotation.SuppressLint;
import android.content.res.XmlResourceParser;
import android.os.Build;
import android.provider.DocumentsContract;
import android.util.Log;

import androidx.activity.result.ActivityResultLauncher;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;
import androidx.core.content.pm.ShortcutInfoCompat;
import androidx.core.content.pm.ShortcutManagerCompat;
import androidx.core.graphics.drawable.IconCompat;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.ViewModelProvider;
import androidx.preference.PreferenceManager;

import org.xmlpull.v1.XmlPullParser;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.flutter.embedding.engine.FlutterEngine;
import io.flutter.plugin.common.MethodCall;
import io.flutter.plugin.common.MethodChannel;
import ru.playsoftware.j2meloader.BuildConfig;
import ru.playsoftware.j2meloader.R;
import ru.playsoftware.j2meloader.appsdb.AppRepository;
import ru.playsoftware.j2meloader.base.HostedDialog;
import ru.playsoftware.j2meloader.config.Config;
import ru.playsoftware.j2meloader.config.ConfigActivity;
import ru.playsoftware.j2meloader.util.Constants;
import ru.playsoftware.j2meloader.util.PickDirResultContract;
import ru.playsoftware.j2meloader.util.AppUtils;
import ru.playsoftware.j2meloader.util.FileUtils;
import ru.playsoftware.j2meloader.util.LogUtils;
import ru.woesss.j2me.installer.InstallerChannel;

/**
 * Serves the Flutter launcher UI (flutter_ui/) on the "j2me/bridge" channel. Replaces
 * the old app list fragment: the app list still comes from {@link AppRepository}, Flutter only draws it.
 * Must be created in the activity's onCreate (it registers an activity result launcher).
 */
public class FlutterBridge implements MethodChannel.MethodCallHandler {
	private static final String TAG = FlutterBridge.class.getSimpleName();
	public static final String CHANNEL = "j2me/bridge";
	/** PREF_APPS_VIEW values (kept from the old app list so saved choices still read right). */
	private static final int LAYOUT_TYPE_LIST = 0;
	private static final int LAYOUT_TYPE_GRID = 1;

	/** Settings screen switches/lists, with their defaults (were res/xml/preferences.xml). */
	private static final Map<String, Object> SETTINGS_DEFAULTS = Map.of(
			Constants.PREF_THEME, "light",
			Constants.PREF_BLACK_BACKGROUND, false,
			Constants.PREF_TOOLBAR, false,
			Constants.PREF_STATUSBAR, false,
			Constants.PREF_ADD_CUTOUT_AREA, false,
			Constants.PREF_KEEP_SCREEN, false,
			Constants.PREF_SCREENSHOT_SWITCH, false,
			Constants.PREF_VIBRATION, true,
			"micro3d_using_message", false);
	private static final java.util.Set<String> SETTINGS_KEYS = new java.util.HashSet<>(Arrays.asList(
			Constants.PREF_THEME, Constants.PREF_BLACK_BACKGROUND, Constants.PREF_TOOLBAR,
			Constants.PREF_STATUSBAR, Constants.PREF_ADD_CUTOUT_AREA, Constants.PREF_KEEP_SCREEN,
			Constants.PREF_SCREENSHOT_SWITCH, Constants.PREF_VIBRATION, "micro3d_using_message",
			PREF_EMULATOR_DIR));

	/** Android strings the Flutter screens use, sent by resource name. */
	private static final int[] STRINGS = {
			R.string.app_name, R.string.applist_title, R.string.drawer_section_library, R.string.drawer_section_runtime,
			R.string.action_context_shortcut, R.string.action_context_rename, R.string.action_settings,
			R.string.action_reinstall, R.string.action_context_delete, R.string.search,
			R.string.pref_app_sort_title, R.string.about, R.string.profiles, R.string.help,
			R.string.save_log, R.string.exit, R.string.message_delete, R.string.no_data_for_display,
			R.string.log_saved, R.string.error, R.string.install,
			R.string.pref_theme_title, R.string.pref_language, R.string.pref_black_background_title,
			R.string.pref_black_background_summary, R.string.pref_enable_actionbar_title,
			R.string.pref_enable_actionbar_summary, R.string.pref_enable_statusbar_title,
			R.string.pref_add_cutout_area_title, R.string.pref_wakelock_title, R.string.pref_screenshot_title,
			R.string.pref_screenshot_summary, R.string.pref_vibration_title, R.string.pref_emulator_dir,
			R.string.pref_backup, R.string.pref_backup_summary, R.string.pref_category_experimental,
			R.string.pref_mascot_title, R.string.pref_mascot_summary, R.string.pref_theme_system,
	};

	private final FragmentActivity activity;
	private final SharedPreferences preferences;
	private final AppRepository appRepository;
	private final ActivityResultLauncher<String> openFileLauncher;
	private final ActivityResultLauncher<String> openDirLauncher;
	/** MainActivity's work dir dialog channel, shared: both are about the same folder. */
	private final HostedDialog dirDialog;
	private final Map<Integer, AppItem> appsById = new HashMap<>();
	private MethodChannel channel;
	/** The bridge whose handler is on the shared engine; an old activity's late onDestroy must not remove it. */
	private static FlutterBridge current;
	private final SharedPreferences.OnSharedPreferenceChangeListener prefsListener = (sp, key) -> {
		if (this.channel != null && key != null && SETTINGS_KEYS.contains(key)) {
			this.channel.invokeMethod("settings", settings());
		}
	};
	private List<Map<String, Object>> lastApps;
	private Uri pendingInstallUri;
	/** Toasts sent before Dart asked for "init" (its handler may not exist yet), shown after it. */
	private final List<String> pendingToasts = new ArrayList<>();
	private boolean dartReady;
	private boolean pendingOpenSettings;

	public FlutterBridge(FragmentActivity activity, Uri installUri, HostedDialog dirDialog) {
		this.activity = activity;
		this.pendingInstallUri = installUri;
		this.dirDialog = dirDialog;
		preferences = PreferenceManager.getDefaultSharedPreferences(activity);
		appRepository = new ViewModelProvider(activity).get(AppListModel.class).getAppRepository();
		openFileLauncher = activity.registerForActivityResult(FileUtils.getFilePicker(), this::onPickFileResult);
		openDirLauncher = activity.registerForActivityResult(new PickDirResultContract(), this::onPickDirResult);
		appRepository.observeErrors(activity, this::alertDbError);
		appRepository.observeApps(activity, this::onDbUpdated);
	}

	public void attach(FlutterEngine engine) {
		channel = new MethodChannel(engine.getDartExecutor().getBinaryMessenger(), CHANNEL);
		channel.setMethodCallHandler(this);
		current = this;
		preferences.registerOnSharedPreferenceChangeListener(prefsListener);
		// A cached engine outlives the activity (and a language change recreates it):
		// have the Dart side fetch everything again
		channel.invokeMethod("reload", null);
	}

	public void detach() {
		preferences.unregisterOnSharedPreferenceChangeListener(prefsListener);
		if (channel != null) {
			if (current == this) {
				channel.setMethodCallHandler(null);
				current = null;
			}
			channel = null;
		}
	}

	/**
	 * A short message at the bottom of the launcher (a SnackBar, the Flutter side of a Toast).
	 * Dropped when no launcher is attached.
	 */
	public static void toast(CharSequence text) {
		FlutterBridge b = current;
		if (b == null || b.channel == null || text == null) return;
		if (b.dartReady) {
			b.channel.invokeMethod("toast", text.toString());
		} else {
			b.pendingToasts.add(text.toString());
		}
	}

	/** Shows the Settings page (the system's "App settings" entry starts MainActivity for it). */
	public void openSettingsPage() {
		if (dartReady && channel != null) {
			channel.invokeMethod("openSettings", null);
		} else {
			pendingOpenSettings = true;
		}
	}

	private void onDbUpdated(List<AppItem> items) {
		appsById.clear();
		List<Map<String, Object>> list = new ArrayList<>(items.size());
		for (AppItem item : items) {
			appsById.put(item.getId(), item);
			Map<String, Object> m = new HashMap<>();
			m.put("id", item.getId());
			m.put("title", item.getTitle());
			m.put("author", item.getAuthor());
			m.put("version", item.getVersion());
			String icon = item.getImagePathExt();
			m.put("icon", icon != null && new File(icon).isFile() ? icon : null);
			m.put("canReinstall", new File(item.getPathExt() + Config.MIDLET_RES_FILE).exists());
			list.add(m);
		}
		lastApps = list;
		if (channel != null) {
			channel.invokeMethod("apps", list);
			channel.invokeMethod("sort", preferences.getInt(PREF_APP_SORT, 0));
		}
		if (pendingInstallUri != null) {
			InstallerChannel.get(activity).install(List.of(pendingInstallUri));
			pendingInstallUri = null;
		}
	}

	@Override
	public void onMethodCall(@NonNull MethodCall call, @NonNull MethodChannel.Result result) {
		Integer id = call.argument("id") instanceof Integer ? call.argument("id") : null;
		AppItem item = id == null ? null : appsById.get(id);
		switch (call.method) {
			case "init" -> {
				result.success(init());
				dartReady = true;
				for (String text : pendingToasts) channel.invokeMethod("toast", text);
				pendingToasts.clear();
				if (pendingOpenSettings) {
					pendingOpenSettings = false;
					channel.invokeMethod("openSettings", null);
				}
			}
			case "launch" -> {
				if (item != null) Config.startApp(activity, item.getTitle(), item.getPathExt(), false);
				result.success(null);
			}
			case "settings" -> {
				if (item != null) Config.startApp(activity, item.getTitle(), item.getPathExt(), true);
				result.success(null);
			}
			case "rename" -> {
				String title = call.argument("title");
				if (item != null && title != null && !title.trim().isEmpty()) {
					item.setTitle(title.trim());
					appRepository.update(item);
				}
				result.success(null);
			}
			case "delete" -> {
				if (item != null) {
					AppUtils.deleteApp(item);
					appRepository.delete(item);
				}
				result.success(null);
			}
			case "reinstall" -> {
				if (item != null) {
					InstallerChannel.get(activity).reinstall(item.getId());
				}
				result.success(null);
			}
			case "shortcut" -> {
				if (item != null) requestAddShortcut(item);
				result.success(null);
			}
			case "install" -> {
				pickFiles();
				result.success(null);
			}
			case "setSort" -> {
				Integer index = call.argument("index");
				if (index != null) setSort(index);
				result.success(null);
			}
			case "setGrid" -> {
				boolean grid = Boolean.TRUE.equals(call.argument("grid"));
				preferences.edit().putInt(PREF_APPS_VIEW,
						grid ? LAYOUT_TYPE_GRID : LAYOUT_TYPE_LIST).apply();
				result.success(null);
			}
			case "open" -> {
				open(call.argument("screen"));
				result.success(null);
			}
			case "saveLog" -> {
				try {
					LogUtils.writeLog();
					result.success(true);
				} catch (IOException e) {
					Log.e(TAG, "saveLog", e);
					result.success(false);
				}
			}
			case "getSettings" -> result.success(settings());
			case "setPref" -> {
				String key = call.argument("key");
				Object value = call.argument("value");
				if (key != null && SETTINGS_DEFAULTS.containsKey(key)) {
					SharedPreferences.Editor editor = preferences.edit();
					if (value instanceof Boolean b) editor.putBoolean(key, b);
					else if (value instanceof String str) editor.putString(key, str);
					editor.apply();
				}
				result.success(null);
			}
			case "setLanguage" -> {
				String tag = call.argument("tag");
				result.success(null);
				// Recreates the activities; attach() then makes Dart reload its strings
				AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag == null ? "" : tag));
			}
			case "pickEmulatorDir" -> {
				pickEmulatorDir();
				result.success(null);
			}
			case "exit" -> {
				activity.finish();
				result.success(null);
			}
			default -> result.notImplemented();
		}
	}

	private Map<String, Object> init() {
		Map<String, String> strings = new HashMap<>();
		for (int resId : STRINGS) {
			strings.put(activity.getResources().getResourceEntryName(resId), activity.getString(resId));
		}
		String install = strings.get("install");
		if (install != null && !install.isEmpty()) {
			strings.put("install", install.substring(0, 1).toUpperCase(Locale.getDefault()) + install.substring(1));
		}
		strings.put("ok", activity.getString(android.R.string.ok));
		strings.put("cancel", activity.getString(android.R.string.cancel));

		Map<String, Object> r = new HashMap<>();
		r.put("strings", strings);
		r.put("sortEntries", Arrays.asList(activity.getResources().getStringArray(R.array.pref_app_sort_entries)));
		r.put("sort", preferences.getInt(PREF_APP_SORT, 0));
		r.put("grid", preferences.getInt(PREF_APPS_VIEW, LAYOUT_TYPE_GRID) == LAYOUT_TYPE_GRID);
		r.put("shortcutSupported", ShortcutManagerCompat.isRequestPinShortcutSupported(activity));
		r.put("version", BuildConfig.VERSION_NAME);
		r.put("apps", lastApps);
		r.put("settings", settings());
		return r;
	}

	private Map<String, Object> settings() {
		Map<String, Object> values = new HashMap<>();
		for (Map.Entry<String, Object> e : SETTINGS_DEFAULTS.entrySet()) {
			Object def = e.getValue();
			values.put(e.getKey(), def instanceof Boolean b
					? preferences.getBoolean(e.getKey(), b)
					: preferences.getString(e.getKey(), (String) def));
		}
		Map<String, Object> r = new HashMap<>();
		r.put("values", values);
		r.put("themeEntries", Arrays.asList(activity.getResources().getStringArray(R.array.pref_theme_entries)));
		r.put("themeValues", Arrays.asList(activity.getResources().getStringArray(R.array.pref_theme_values)));
		List<String> tags = languageTags();
		List<String> names = new ArrayList<>(tags.size());
		names.add(activity.getString(R.string.pref_theme_system));
		for (int i = 1; i < tags.size(); i++) {
			Locale locale = Locale.forLanguageTag(tags.get(i));
			names.add(locale.getDisplayName(locale));
		}
		LocaleListCompat locales = AppCompatDelegate.getApplicationLocales();
		Locale current = locales.isEmpty() ? null : locales.get(0);
		r.put("languageTags", tags);
		r.put("languageNames", names);
		r.put("language", current == null ? "" : current.toLanguageTag());
		r.put("emulatorDir", Config.getEmulatorDir());
		r.put("showCutout", Build.VERSION.SDK_INT >= Build.VERSION_CODES.P);
		return r;
	}

	/** "" (system) followed by the app's translations, from the generated locale config. */
	private List<String> languageTags() {
		List<String> tags = new ArrayList<>();
		tags.add("");
		@SuppressLint("DiscouragedApi")
		int id = activity.getResources().getIdentifier("_generated_res_locale_config", "xml", activity.getPackageName());
		if (id == 0) return tags;
		try (XmlResourceParser parser = activity.getResources().getXml(id)) {
			for (int type = parser.next(); type != XmlPullParser.END_DOCUMENT; type = parser.next()) {
				if (type != XmlPullParser.START_TAG || !"locale".equals(parser.getName())) continue;
				String name = parser.getAttributeValue("http://schemas.android.com/apk/res/android", "name");
				if (name == null) {
					for (int i = 0; i < parser.getAttributeCount(); i++) {
						if ("name".equals(parser.getAttributeName(i))) name = parser.getAttributeValue(i);
					}
				}
				if (name != null) tags.add(name);
			}
		} catch (Exception e) {
			Log.e(TAG, "languageTags", e);
		}
		return tags;
	}

	/** Same as the old Settings screen: a folder picker on legacy storage, else the files app. */
	private void pickEmulatorDir() {
		if (FileUtils.isExternalStorageLegacy()) {
			openDirLauncher.launch(null);
			return;
		}
		String authority = activity.getPackageName() + ".documentProvider";
		String root = new File(Config.getEmulatorDir()).getAbsolutePath();
		for (String action : new String[]{Intent.ACTION_VIEW, "android.provider.action.BROWSE"}) {
			Intent intent = new Intent(action);
			intent.addCategory(Intent.CATEGORY_DEFAULT);
			intent.setData(DocumentsContract.buildRootUri(authority, root));
			intent.addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
					| Intent.FLAG_GRANT_PREFIX_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
			try {
				activity.startActivity(intent);
				return;
			} catch (ActivityNotFoundException ignored) {
			}
		}
		for (String pkg : new String[]{"com.google.android.documentsui", "com.android.documentsui"}) {
			Intent intent = new Intent(Intent.ACTION_MAIN);
			intent.setClassName(pkg, "com.android.documentsui.files.FilesActivity");
			intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
			try {
				activity.startActivity(intent);
				return;
			} catch (ActivityNotFoundException ignored) {
			}
		}
	}

	private void onPickDirResult(Uri uri) {
		if (uri == null) return;
		File file = new File(uri.getPath());
		String path = file.getAbsolutePath();
		if (!FileUtils.initWorkDir(file)) {
			String choose = activity.getString(R.string.choose);
			if (!choose.isEmpty()) {
				choose = choose.substring(0, 1).toUpperCase(Locale.getDefault()) + choose.substring(1);
			}
			dirDialog.show(new HostedDialog.Spec().symbol("error")
					.title(activity.getString(R.string.error))
					.message(activity.getString(R.string.create_apps_dir_failed, path))
					.button("cancel", activity.getString(android.R.string.cancel), HostedDialog.TEXT, () -> {})
					.button("choose", choose, HostedDialog.PRIMARY, () -> openDirLauncher.launch(null)));
			return;
		}
		preferences.edit().putString(PREF_EMULATOR_DIR, path).apply();
	}

	private void open(String screen) {
		if (screen == null) return;
		switch (screen) {
			// Profiles, Backup, Help and About are Flutter pages now (ScreensChannel)
		}
	}

	private void setSort(int sortVariant) {
		// Picking the current order again flips its direction (same as the old sort dialog)
		if ((preferences.getInt(PREF_APP_SORT, 0) & 0x7FFFFFFF) == sortVariant) {
			sortVariant = preferences.getInt(PREF_APP_SORT, 0) ^ 0x80000000;
		}
		preferences.edit().putInt(PREF_APP_SORT, sortVariant).apply();
	}

	private void pickFiles() {
		String path = preferences.getString(PREF_LAST_PATH, null);
		if (path == null) {
			File dir = Environment.getExternalStorageDirectory();
			if (dir.canRead()) {
				path = dir.getAbsolutePath();
			}
		}
		try {
			openFileLauncher.launch(path);
		} catch (ActivityNotFoundException e) {
			toast(activity.getString(R.string.error_no_picker));
		}
	}

	private void onPickFileResult(List<Uri> uris) {
		if (uris == null || uris.isEmpty()) {
			return;
		}
		preferences.edit().putString(PREF_LAST_PATH, uris.get(0).getPath()).apply();
		InstallerChannel.get(activity).install(uris);
	}

	private void alertDbError(Throwable throwable) {
		if (throwable instanceof SQLiteDiskIOException) {
			toast(activity.getString(R.string.error_disk_io));
		} else {
			toast(activity.getString(R.string.error) + ": " + throwable.getMessage());
		}
	}

	private void requestAddShortcut(AppItem appItem) {
		Bitmap bitmap = AppUtils.getIconBitmap(appItem);
		IconCompat icon;
		if (bitmap == null) {
			icon = IconCompat.createWithResource(activity, R.mipmap.ic_launcher);
		} else {
			int width = bitmap.getWidth();
			int height = bitmap.getHeight();
			ActivityManager am = (ActivityManager) activity.getSystemService(Context.ACTIVITY_SERVICE);
			int iconSize = am.getLauncherLargeIconSize();
			Rect src;
			if (width > height) {
				int left = (width - height) / 2;
				src = new Rect(left, 0, left + height, height);
			} else if (width < height) {
				int top = (height - width) / 2;
				src = new Rect(0, top, width, top + width);
			} else {
				src = null;
			}
			Bitmap scaled = Bitmap.createBitmap(iconSize, iconSize, Bitmap.Config.ARGB_8888);
			Canvas canvas = new Canvas(scaled);
			canvas.drawBitmap(bitmap, src, new RectF(0, 0, iconSize, iconSize), null);
			icon = IconCompat.createWithBitmap(scaled);
		}
		String title = appItem.getTitle();
		Intent launchIntent = new Intent(Intent.ACTION_DEFAULT, Uri.parse(appItem.getPathExt()),
				activity, ConfigActivity.class);
		launchIntent.putExtra(KEY_MIDLET_NAME, title);
		ShortcutInfoCompat shortcut = new ShortcutInfoCompat.Builder(activity, title)
				.setIntent(launchIntent)
				.setShortLabel(title)
				.setIcon(icon)
				.build();
		ShortcutManagerCompat.requestPinShortcut(activity, shortcut, null);
	}
}
