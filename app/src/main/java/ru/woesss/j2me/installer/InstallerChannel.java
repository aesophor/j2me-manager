/*
 *  Copyright 2020-2023 Yury Kharchenko
 *  Copyright 2026 Nikita Shakarun
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */

package ru.woesss.j2me.installer;

import android.app.Application;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.SpannableStringBuilder;
import android.util.Log;

import androidx.activity.result.ActivityResultLauncher;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.ViewModelProvider;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import io.flutter.embedding.engine.FlutterEngine;
import io.reactivex.Single;
import io.reactivex.SingleOnSubscribe;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.schedulers.Schedulers;
import ru.playsoftware.j2meloader.R;
import ru.playsoftware.j2meloader.applist.AppItem;
import ru.playsoftware.j2meloader.applist.AppListModel;
import ru.playsoftware.j2meloader.appsdb.AppRepository;
import ru.playsoftware.j2meloader.base.HostedDialog;
import ru.playsoftware.j2meloader.config.Config;
import ru.playsoftware.j2meloader.util.FileUtils;
import ru.woesss.j2me.jar.Descriptor;

/**
 * MIDlet installer UI, drawn by the Flutter launcher on "j2me/installer" (see {@link HostedDialog}).
 * Replaces InstallerDialog and BatchInstallerDialog; {@link AppInstaller} still does the work off
 * the main thread. One instance per process: an install keeps running and keeps its dialog when
 * MainActivity is recreated, or finishes while the cached engine has no activity and shows its
 * result when the launcher comes back. Requests made while busy wait in a queue.
 */
public final class InstallerChannel {
	private static final String TAG = InstallerChannel.class.getSimpleName();
	private static final String CHANNEL = "j2me/installer";
	private static final String TITLE = "MIDlet installer";
	private static final int MAX_FAILED_LIST_SIZE = 10;

	private static InstallerChannel instance;

	private final Application app;
	private final HostedDialog dialog = new HostedDialog(CHANNEL);
	private final ArrayDeque<Runnable> queue = new ArrayDeque<>();

	@Nullable
	private FragmentActivity activity;
	private ActivityResultLauncher<String> jarPicker;
	/** The latest launcher's repository; AppInstaller asks for it on every use. */
	@Nullable
	private AppRepository appRepository;
	/** Repositories whose owner (AppListModel) is gone, closed once no install can still use them. */
	private final List<AppRepository> closeWhenIdle = new ArrayList<>();

	/** Bumped when a session ends, so results of its background work arriving late are dropped. */
	private int session;
	private boolean busy;
	private AppInstaller installer;
	private String title;
	private CharSequence message;
	@Nullable
	private Batch batch;

	/** The launcher's binding, handed back when the popup (InstallActivity) closes. */
	@Nullable
	private FragmentActivity launcher;
	private ActivityResultLauncher<String> launcherPicker;
	private FlutterEngine launcherEngine;
	/** InstallActivity while it shows the dialog; it closes when nothing is left to install. */
	@Nullable
	private FragmentActivity popup;
	@Nullable
	private Runnable onPopupIdle;
	/** "Staging app…" stays this long once on screen, about as long as Android's own. */
	private static final long MIN_STAGING_MS = 1000;
	private final Handler handler = new Handler(Looper.getMainLooper());
	/** Uptime when "Staging app…" appeared, 0 until it has. */
	private long stagingShownAt;
	/** The popup shows "Staging app…". */
	private boolean staging;
	/** The popup's game is installed already: Android 17 says "Updating…", "App updated". */
	private boolean updating;
	/** The JAR's info, read before "Staging app…" was on screen. */
	@Nullable
	private Runnable heldResult;

	private InstallerChannel(Application app) {
		this.app = app;
	}

	/** The installer's dialog, for InstallActivity's native renderer. */
	public HostedDialog dialog() {
		return dialog;
	}

	public static InstallerChannel get(Context context) {
		if (instance == null) {
			instance = new InstallerChannel((Application) context.getApplicationContext());
		}
		return instance;
	}

	/** Call from the activity's onCreate (registers an activity result launcher). */
	public void attach(FragmentActivity activity, FlutterEngine engine) {
		launcher = activity;
		launcherEngine = engine;
		launcherPicker = activity.registerForActivityResult(FileUtils.getFilePicker(), this::onPickJarResult);
		appRepository = new ViewModelProvider(activity).get(AppListModel.class).getAppRepository();
		if (popup == null) bindLauncher();
	}

	private void bindLauncher() {
		activity = launcher;
		jarPicker = launcherPicker;
		dialog.attach(launcherEngine.getDartExecutor().getBinaryMessenger());
	}

	/**
	 * Call from InstallActivity's onCreate: the dialog is drawn there by [renderer], natively, over
	 * the app that opened the file, until the install is done ([onIdle] closes it). The launcher's
	 * list is used if it is open, so it shows the new app.
	 */
	public void attachPopup(FragmentActivity activity, HostedDialog.Renderer renderer, Runnable onIdle) {
		popup = activity;
		onPopupIdle = onIdle;
		this.activity = activity;
		jarPicker = activity.registerForActivityResult(FileUtils.getFilePicker(), this::onPickJarResult);
		if (appRepository == null) {
			appRepository = new ViewModelProvider(activity).get(AppListModel.class).getAppRepository();
		}
		dialog.setRenderer(renderer);
	}

	/**
	 * Called instead of {@link AppRepository#close()} when the launcher's ViewModel is cleared:
	 * a running install (or a queued one) still writes to it, so it closes when the queue is empty.
	 */
	public void release(AppRepository repository) {
		if (busy) {
			if (!closeWhenIdle.contains(repository)) closeWhenIdle.add(repository);
			return;
		}
		if (appRepository == repository) appRepository = null;
		repository.close();
	}

	private AppRepository repository() {
		return appRepository;
	}

	public void detach(FragmentActivity activity) {
		if (launcher == activity) {
			launcher = null;
			launcherPicker = null;
			launcherEngine = null;
		}
		if (popup == activity) {
			popup = null;
			onPopupIdle = null;
			dialog.setRenderer(null);
			if (heldResult != null) {
				Runnable r = heldResult;
				heldResult = null;
				handler.post(r);
			}
		}
		if (this.activity == activity) {
			this.activity = null;
			jarPicker = null;
			// Popup gone mid-install: the launcher, if open, shows the rest
			if (launcher != null) bindLauncher();
		}
	}

	/** Installs the picked or opened files: one goes through the confirm steps, several in a batch. */
	public void install(List<Uri> uris) {
		if (uris == null || uris.isEmpty()) return;
		List<Uri> copy = new ArrayList<>(uris);
		enqueue(copy.size() == 1 ? () -> startSingle(copy.get(0)) : () -> startBatch(copy));
	}

	public void reinstall(int id) {
		enqueue(() -> startReinstall(id));
	}

	private void enqueue(Runnable request) {
		if (busy) {
			queue.add(request);
		} else {
			busy = true;
			request.run();
		}
	}

	/** Ends the current session and starts the next queued request, if any. */
	private void finish() {
		session++;
		installer = null;
		batch = null;
		busy = false;
		dialog.hide();
		Runnable next = queue.poll();
		if (next != null) {
			busy = true;
			next.run();
			return;
		}
		for (AppRepository r : closeWhenIdle) {
			if (appRepository == r) appRepository = null;
			r.close();
		}
		closeWhenIdle.clear();
		if (onPopupIdle != null) onPopupIdle.run();
	}

	private void run(SingleOnSubscribe<Integer> work) {
		run(Single.create(work));
	}

	private void run(Single<Integer> work) {
		int s = session;
		//noinspection ResultOfMethodCallIgnored
		work.subscribeOn(Schedulers.computation())
				.observeOn(AndroidSchedulers.mainThread())
				.subscribe(status -> deliver(() -> {
					if (s == session) onStatus(status);
				}), e -> {
					if (s == session) onError(e);
				});
	}

	/** A staging result waits until "Staging app…" has been on screen for a moment. */
	private void deliver(Runnable result) {
		if (!staging || !apkStyle()) {
			result.run();
		} else if (stagingShownAt == 0) {
			heldResult = result;
		} else {
			handler.postAtTime(result, stagingShownAt + MIN_STAGING_MS);
		}
	}

	/** Call when the popup's dialog is on screen (InstallActivity's renderer). */
	public void onPopupShown() {
		if (!staging || stagingShownAt != 0) return;
		stagingShownAt = SystemClock.uptimeMillis();
		if (heldResult != null) {
			Runnable r = heldResult;
			heldResult = null;
			handler.postAtTime(r, stagingShownAt + MIN_STAGING_MS);
		}
	}

	/** The activity's resources follow the in-app language choice; the application's may lag behind. */
	private Context ctx() {
		return activity != null ? activity : app;
	}

	private String str(int resId, Object... args) {
		return ctx().getString(resId, args);
	}

	/** Some labels are lower case in the resources (the old dialogs drew buttons in caps). */
	private String label(int resId) {
		String s = ctx().getString(resId);
		return s.isEmpty() ? s : s.substring(0, 1).toUpperCase(Locale.getDefault()) + s.substring(1);
	}

	private HostedDialog.Spec spec() {
		return new HostedDialog.Spec().symbol("install").title(title == null ? TITLE : title).message(message);
	}

	private void showProgress(int statusRes) {
		staging = false;
		if (apkStyle()) {
			// Android's package installer: "Staging app…" (Cancel), then "Installing…"
			staging = statusRes == R.string.loading_info;
			stagingShownAt = 0;
			if (expressive()) {
				showProgressExpressive();
				return;
			}
			// Before the JAR is read its name is not known: "Unknown", as the system says
			HostedDialog.Spec spec = new HostedDialog.Spec().symbol("install")
					.icon(staging || installer == null ? null : installer.getIconPath())
					.title(staging || title == null ? app.getString(android.R.string.unknownName) : title)
					.status(str(staging ? R.string.popup_staging : R.string.popup_installing), true)
					.fill(staging ? MIN_STAGING_MS : 0);
			if (staging && installer != null && batch == null) {
				spec.button("cancel", label(android.R.string.cancel), HostedDialog.TEXT, this::cancelSingle);
			} else {
				// Installing: Cancel stays, greyed out
				spec.button("cancel", label(android.R.string.cancel), HostedDialog.DISABLED, () -> {});
			}
			dialog.show(spec);
			return;
		}
		dialog.show(spec().status(str(statusRes), true));
	}

	/**
	 * Android 17's package installer: the question or state is the title, the app's icon and
	 * name sit under it, and the buttons are outlined (Cancel, Done) and filled (Install, Open).
	 */
	private static boolean expressive() {
		return Build.VERSION.SDK_INT >= 37;
	}

	/** "Preparing app…" with a bar and Cancel, then "Installing…" / "Updating…" with no buttons. */
	private void showProgressExpressive() {
		HostedDialog.Spec spec = new HostedDialog.Spec().status(null, true);
		if (staging) {
			spec.title(str(R.string.popup17_preparing)).fill(MIN_STAGING_MS);
			if (installer != null && batch == null) {
				spec.button("cancel", label(android.R.string.cancel), HostedDialog.TEXT, this::cancelSingle);
			}
		} else {
			spec.title(str(updating ? R.string.popup17_updating : R.string.popup17_installing))
					.app(installer == null ? null : installer.getIconPath(), title);
		}
		dialog.show(spec);
	}

	/** The popup over another app (InstallActivity) looks and words things like Android's package installer. */
	private boolean apkStyle() {
		return popup != null && activity == popup;
	}

	/** The popup's install / update question, with only the game's icon and name above it. */
	private boolean confirmApkStyle(int status) {
		Descriptor nd = installer.getNewDescriptor();
		String question;
		String action;
		switch (status) {
			case AppInstaller.STATUS_NEW -> {
				question = str(R.string.install_confirm);
				action = label(R.string.install);
			}
			case AppInstaller.STATUS_NEWEST, AppInstaller.STATUS_EQUAL -> {
				question = str(R.string.popup_update_confirm);
				action = str(R.string.popup_update);
			}
			case AppInstaller.STATUS_OLDEST -> {
				question = str(R.string.reinstall_older, nd.getVersion(), installer.getCurrentVersion());
				action = str(R.string.popup_update);
			}
			default -> {
				return false;
			}
		}
		title = nd.getName();
		message = null;
		updating = status != AppInstaller.STATUS_NEW;
		if (expressive()) {
			HostedDialog.Spec spec = new HostedDialog.Spec()
					.title(str(updating ? R.string.popup17_update_confirm : R.string.popup17_install_confirm))
					.app(installer.getIconPath(), title);
			// A downgrade still says what it replaces
			if (status == AppInstaller.STATUS_OLDEST) spec.message(question);
			dialog.show(spec
					.button("cancel", label(android.R.string.cancel), HostedDialog.TEXT, this::cancelSingle)
					.button("install", action, HostedDialog.PRIMARY, this::convert));
			return true;
		}
		dialog.show(new HostedDialog.Spec().symbol("install").icon(installer.getIconPath())
				.title(title).message(question)
				.button("cancel", label(android.R.string.cancel), HostedDialog.TEXT, this::cancelSingle)
				.button("install", action, HostedDialog.TEXT, this::convert));
		return true;
	}

	private void cancelSingle() {
		installer.deleteTemp();
		installer.clearCache();
		finish();
	}

	private void startApp(AppItem app) {
		if (activity != null) Config.startApp(activity, app.getTitle(), app.getPathExt(), false);
	}

	// Single install (InstallerDialog)

	private void startSingle(Uri uri) {
		title = null;
		message = null;
		installer = new AppInstaller(null, uri, app, this::repository);
		showProgress(R.string.loading_info);
		run(installer::loadInfo);
	}

	private void startReinstall(int id) {
		title = null;
		message = null;
		installer = new AppInstaller(id, app, this::repository);
		showProgress(R.string.loading_info);
		run(installer::loadInfo);
	}

	private void onStatus(int status) {
		if (batch != null) {
			onBatchStatus(status);
			return;
		}
		if (status == AppInstaller.STATUS_SUCCESS && apkStyle() && expressive()) {
			AppItem item = installer.getExistsApp();
			dialog.show(new HostedDialog.Spec()
					.title(str(updating ? R.string.popup17_updated : R.string.popup17_installed))
					.app(item.getImagePathExt(), title)
					.button("close", str(R.string.popup_done), HostedDialog.TEXT, this::finish)
					.button("start", str(R.string.popup_open), HostedDialog.PRIMARY, () -> {
						startApp(item);
						finish();
					}));
			return;
		}
		if (status == AppInstaller.STATUS_SUCCESS && apkStyle()) {
			AppItem item = installer.getExistsApp();
			dialog.show(new HostedDialog.Spec().symbol("install").icon(item.getImagePathExt())
					.title(title).message(str(R.string.popup_installed))
					.button("close", str(R.string.popup_done), HostedDialog.TEXT, this::finish)
					.button("start", str(R.string.popup_open), HostedDialog.TEXT, () -> {
						startApp(item);
						finish();
					}));
			return;
		}
		if (status != AppInstaller.STATUS_SUCCESS && apkStyle() && confirmApkStyle(status)) {
			return;
		}
		if (status == AppInstaller.STATUS_SUCCESS) {
			AppItem item = installer.getExistsApp();
			dialog.show(spec().icon(item.getImagePathExt())
					.status(str(R.string.install_done), false)
					.button("close", label(R.string.close), HostedDialog.TEXT, this::finish)
					.button("start", label(R.string.START_CMD), HostedDialog.PRIMARY, () -> {
						startApp(item);
						finish();
					}));
			return;
		}
		Descriptor nd = installer.getNewDescriptor();
		SpannableStringBuilder msg;
		AppItem runnable = null;
		switch (status) {
			case AppInstaller.STATUS_NEW -> {
				msg = nd.getInfo(ctx());
				msg.append('\n').append(str(R.string.install_confirm));
			}
			case AppInstaller.STATUS_OLDEST -> msg = new SpannableStringBuilder(
					str(R.string.reinstall_older, nd.getVersion(), installer.getCurrentVersion()));
			case AppInstaller.STATUS_EQUAL -> {
				msg = new SpannableStringBuilder(str(R.string.reinstall));
				runnable = installer.getExistsApp();
			}
			case AppInstaller.STATUS_NEWEST -> msg = new SpannableStringBuilder(
					str(R.string.reinstall_newest, nd.getVersion(), installer.getCurrentVersion()));
			case AppInstaller.STATUS_UNMATCHED -> {
				// The JAR found next to the JAD (or picked) is not the one it describes
				msg = installer.getManifest().getInfo(ctx());
				msg.append(str(R.string.install_jar_non_matched_jad));
				message = msg;
				String jar = installer.getJar();
				dialog.show(spec()
						.button("cancel", label(android.R.string.cancel), HostedDialog.TEXT, this::cancelSingle)
						.button("install", label(R.string.install), HostedDialog.PRIMARY, () -> installJar(jar)));
				return;
			}
			case AppInstaller.STATUS_NEED_JAD -> {
				// A JAD opened through a content uri: its JAR can't be found by path, ask for it
				message = str(R.string.install_jar_needed);
				dialog.show(spec()
						.button("cancel", label(android.R.string.cancel), HostedDialog.TEXT, this::cancelSingle)
						.button("install", label(R.string.install), HostedDialog.PRIMARY, this::pickJar));
				return;
			}
			default -> {
				onError(new IllegalStateException("Unexpected value: " + status));
				return;
			}
		}
		if (installer.getJar() == null) {
			msg.append('\n').append(str(R.string.warn_install_from_net));
		}
		title = nd.getName();
		message = msg;
		HostedDialog.Spec spec = spec().icon(installer.getIconPath())
				.button("cancel", label(android.R.string.cancel), HostedDialog.TEXT, this::cancelSingle);
		if (runnable != null) {
			AppItem item = runnable;
			spec.button("start", label(R.string.START_CMD), HostedDialog.TEXT, () -> {
				installer.clearCache();
				installer.deleteTemp();
				startApp(item);
				finish();
			});
		}
		dialog.show(spec.button("install", label(R.string.install), HostedDialog.PRIMARY, this::convert));
	}

	/** Ignores the JAD and installs the JAR on its own. */
	private void installJar(String jar) {
		if (jar == null) {
			onError(new IllegalStateException("No JAR file"));
			return;
		}
		installer = new AppInstaller(null, Uri.fromFile(new File(jar)), app, this::repository);
		showProgress(R.string.loading_info);
		run(installer::loadInfo);
	}

	private void pickJar() {
		// Same choices again (a choice that shows nothing closes the dialog): backing out of the
		// picker leaves Cancel and Install. Shown even with no activity, so the session stays visible.
		dialog.show(spec()
				.button("cancel", label(android.R.string.cancel), HostedDialog.TEXT, this::cancelSingle)
				.button("install", label(R.string.install), HostedDialog.PRIMARY, this::pickJar));
		if (jarPicker == null) return;
		try {
			jarPicker.launch(null);
		} catch (Exception e) {
			Log.e(TAG, "pickJar", e);
		}
	}

	private void onPickJarResult(List<Uri> uris) {
		if (uris == null || uris.isEmpty() || installer == null || batch != null) return;
		showProgress(R.string.loading_info);
		run(installer.updateInfo(uris.get(0)));
	}

	private void convert() {
		message = installer.getNewDescriptor().getInfo(ctx());
		showProgress(R.string.converting_wait);
		run(installer::install);
	}

	private void onError(Throwable e) {
		Log.e(TAG, "install", e);
		if (installer != null) {
			installer.clearCache();
			installer.deleteTemp();
		}
		if (batch != null) {
			batch.addFailed();
			nextFile();
			return;
		}
		dialog.show(new HostedDialog.Spec().symbol("error")
				.title(str(R.string.error))
				.message(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage())
				.button("close", label(R.string.close), HostedDialog.PRIMARY, this::finish));
	}

	// Batch install (BatchInstallerDialog): no questions asked, a summary at the end

	private final class Batch {
		final List<Uri> queue = new ArrayList<>();
		final List<String> failedNames = new ArrayList<>();
		final Map<Uri, String> names = new HashMap<>();
		int total;
		int processed;
		int installed;
		boolean jarAttempted;
		boolean canceled;
		String sourceName;

		void addFailed() {
			String name = sourceName;
			Descriptor nd = installer == null ? null : installer.getNewDescriptor();
			if (nd != null && nd.getName() != null && !nd.getName().isEmpty()) {
				name = nd.getName();
			}
			failedNames.add(name);
		}
	}

	private void startBatch(List<Uri> uris) {
		Batch b = new Batch();
		batch = b;
		b.total = uris.size();
		b.queue.addAll(uris);
		for (Uri uri : uris) {
			b.names.put(uri, FileUtils.getDisplayName(app, uri));
		}
		title = null;
		message = null;
		nextFile();
	}

	private void showBatchProgress(int statusRes) {
		Batch b = batch;
		String status = statusRes == 0
				? str(R.string.install_multiple_progress, b.processed, b.total)
				: str(statusRes);
		HostedDialog.Spec spec = spec().status(status, true);
		if (!b.canceled) {
			// Stops after the file being installed now; the summary still follows
			spec.button("cancel", label(android.R.string.cancel), HostedDialog.TEXT, () -> {
				b.canceled = true;
				showBatchProgress(statusRes);
			});
		}
		dialog.show(spec);
	}

	private void nextFile() {
		Batch b = batch;
		if (b.queue.isEmpty() || b.canceled) {
			onBatchFinished();
			return;
		}
		if (installer != null) {
			installer.clearCache();
		}
		Uri uri = b.queue.remove(0);
		b.processed++;
		b.jarAttempted = false;
		b.sourceName = b.names.get(uri);
		message = b.sourceName;
		installer = new AppInstaller(null, uri, app, this::repository);
		showBatchProgress(0);
		run(installer::loadInfo);
	}

	private void onBatchStatus(int status) {
		Batch b = batch;
		Descriptor nd = installer.getNewDescriptor();
		if (nd != null) {
			message = nd.getInfo(ctx());
		}
		switch (status) {
			case AppInstaller.STATUS_SUCCESS -> {
				b.installed++;
				nextFile();
			}
			case AppInstaller.STATUS_NEW, AppInstaller.STATUS_OLDEST, AppInstaller.STATUS_EQUAL,
					AppInstaller.STATUS_NEWEST -> batchConvert();
			default -> {
				if ((status == AppInstaller.STATUS_NEED_JAD || status == AppInstaller.STATUS_UNMATCHED)
						&& installFromSelectedJar()) {
					return;
				}
				b.addFailed();
				installer.deleteTemp();
				installer.clearCache();
				nextFile();
			}
		}
	}

	private void batchConvert() {
		if (installer.getJar() == null) {
			SpannableStringBuilder info = installer.getNewDescriptor().getInfo(ctx());
			info.append(str(R.string.warn_install_from_net));
			message = info;
		}
		showBatchProgress(R.string.converting_wait);
		run(installer::install);
	}

	/** A JAD in the batch: use the JAR picked along with it, if there is one. */
	private boolean installFromSelectedJar() {
		Batch b = batch;
		if (b.jarAttempted) {
			return false;
		}
		b.jarAttempted = true;
		Uri jar = findSelectedJar();
		if (jar == null) {
			return false;
		}
		if (b.queue.remove(jar)) {
			b.processed++;
		}
		run(installer.updateInfo(jar));
		return true;
	}

	@Nullable
	private Uri findSelectedJar() {
		Batch b = batch;
		Descriptor nd = installer.getNewDescriptor();
		if (nd == null) {
			return null;
		}
		Set<String> candidates = new HashSet<>();
		String jarUrl = nd.getJarUrl();
		if (jarUrl != null) {
			int i = Math.max(jarUrl.lastIndexOf('/'), jarUrl.lastIndexOf('\\'));
			candidates.add(jarUrl.substring(i + 1).toLowerCase());
		}
		String current = b.sourceName.toLowerCase();
		int dot = current.lastIndexOf('.');
		if (dot > 0) {
			candidates.add(current.substring(0, dot) + ".jar");
		}
		Uri processedUri = null;
		for (Map.Entry<Uri, String> entry : b.names.entrySet()) {
			String name = entry.getValue().toLowerCase();
			if (!name.endsWith(".jar") || !candidates.contains(name)) {
				continue;
			}
			Uri uri = entry.getKey();
			if (b.queue.contains(uri)) {
				return uri;
			}
			if (processedUri == null) {
				processedUri = uri;
			}
		}
		return processedUri;
	}

	private void onBatchFinished() {
		Batch b = batch;
		if (installer != null) {
			installer.clearCache();
		}
		StringBuilder msg = new StringBuilder(str(R.string.install_multiple_done, b.installed));
		if (!b.failedNames.isEmpty()) {
			msg.append('\n').append(str(R.string.install_multiple_failed, b.failedNames.size()));
			int count = Math.min(b.failedNames.size(), MAX_FAILED_LIST_SIZE);
			for (int i = 0; i < count; i++) {
				msg.append('\n').append(b.failedNames.get(i));
			}
			if (b.failedNames.size() > count) {
				msg.append('\n').append(str(R.string.install_multiple_more, b.failedNames.size() - count));
			}
		}
		title = null;
		message = msg;
		dialog.show(spec().button("close", label(R.string.close), HostedDialog.PRIMARY, this::finish));
	}
}
