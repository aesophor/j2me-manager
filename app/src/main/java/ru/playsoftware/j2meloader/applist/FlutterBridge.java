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
import android.util.Log;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.annotation.NonNull;
import androidx.core.content.pm.ShortcutInfoCompat;
import androidx.core.content.pm.ShortcutManagerCompat;
import androidx.core.graphics.drawable.IconCompat;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.ViewModelProvider;
import androidx.preference.PreferenceManager;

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
import ru.playsoftware.j2meloader.config.Config;
import ru.playsoftware.j2meloader.config.ConfigActivity;
import ru.playsoftware.j2meloader.config.ProfilesActivity;
import ru.playsoftware.j2meloader.info.AboutDialogFragment;
import ru.playsoftware.j2meloader.info.HelpDialogFragment;
import ru.playsoftware.j2meloader.settings.SettingsActivity;
import ru.playsoftware.j2meloader.util.AppUtils;
import ru.playsoftware.j2meloader.util.FileUtils;
import ru.playsoftware.j2meloader.util.LogUtils;
import ru.woesss.j2me.installer.BatchInstallerDialog;
import ru.woesss.j2me.installer.InstallerDialog;

/**
 * Serves the Flutter launcher UI (flutter_ui/) on the "j2me/bridge" channel. Replaces
 * AppsListFragment: the app list still comes from {@link AppRepository}, Flutter only draws it.
 * Must be created in the activity's onCreate (it registers an activity result launcher).
 */
public class FlutterBridge implements MethodChannel.MethodCallHandler {
	private static final String TAG = FlutterBridge.class.getSimpleName();
	public static final String CHANNEL = "j2me/bridge";

	private final FragmentActivity activity;
	private final SharedPreferences preferences;
	private final AppRepository appRepository;
	private final ActivityResultLauncher<String> openFileLauncher;
	private final Map<Integer, AppItem> appsById = new HashMap<>();
	private MethodChannel channel;
	private List<Map<String, Object>> lastApps;
	private Uri pendingInstallUri;

	public FlutterBridge(FragmentActivity activity, Uri installUri) {
		this.activity = activity;
		this.pendingInstallUri = installUri;
		preferences = PreferenceManager.getDefaultSharedPreferences(activity);
		appRepository = new ViewModelProvider(activity).get(AppListModel.class).getAppRepository();
		openFileLauncher = activity.registerForActivityResult(FileUtils.getFilePicker(), this::onPickFileResult);
		appRepository.observeErrors(activity, this::alertDbError);
		appRepository.observeApps(activity, this::onDbUpdated);
	}

	public void attach(FlutterEngine engine) {
		channel = new MethodChannel(engine.getDartExecutor().getBinaryMessenger(), CHANNEL);
		channel.setMethodCallHandler(this);
		// A cached engine outlives the activity: bring its Dart side up to date
		if (lastApps != null) {
			channel.invokeMethod("apps", lastApps);
		}
		channel.invokeMethod("sort", preferences.getInt(PREF_APP_SORT, 0));
	}

	public void detach() {
		if (channel != null) {
			channel.setMethodCallHandler(null);
			channel = null;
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
			InstallerDialog.newInstance(pendingInstallUri).show(activity.getSupportFragmentManager(), "installer");
			pendingInstallUri = null;
		}
	}

	@Override
	public void onMethodCall(@NonNull MethodCall call, @NonNull MethodChannel.Result result) {
		Integer id = call.argument("id") instanceof Integer ? call.argument("id") : null;
		AppItem item = id == null ? null : appsById.get(id);
		switch (call.method) {
			case "init" -> result.success(init());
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
					InstallerDialog.newInstance(item.getId()).show(activity.getSupportFragmentManager(), "installer");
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
						grid ? AppsListAdapter.LAYOUT_TYPE_GRID : AppsListAdapter.LAYOUT_TYPE_LIST).apply();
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
			case "exit" -> {
				activity.finish();
				result.success(null);
			}
			default -> result.notImplemented();
		}
	}

	private Map<String, Object> init() {
		Map<String, String> strings = new HashMap<>();
		int[] ids = {
				R.string.action_context_shortcut, R.string.action_context_rename, R.string.action_settings,
				R.string.action_reinstall, R.string.action_context_delete, R.string.search,
				R.string.pref_app_sort_title, R.string.about, R.string.profiles, R.string.help,
				R.string.save_log, R.string.exit, R.string.message_delete, R.string.no_data_for_display,
				R.string.log_saved, R.string.error, R.string.install,
		};
		for (int resId : ids) {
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
		r.put("grid", preferences.getInt(PREF_APPS_VIEW, AppsListAdapter.LAYOUT_TYPE_GRID) == AppsListAdapter.LAYOUT_TYPE_GRID);
		r.put("shortcutSupported", ShortcutManagerCompat.isRequestPinShortcutSupported(activity));
		r.put("version", BuildConfig.VERSION_NAME);
		r.put("apps", lastApps);
		return r;
	}

	private void open(String screen) {
		if (screen == null) return;
		switch (screen) {
			case "settings" -> activity.startActivity(new Intent(activity, SettingsActivity.class));
			case "profiles" -> activity.startActivity(new Intent(activity, ProfilesActivity.class));
			case "help" -> new HelpDialogFragment().show(activity.getSupportFragmentManager(), "help");
			case "about" -> new AboutDialogFragment().show(activity.getSupportFragmentManager(), "about");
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
			Toast.makeText(activity, R.string.error_no_picker, Toast.LENGTH_SHORT).show();
		}
	}

	private void onPickFileResult(List<Uri> uris) {
		if (uris == null || uris.isEmpty()) {
			return;
		}
		preferences.edit().putString(PREF_LAST_PATH, uris.get(0).getPath()).apply();
		if (uris.size() == 1) {
			InstallerDialog.newInstance(uris.get(0)).show(activity.getSupportFragmentManager(), "installer");
		} else {
			BatchInstallerDialog.newInstance(uris).show(activity.getSupportFragmentManager(), "installer");
		}
	}

	private void alertDbError(Throwable throwable) {
		if (throwable instanceof SQLiteDiskIOException) {
			Toast.makeText(activity, R.string.error_disk_io, Toast.LENGTH_SHORT).show();
		} else {
			String msg = activity.getString(R.string.error) + ": " + throwable.getMessage();
			Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show();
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
