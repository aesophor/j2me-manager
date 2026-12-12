/*
 * Copyright 2015-2016 Nickolay Savchenko
 * Copyright 2017-2018 Nikita Shakarun
 *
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

package ru.playsoftware.j2meloader;

import android.Manifest;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewConfiguration;

import androidx.activity.result.ActivityResultLauncher;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.app.ActivityCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.preference.PreferenceManager;

import java.io.File;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.flutter.embedding.android.FlutterFragment;
import io.flutter.embedding.android.RenderMode;
import io.flutter.embedding.engine.FlutterEngine;
import ru.playsoftware.j2meloader.applist.AppListModel;
import ru.playsoftware.j2meloader.applist.FlutterBridge;
import ru.playsoftware.j2meloader.applist.ScreensChannel;
import ru.playsoftware.j2meloader.base.BaseActivity;
import ru.playsoftware.j2meloader.base.FlutterEngines;
import ru.playsoftware.j2meloader.base.HostedDialog;
import ru.playsoftware.j2meloader.config.Config;
import ru.playsoftware.j2meloader.util.FileUtils;
import ru.playsoftware.j2meloader.util.PickDirResultContract;
import ru.woesss.j2me.installer.InstallerChannel;

import static ru.playsoftware.j2meloader.util.Constants.PREF_EMULATOR_DIR;
import static ru.playsoftware.j2meloader.util.Constants.PREF_STORAGE_WARNING_SHOWN;
import static ru.playsoftware.j2meloader.util.Constants.PREF_TOOLBAR;

public class MainActivity extends BaseActivity {
	private static final String[] STORAGE_PERMISSIONS = {Manifest.permission.WRITE_EXTERNAL_STORAGE};

	private final ActivityResultLauncher<String[]> permissionsLauncher = registerForActivityResult(
			new ActivityResultContracts.RequestMultiplePermissions(),
			this::onPermissionResult);
	private final ActivityResultLauncher<String> openDirLauncher = registerForActivityResult(
			new PickDirResultContract(),
			this::onPickDirResult);

	private static final String ENGINE_ID = FlutterEngines.LAUNCHER;
	private static final String TAG_FLUTTER = "flutter";

	private SharedPreferences preferences;
	private AppListModel appListModel;
	private FlutterBridge bridge;
	/** Storage permission and work dir dialogs, drawn by Flutter. */
	private HostedDialog startupDialog;
	private ScreensChannel screens;
	private FlutterFragment flutterFragment;

	@Override
	public void onCreate(@Nullable Bundle savedInstanceState) {
		// Before super.onCreate: a restored FlutterFragment looks the engine up as it re-attaches
		FlutterEngine engine = getEngine();
		super.onCreate(savedInstanceState);
		setContentView(R.layout.activity_main);
		if (FileUtils.isExternalStorageLegacy()) {
			permissionsLauncher.launch(STORAGE_PERMISSIONS);
		}
		appListModel = new ViewModelProvider(this).get(AppListModel.class);
		Uri uri = null;
		boolean openSettings = false;
		if (savedInstanceState == null) {
			Intent intent = getIntent();
			if ((intent.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0) {
				uri = intent.getData();
				openSettings = isSettingsIntent(intent);
			}
		}
		startupDialog = new HostedDialog("j2me/startup");
		bridge = new FlutterBridge(this, uri, startupDialog);
		bridge.attach(engine);
		InstallerChannel.get(this).attach(this, engine);
		startupDialog.attach(engine.getDartExecutor().getBinaryMessenger());
		if (openSettings) {
			bridge.openSettingsPage();
		}
		screens = new ScreensChannel(this);
		screens.attach(engine);
		FlutterEngines.bindWindow(this, engine);
		flutterFragment = (FlutterFragment) getSupportFragmentManager().findFragmentByTag(TAG_FLUTTER);
		if (flutterFragment == null) {
			flutterFragment = FlutterFragment.withCachedEngine(ENGINE_ID)
					.renderMode(RenderMode.surface)
					.shouldAutomaticallyHandleOnBackPressed(true)
					.build();
			getSupportFragmentManager().beginTransaction()
					.replace(R.id.container, flutterFragment, TAG_FLUTTER).commit();
		}
		preferences = PreferenceManager.getDefaultSharedPreferences(this);
		if (!preferences.contains(PREF_TOOLBAR)) {
			boolean enable = !ViewConfiguration.get(this).hasPermanentMenuKey();
			preferences.edit().putBoolean(PREF_TOOLBAR, enable).apply();
		}
		boolean warningShown = preferences.getBoolean(PREF_STORAGE_WARNING_SHOWN, false);
		if (!FileUtils.isExternalStorageLegacy() && !warningShown) {
			showScopedStorageDialog();
		}
		setVolumeControlStream(AudioManager.STREAM_MUSIC);
	}

	private void checkAndCreateDirs() {
		String emulatorDir = Config.getEmulatorDir();
		File dir = new File(emulatorDir);
		if (dir.isDirectory() && dir.canWrite()) {
			FileUtils.initWorkDir(dir);
			appListModel.onWorkDirReady();
			return;
		}
		if (dir.exists() || dir.getParentFile() == null || !dir.getParentFile().isDirectory()
				|| !dir.getParentFile().canWrite()) {
			alertDirCannotCreate(emulatorDir);
			return;
		}
		alertCreateDir();
	}

	/** Some button labels are lower case in the resources (native dialogs drew them in caps). */
	private String label(int resId) {
		String s = getString(resId);
		return s.isEmpty() ? s : s.substring(0, 1).toUpperCase(Locale.getDefault()) + s.substring(1);
	}

	private void alertDirCannotCreate(String emulatorDir) {
		startupDialog.show(new HostedDialog.Spec().symbol("error")
				.title(getString(R.string.error))
				.message(getString(R.string.create_apps_dir_failed, emulatorDir))
				.button("exit", label(R.string.exit), HostedDialog.TEXT, this::finish)
				.button("choose", label(R.string.choose), HostedDialog.PRIMARY, () -> openDirLauncher.launch(null)));
	}

	private void onPermissionResult(Map<String, Boolean> status) {
		if (!status.containsValue(false)) {
			checkAndCreateDirs();
		} else if (ActivityCompat.shouldShowRequestPermissionRationale(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
			startupDialog.show(new HostedDialog.Spec().symbol("warning")
					.title(getString(android.R.string.dialog_alert_title))
					.message(getString(R.string.permission_request_failed))
					.button("exit", label(R.string.exit), HostedDialog.TEXT, this::finish)
					.button("retry", label(R.string.retry), HostedDialog.PRIMARY,
							() -> permissionsLauncher.launch(STORAGE_PERMISSIONS)));
		} else {
			// Denied for good: nothing to retry, the launcher can't work without storage
			startupDialog.show(new HostedDialog.Spec().symbol("warning")
					.title(getString(android.R.string.dialog_alert_title))
					.message(getString(R.string.permission_request_failed))
					.button("exit", label(R.string.exit), HostedDialog.PRIMARY, this::finish));
		}
	}

	private void showScopedStorageDialog() {
		String message = getString(R.string.scoped_storage_warning) + Config.getEmulatorDir();
		// Marked as seen only on OK, so a recreated activity shows it again
		startupDialog.show(new HostedDialog.Spec().symbol("warning")
				.title(getString(R.string.warning))
				.message(message)
				.button("ok", label(android.R.string.ok), HostedDialog.PRIMARY, () ->
						preferences.edit().putBoolean(PREF_STORAGE_WARNING_SHOWN, true).apply()));
	}

	private void onPickDirResult(Uri uri) {
		if (uri == null) {
			checkAndCreateDirs();
			return;
		}
		File file = new File(uri.getPath());
		applyWorkDir(file);
	}

	private void alertCreateDir() {
		String emulatorDir = Config.getEmulatorDir();
		String lblChange = getString(R.string.change);
		String msg = getString(R.string.alert_msg_workdir_not_exists, emulatorDir, lblChange);
		startupDialog.show(new HostedDialog.Spec().symbol("folder")
				.title(getString(android.R.string.dialog_alert_title))
				.message(msg)
				.button("exit", label(R.string.exit), HostedDialog.TEXT, this::finish)
				.button("change", lblChange, HostedDialog.TEXT, () -> openDirLauncher.launch(emulatorDir))
				.button("create", label(R.string.create), HostedDialog.PRIMARY,
						() -> applyWorkDir(new File(emulatorDir))));
	}

	private void applyWorkDir(File file) {
		String path = file.getAbsolutePath();
		if (!FileUtils.initWorkDir(file)) {
			alertDirCannotCreate(path);
			return;
		}
		preferences.edit().putString(PREF_EMULATOR_DIR, path).apply();
	}

	/** Started from the system's "App settings" entry for this app. */
	private static boolean isSettingsIntent(Intent intent) {
		return Intent.ACTION_APPLICATION_PREFERENCES.equals(intent.getAction());
	}

	private FlutterEngine getEngine() {
		return FlutterEngines.get(this, ENGINE_ID, "main");
	}

	@Override
	protected void onDestroy() {
		bridge.detach();
		startupDialog.detach();
		InstallerChannel.get(this).detach(this);
		screens.detach();
		super.onDestroy();
	}

	@Override
	public void onConfigurationChanged(@NonNull Configuration newConfig) {
		super.onConfigurationChanged(newConfig);
		// uiMode is handled here (no recreate), and AppCompat applies the in-app theme setting by
		// calling only this method: pass it on so FlutterView sends the new brightness to Dart
		View view = flutterFragment == null ? null : flutterFragment.getView();
		if (view != null) view.dispatchConfigurationChanged(newConfig);
	}

	@Override
	protected void onPostResume() {
		super.onPostResume();
		flutterFragment.onPostResume();
	}

	@Override
	public void onUserLeaveHint() {
		super.onUserLeaveHint();
		flutterFragment.onUserLeaveHint();
	}

	@Override
	public void onTrimMemory(int level) {
		super.onTrimMemory(level);
		flutterFragment.onTrimMemory(level);
	}

	@Override
	protected void onNewIntent(Intent intent) {
		super.onNewIntent(intent);
		flutterFragment.onNewIntent(intent);
		if (isSettingsIntent(intent)) {
			bridge.openSettingsPage();
			return;
		}
		Uri uri = intent.getData();
		if (uri != null) {
			InstallerChannel.get(this).install(List.of(uri));
		}
	}
}
