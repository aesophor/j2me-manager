/*
 * Copyright 2015-2016 Nickolay Savchenko
 * Copyright 2017-2018 Nikita Shakarun
 * Copyright 2019-2022 Yury Kharchenko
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

package ru.playsoftware.j2meloader.config;

import static ru.playsoftware.j2meloader.util.Constants.ACTION_EDIT;
import static ru.playsoftware.j2meloader.util.Constants.ACTION_EDIT_PROFILE;
import static ru.playsoftware.j2meloader.util.Constants.KEY_MIDLET_NAME;
import static ru.playsoftware.j2meloader.util.Constants.PREF_BLACK_BACKGROUND;
import static ru.playsoftware.j2meloader.util.Constants.PREF_DEFAULT_PROFILE;

import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.SparseIntArray;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.widget.FrameLayout;

import androidx.activity.result.ActivityResultLauncher;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.PreferenceManager;

import com.google.gson.annotations.SerializedName;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import io.flutter.embedding.android.FlutterFragment;
import io.flutter.embedding.android.RenderMode;
import io.flutter.embedding.engine.FlutterEngine;
import io.flutter.plugin.common.MethodCall;
import io.flutter.plugin.common.MethodChannel;
import javax.microedition.lcdui.Canvas;
import javax.microedition.lcdui.keyboard.KeyMapper;
import javax.microedition.shell.MicroActivity;
import javax.microedition.util.ContextHolder;
import ru.playsoftware.j2meloader.R;
import ru.playsoftware.j2meloader.base.BaseActivity;
import ru.playsoftware.j2meloader.base.FlutterEngines;
import ru.playsoftware.j2meloader.util.FileUtils;
import ru.playsoftware.j2meloader.util.SAFFileResultContract;

/**
 * Per-game (or per-profile) settings. Starts the game straight away when its config already
 * exists; otherwise shows the Flutter settings screen (flutter_ui/lib/config/) over the
 * "j2me/config" channel. The settings stay in {@link ProfileModel} / config.json: Flutter only
 * edits them, keyed by their {@link SerializedName}.
 */
public class ConfigActivity extends BaseActivity implements MethodChannel.MethodCallHandler {
	private static final String TAG = ConfigActivity.class.getSimpleName();
	private static final String CHANNEL = "j2me/config";
	private static final String TAG_FLUTTER = "flutter";
	private static final String RESOLUTION_TEMPLATE = " x ";
	private static final String PREF_RESOLUTIONS = "ResolutionsPreset";
	/** Fields not edited as plain values (handled on their own, or not at all) */
	private static final Set<String> SPECIAL_FIELDS = new HashSet<>(Arrays.asList(
			"Version", "Shader", "KeyCodeMap", "KeyMappings"));

	/** Strings the Flutter screen uses, sent by resource name. */
	private static final int[] STRINGS = {
			R.string.PREF_SCREEN_OPTIONS, R.string.PREF_WIDTH, R.string.PREF_HEIGHT,
			R.string.PREF_KEEP_ASPECT_RATIO, R.string.PREF_BACKGROUND, R.string.PREF_SCALE_RATIO,
			R.string.PREF_ORIENTATION, R.string.pref_screen_gravity, R.string.pref_screen_scale_type,
			R.string.PREF_FILTER, R.string.PREF_IMMEDIATE, R.string.pref_graphics_mode_title,
			R.string.PREF_SHADER_FILTER, R.string.parallel_screen_redrawing, R.string.PREF_FORCE_FULLSCREEN,
			R.string.PREF_SHOW_FPS, R.string.PREF_LIMIT_FPS, R.string.unlimited, R.string.PREF_FONT_OPTIONS,
			R.string.pref_font_file, R.string.PREF_FONT_SMALL, R.string.PREF_FONT_MEDIUM, R.string.PREF_FONT_LARGE,
			R.string.SIZE_PRESETS, R.string.PREF_FONT_SIZE_IN_SP, R.string.PREF_FONT_ANTI_ALIASING,
			R.string.pref_input_devices_title, R.string.PREF_TOUCH_INPUT, R.string.PREF_LAYOUT,
			R.string.pref_map_keys, R.string.PREF_VIRTUAL_KEYBOARD_OPTIONS, R.string.pref_edit_layout,
			R.string.pref_button_shape_title, R.string.PREF_VK_FEEDBACK, R.string.PREF_VK_ALPHA,
			R.string.PREF_VK_FORCE_OPACITY, R.string.PREF_VK_HIDE_DELAY, R.string.pref_vk_hide_hint,
			R.string.PREF_UNIT_MS, R.string.PREF_VK_FORE, R.string.PREF_VK_BACK, R.string.PREF_VK_SEL_FORE,
			R.string.PREF_VK_SEL_BACK, R.string.PREF_VK_OUTLINE, R.string.pref_other_options_title,
			R.string.pref_disable_pause, R.string.PREF_FORCE_DISABLE_3D_LIGHTING, R.string.PREF_SYS_PROPS,
			R.string.PREF_SYS_PROPS_HINT, R.string.pref_encoding_title, R.string.START_CMD,
			R.string.CLEAR_DATA_CMD, R.string.RESET_SETTINGS_CMD, R.string.RESET_LAYOUT_CMD,
			R.string.load_profile, R.string.save_profile, R.string.message_clear_data, R.string.saved,
			R.string.not_saved_exists, R.string.preset_cannot_delete, R.string.edit,
			R.string.delete_resolution_title, R.string.edit_resolution_title, R.string.save,
			R.string.error, R.string.error_name, R.string.action_settings, R.string.set_as_default,
			R.string.action_context_delete, R.string.identity_filter, R.string.font_system,
			// Key mapping, key codes and the shader / soundbank browser pages
			R.string.mapping_dialog_title, R.string.mapping_dialog_message,
			R.string.mapping_dialog_key_not_specified, R.string.reset_mapping, R.string.alert_map_menu,
			R.string.warning, R.string.key_code_settings, R.string.reset, R.string.shaders, R.string.soundbanks,
			R.string.help, R.string.config_files_shader_help, R.string.config_files_soundbank_help,
			R.string.delete_file_title, R.string.delete_file_message, R.string.error_delete_file,
			R.string.no_data_for_display, R.string.error_no_picker, R.string.add,
	};

	/** J2ME keys of the key code page (Custom layout), in display order. */
	private static final int[] KEY_CODE_DEFAULTS = {
			Canvas.KEY_SOFT_LEFT, Canvas.KEY_SOFT_RIGHT, Canvas.KEY_UP, Canvas.KEY_DOWN, Canvas.KEY_LEFT,
			Canvas.KEY_RIGHT, Canvas.KEY_FIRE, Canvas.KEY_SEND, Canvas.KEY_END, Canvas.KEY_NUM1, Canvas.KEY_NUM2,
			Canvas.KEY_NUM3, Canvas.KEY_NUM4, Canvas.KEY_NUM5, Canvas.KEY_NUM6, Canvas.KEY_NUM7, Canvas.KEY_NUM8,
			Canvas.KEY_NUM9, Canvas.KEY_NUM0, Canvas.KEY_STAR, Canvas.KEY_POUND,
	};
	private static final String[] KEY_CODE_LABELS = {
			"L", "R", "\u2191", "\u2193", "\u2190", "\u2192", "F", "D", "C",
			"1", "2", "3", "4", "5", "6", "7", "8", "9", "0", "*", "#",
	};
	private static final int NO_CAPTURE = Integer.MIN_VALUE;
	/** An armed key capture gives up after this long (key_mapper_page.dart counts down the same). */
	private static final long CAPTURE_TIMEOUT_MS = 5000;
	private static final String STATE_ENGINE_ID = "engineId";
	private static final String STATE_IMPORT_DIR = "importDir";

	private File keylayoutFile;
	private File dataDir;
	private ProfileModel params;
	private boolean isProfile;
	private File configDir;
	private String defProfile;
	private String workDir;
	private boolean needShow;
	private final ArrayList<ShaderInfo> shaders = new ArrayList<>();
	private final ArrayList<String> screenPresets = new ArrayList<>();
	private final Set<String> customPresets = new HashSet<>();
	private MethodChannel channel;
	/**
	 * This activity's own engine, set once it shows the Flutter UI. Each ConfigActivity has its own
	 * (cheap: they come from one engine group), so one that finishes can never take down or steal
	 * the engine of another settings screen that is still open, and a direct start creates none.
	 */
	@Nullable
	private String engineId;
	/** Error shown instead of the settings when the app's folder is gone. */
	@Nullable
	private String missingAppMessage;

	/** J2ME key waiting for a hardware key on the key mapping page, or NO_CAPTURE. */
	private int captureKey = NO_CAPTURE;
	/** Keys whose ACTION_DOWN was taken by the capture: their ACTION_UP must not reach Flutter either. */
	private final Set<Integer> swallowedKeys = new HashSet<>();
	private final Handler handler = new Handler(Looper.getMainLooper());
	private final Runnable captureTimeout = this::cancelCapture;
	@Nullable
	private MethodChannel.Result pendingImport;
	/** Where picked files go; kept across recreation, the picker's result then comes to the new instance. */
	@Nullable
	private File pendingImportDir;
	private final ActivityResultLauncher<String> importLauncher =
			registerForActivityResult(new SAFFileResultContract(), this::onImportPicked);

	@Override
	public void onCreate(@Nullable Bundle savedInstanceState) {
		if (savedInstanceState != null) {
			// A FlutterFragment restored by super.onCreate looks its engine up as it re-attaches
			engineId = savedInstanceState.getString(STATE_ENGINE_ID);
			if (engineId != null) FlutterEngines.get(this, engineId, "configMain");
			String importDir = savedInstanceState.getString(STATE_IMPORT_DIR);
			if (importDir != null) pendingImportDir = new File(importDir);
		}
		super.onCreate(savedInstanceState);
		Intent intent = getIntent();
		String action = intent.getAction();
		isProfile = ACTION_EDIT_PROFILE.equals(action);
		needShow = isProfile || ACTION_EDIT.equals(action);
		String path = intent.getDataString();
		if (path == null) {
			needShow = false;
			finish();
			return;
		}
		if (isProfile) {
			setResult(RESULT_OK, new Intent().setData(intent.getData()));
			configDir = new File(Config.getProfilesDir(), path);
			workDir = Config.getEmulatorDir();
		} else {
			File appDir = new File(path);
			File convertedDir = appDir.getParentFile();
			if (!appDir.isDirectory() || convertedDir == null
					|| (workDir = convertedDir.getParent()) == null) {
				needShow = false;
				missingAppMessage = missingAppMessage(appDir);
				showFlutter();
				return;
			}
			dataDir = new File(workDir + Config.MIDLET_DATA_DIR + appDir.getName());
			dataDir.mkdirs();
			configDir = new File(workDir + Config.MIDLET_CONFIGS_DIR + appDir.getName());
		}
		configDir.mkdirs();

		defProfile = PreferenceManager.getDefaultSharedPreferences(getApplicationContext())
				.getString(PREF_DEFAULT_PROFILE, null);
		loadConfig();
		if (!params.isNew && !needShow) {
			startMIDlet();
			return;
		}
		loadKeyLayout();
		showFlutter();
	}

	private void showFlutter() {
		FrameLayout container = new FrameLayout(this);
		container.setId(R.id.container);
		setContentView(container);

		if (engineId == null) {
			engineId = FlutterEngines.CONFIG + "-" + UUID.randomUUID();
		}
		FlutterEngine engine = FlutterEngines.get(this, engineId, "configMain");
		channel = new MethodChannel(engine.getDartExecutor().getBinaryMessenger(), CHANNEL);
		channel.setMethodCallHandler(this);
		FlutterEngines.bindWindow(this, engine);
		if (getSupportFragmentManager().findFragmentByTag(TAG_FLUTTER) == null) {
			FlutterFragment fragment = FlutterFragment.withCachedEngine(engineId)
					.renderMode(RenderMode.surface)
					.shouldAutomaticallyHandleOnBackPressed(true)
					.build();
			getSupportFragmentManager().beginTransaction().add(container.getId(), fragment, TAG_FLUTTER).commit();
		}
	}

	/** Drawn by Flutter (config_screen.dart) as the only thing on screen, with an Exit button. */
	private String missingAppMessage(File appDir) {
		String storageName = "";
		StorageManager sm = (StorageManager) getSystemService(STORAGE_SERVICE);
		if (sm != null) {
			StorageVolume storageVolume = sm.getStorageVolume(appDir);
			if (storageVolume != null) {
				String desc = storageVolume.getDescription(this);
				if (desc != null) {
					storageName = "\"" + desc + "\" ";
				}
			}
		}
		return getString(R.string.err_missing_app, storageName);
	}

	void loadConfig() {
		params = ProfilesManager.loadConfig(configDir);
		if (params == null && defProfile != null) {
			FileUtils.copyFiles(new File(Config.getProfilesDir(), defProfile), configDir, null);
			params = ProfilesManager.loadConfig(configDir);
		}
		if (params == null) {
			params = new ProfileModel(configDir);
		}
	}

	private void loadKeyLayout() {
		File file = new File(configDir, Config.MIDLET_KEY_LAYOUT_FILE);
		keylayoutFile = file;
		if (isProfile || file.exists() || defProfile == null) {
			return;
		}
		File defaultKeyLayoutFile = new File(Config.getProfilesDir() + defProfile, Config.MIDLET_KEY_LAYOUT_FILE);
		if (!defaultKeyLayoutFile.exists()) {
			return;
		}
		try {
			FileUtils.copyFileUsingChannel(defaultKeyLayoutFile, file);
		} catch (IOException e) {
			Log.e(TAG, "loadKeyLayout", e);
		}
	}

	@Override
	public void onPause() {
		// Leaving the app with a capture armed: drop it, the page shows the keys again
		cancelCapture();
		if (needShow && configDir != null) {
			saveParams();
		}
		super.onPause();
	}

	@Override
	protected void onResume() {
		super.onResume();
		if (needShow && channel != null) {
			// The layout editor writes to the config dir: start from the file (onPause saved ours)
			loadConfig();
			channel.invokeMethod("reload", null);
		}
	}

	@Override
	protected void onSaveInstanceState(@NonNull Bundle outState) {
		super.onSaveInstanceState(outState);
		if (engineId != null) outState.putString(STATE_ENGINE_ID, engineId);
		if (pendingImportDir != null) outState.putString(STATE_IMPORT_DIR, pendingImportDir.getPath());
	}

	@Override
	protected void onDestroy() {
		handler.removeCallbacks(captureTimeout);
		if (pendingImport != null) {
			// Recreated while the picker is open: let the Dart call finish now; the new instance
			// copies the files when the result comes and reports them with "filesChanged"
			pendingImport.success("cancel");
			pendingImport = null;
		}
		if (channel != null) {
			channel.setMethodCallHandler(null);
			channel = null;
		}
		if (engineId != null && isFinishing()) {
			FlutterEngines.destroy(engineId);
		}
		super.onDestroy();
	}

	private void saveParams() {
		try {
			if (params.systemProperties != null) {
				params.systemProperties = getSystemProperties(params.systemProperties);
			}
			ProfilesManager.saveConfig(params);
		} catch (Throwable t) {
			Log.e(TAG, "saveParams", t);
		}
	}

	// ---- Channel -------------------------------------------------------------------------

	@Override
	public void onMethodCall(@NonNull MethodCall call, @NonNull MethodChannel.Result result) {
		if (missingAppMessage != null && !"init".equals(call.method) && !"close".equals(call.method)) {
			result.notImplemented(); // nothing is loaded: the page only shows the error
			return;
		}
		switch (call.method) {
			case "init" -> result.success(init());
			case "set" -> {
				String key = call.argument("key");
				setField(key, call.argument("value"));
				result.success(null);
			}
			case "setShader" -> {
				Integer index = call.argument("index");
				if (index == null || index <= 0 || index >= shaders.size()) {
					params.shader = null;
				} else {
					ShaderInfo shader = shaders.get(index);
					if (shader.values == null) shader.values = defaultValues(shader);
					params.shader = shader;
				}
				result.success(shaderValues());
			}
			case "setShaderValues" -> {
				List<Double> values = call.argument("values");
				if (params.shader != null && values != null) {
					float[] v = new float[values.size()];
					for (int i = 0; i < v.length; i++) v[i] = values.get(i).floatValue();
					params.shader.values = v;
				}
				result.success(null);
			}
			case "start" -> {
				result.success(null);
				saveParams();
				startMIDlet();
			}
			case "clearData" -> {
				if (dataDir != null) FileUtils.clearDirectory(dataDir);
				result.success(null);
			}
			case "resetSettings" -> {
				params = new ProfileModel(configDir);
				saveParams();
				result.success(init());
			}
			case "resetLayout" -> {
				//noinspection ResultOfMethodCallIgnored
				keylayoutFile.delete();
				loadKeyLayout();
				result.success(null);
			}
			case "profiles" -> result.success(profiles());
			case "loadProfile" -> {
				try {
					saveParams();
					ProfilesManager.load(new Profile(call.argument("name")), keylayoutFile.getParent(),
							Boolean.TRUE.equals(call.argument("config")),
							Boolean.TRUE.equals(call.argument("keyboard")));
					loadConfig();
					result.success(init());
				} catch (Exception e) {
					Log.e(TAG, "loadProfile", e);
					result.success(null);
				}
			}
			case "saveProfile" -> result.success(saveProfile(call));
			case "presetAdd" -> result.success(presetAdd(call.argument("preset")));
			case "presetEdit" -> result.success(presetEdit(call.argument("old"), call.argument("preset")));
			case "presetDelete" -> {
				presetDelete(call.argument("preset"));
				result.success(presets());
			}
			case "charsets" -> result.success(new ArrayList<>(Charset.availableCharsets().keySet()));
			case "open" -> {
				open(call.argument("screen"));
				result.success(null);
			}
			case "close" -> {
				finish();
				result.success(null);
			}
			// Key mapping page
			case "keyMappings" -> result.success(keyMappings());
			case "captureKey" -> {
				Integer key = call.argument("key");
				captureKey = key == null ? NO_CAPTURE : key;
				handler.removeCallbacks(captureTimeout);
				if (key != null) handler.postDelayed(captureTimeout, CAPTURE_TIMEOUT_MS);
				result.success(null);
			}
			case "clearKey" -> {
				Integer key = call.argument("key");
				if (key != null) {
					SparseIntArray map = workingKeyMap();
					removeMappingsTo(map, key);
					storeKeyMap(map);
				}
				result.success(keyMappings());
			}
			case "resetKeyMappings" -> {
				storeKeyMap(KeyMapper.getDefaultKeyMap());
				result.success(keyMappings());
			}
			// Key code page (Custom layout)
			case "keyCodes" -> result.success(keyCodes());
			case "setKeyCodes" -> result.success(setKeyCodes(call.argument("values")));
			// Shader / soundbank browser
			case "files" -> result.success(listFiles(filesSubDir(call.argument("type")), n -> true));
			case "deleteFile" -> {
				String name = call.argument("name");
				File file = name == null ? null : new File(workDir + filesSubDir(call.argument("type")), name);
				result.success(file != null && !name.contains("/") && file.delete());
			}
			case "importFiles" -> importFiles(call.argument("type"), result);
			default -> result.notImplemented();
		}
	}

	private Map<String, Object> init() {
		Map<String, Object> r = new HashMap<>();
		r.put("title", isProfile ? getIntent().getDataString() : getIntent().getStringExtra(KEY_MIDLET_NAME));
		r.put("isProfile", isProfile);
		SharedPreferences sp = PreferenceManager.getDefaultSharedPreferences(this);
		r.put("pitchBlack", sp.getBoolean(PREF_BLACK_BACKGROUND, false));
		if (missingAppMessage != null) {
			Map<String, String> strings = new HashMap<>();
			strings.put("error", getString(R.string.error));
			strings.put("exit", getString(R.string.exit));
			r.put("strings", strings);
			r.put("missingApp", missingAppMessage);
			return r;
		}

		Map<String, String> strings = new HashMap<>();
		for (int id : STRINGS) {
			strings.put(getResources().getResourceEntryName(id), getString(id));
		}
		strings.put("ok", getString(android.R.string.ok));
		strings.put("cancel", getString(android.R.string.cancel));
		strings.put("soundbank_default", getString(R.string.default_label, "Android"));
		r.put("strings", strings);

		Map<String, Object> arrays = new HashMap<>();
		arrays.put("orientation", array(R.array.PREF_ORIENTATION_ENTRIES));
		arrays.put("gravity", array(R.array.pref_screen_gravity_entries));
		arrays.put("scaleType", array(R.array.pref_scale_type_entries));
		arrays.put("graphicsMode", array(R.array.pref_graphics_mode_entries));
		arrays.put("layout", array(R.array.PREF_LAYOUT_ENTRIES));
		arrays.put("buttonShape", array(R.array.pref_button_shape_entries));
		r.put("arrays", arrays);

		r.put("model", model());
		r.put("fonts", listFiles(Config.FONTS_DIR, n -> (n.endsWith(".ttf") || n.endsWith(".otf"))
				&& !n.matches(".*[-_]?bold\\.(ttf|otf)")));
		r.put("soundbanks", listFiles(Config.SOUNDBANKS_DIR, n -> true));
		loadShaders();
		List<Map<String, Object>> shaderList = new ArrayList<>();
		for (ShaderInfo s : shaders) {
			Map<String, Object> m = new HashMap<>();
			m.put("name", s.toString());
			List<Map<String, Object>> settings = new ArrayList<>();
			for (ShaderInfo.Setting st : s.settings) {
				if (st == null) {
					settings.add(null);
					continue;
				}
				Map<String, Object> sm = new HashMap<>();
				sm.put("name", st.name);
				sm.put("def", (double) st.def);
				sm.put("min", (double) st.min);
				sm.put("max", (double) st.max);
				sm.put("step", (double) st.step);
				settings.add(sm);
			}
			m.put("settings", settings);
			shaderList.add(m);
		}
		r.put("shaders", shaderList);
		int shaderIndex = params.shader == null ? 0 : Math.max(shaders.indexOf(params.shader), 0);
		if (shaderIndex > 0) {
			shaders.get(shaderIndex).values = params.shader.values;
			params.shader = shaders.get(shaderIndex);
		}
		r.put("shaderIndex", shaderIndex);
		r.put("shaderValues", shaderValues());
		r.put("presets", presets());
		r.put("fontPresets", Arrays.asList(
				fontPreset("128 x 128", 9, 13, 15),
				fontPreset("128 x 160", 13, 15, 20),
				fontPreset("176 x 220", 15, 18, 22),
				fontPreset("240 x 320", 18, 22, 26),
				fontPreset("360 x 640", 22, 26, 30)));
		return r;
	}

	private List<String> array(int id) {
		return Arrays.asList(getResources().getStringArray(id));
	}

	private static Map<String, Object> fontPreset(String title, int small, int medium, int large) {
		Map<String, Object> m = new HashMap<>();
		m.put("title", title);
		m.put("sizes", Arrays.asList(small, medium, large));
		return m;
	}

	/** Plain int / boolean / String fields of the config, by their JSON name. */
	private Map<String, Object> model() {
		Map<String, Object> m = new HashMap<>();
		for (Field f : ProfileModel.class.getDeclaredFields()) {
			String key = editableKey(f);
			if (key == null) continue;
			try {
				m.put(key, f.get(params));
			} catch (IllegalAccessException e) {
				Log.e(TAG, "model: " + key, e);
			}
		}
		if (m.get("SystemProperties") == null) {
			m.put("SystemProperties", ContextHolder.getAssetAsString("defaults/system.props"));
		}
		return m;
	}

	@Nullable
	private static String editableKey(Field f) {
		if (Modifier.isStatic(f.getModifiers()) || Modifier.isTransient(f.getModifiers())) return null;
		SerializedName name = f.getAnnotation(SerializedName.class);
		if (name == null || SPECIAL_FIELDS.contains(name.value())) return null;
		Class<?> t = f.getType();
		if (t != int.class && t != boolean.class && t != String.class) return null;
		return name.value();
	}

	private void setField(String key, Object value) {
		if (key == null) return;
		for (Field f : ProfileModel.class.getDeclaredFields()) {
			if (!key.equals(editableKey(f))) continue;
			try {
				Class<?> t = f.getType();
				if (t == int.class && value instanceof Number n) f.setInt(params, n.intValue());
				else if (t == boolean.class && value instanceof Boolean b) f.setBoolean(params, b);
				else if (t == String.class && (value == null || value instanceof String)) f.set(params, value);
			} catch (IllegalAccessException e) {
				Log.e(TAG, "setField: " + key, e);
			}
			return;
		}
	}

	private interface NameFilter {
		boolean accept(String lowerCaseName);
	}

	private List<String> listFiles(String subDir, NameFilter filter) {
		File dir = new File(workDir + subDir);
		if (!dir.exists()) {
			//noinspection ResultOfMethodCallIgnored
			dir.mkdirs();
		}
		ArrayList<String> names = new ArrayList<>();
		File[] files = dir.listFiles(f -> f.isFile() && filter.accept(f.getName().toLowerCase(Locale.ROOT)));
		if (files != null) {
			for (File f : files) names.add(f.getName());
		}
		Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
		return names;
	}

	private void loadShaders() {
		shaders.clear();
		File dir = new File(workDir + Config.SHADERS_DIR);
		if (!dir.exists()) {
			//noinspection ResultOfMethodCallIgnored
			dir.mkdirs();
		}
		File[] files = dir.listFiles(f -> f.isFile() && f.getName().toLowerCase(Locale.ROOT).endsWith(".ini"));
		if (files != null) {
			for (File file : files) {
				String text = FileUtils.getText(file.getAbsolutePath());
				ShaderInfo info = null;
				for (String line : text.split("[\\n\\r]+")) {
					if (line.startsWith("[")) {
						if (info != null && info.fragment != null && info.vertex != null) shaders.add(info);
						info = new ShaderInfo(line.replaceAll("[\\[\\]]", ""), "unknown");
					} else if (info != null) {
						try {
							info.set(line);
						} catch (Exception e) {
							Log.e(TAG, "loadShaders: ", e);
						}
					}
				}
				if (info != null && info.fragment != null && info.vertex != null) shaders.add(info);
			}
			Collections.sort(shaders);
		}
		shaders.add(0, new ShaderInfo(getString(R.string.identity_filter), "woesss"));
	}

	@Nullable
	private static float[] defaultValues(ShaderInfo shader) {
		float[] values = null;
		for (int i = 0; i < 4; i++) {
			if (shader.settings[i] != null) {
				if (values == null) values = new float[4];
				values[i] = shader.settings[i].def;
			}
		}
		return values;
	}

	@Nullable
	private List<Double> shaderValues() {
		if (params.shader == null || params.shader.values == null) return null;
		List<Double> list = new ArrayList<>();
		for (float v : params.shader.values) list.add((double) v);
		return list;
	}

	private List<Map<String, Object>> profiles() {
		ArrayList<Profile> list = ProfilesManager.getProfiles();
		Collections.sort(list);
		List<Map<String, Object>> r = new ArrayList<>();
		for (Profile p : list) {
			Map<String, Object> m = new HashMap<>();
			m.put("name", p.getName());
			m.put("hasConfig", p.hasConfig() || p.hasOldConfig());
			m.put("hasKeyboard", p.hasKeyLayout());
			m.put("isDefault", p.getName().equals(defProfile));
			r.add(m);
		}
		return r;
	}

	/** "ok", "exists" (not saved, ask before overwrite) or "error". */
	private String saveProfile(MethodCall call) {
		String name = call.argument("name");
		name = name == null ? "" : name.trim().replaceAll("[/\\\\:*?\"<>|]", "");
		if (name.isEmpty()) return "error";
		File config = new File(Config.getProfilesDir(), name + Config.MIDLET_CONFIG_FILE);
		if (config.exists() && !Boolean.TRUE.equals(call.argument("overwrite"))) return "exists";
		try {
			saveParams();
			ProfilesManager.save(new Profile(name), keylayoutFile.getParent(),
					Boolean.TRUE.equals(call.argument("config")), Boolean.TRUE.equals(call.argument("keyboard")));
			if (Boolean.TRUE.equals(call.argument("setDefault"))) {
				PreferenceManager.getDefaultSharedPreferences(this).edit().putString(PREF_DEFAULT_PROFILE, name).apply();
				defProfile = name;
			}
			return "ok";
		} catch (IOException e) {
			Log.e(TAG, "saveProfile", e);
			return "error";
		}
	}

	private void open(String screen) {
		if ("keyboardLayout".equals(screen)) {
			saveParams(); // the layout editor reads the config from the file
			Uri dir = Uri.parse(configDir.getPath());
			startActivity(new Intent(getIntent().getAction(), dir, this, KeyboardLayoutActivity.class));
		}
	}

	// ---- Key mapping -------------------------------------------------------------------------
	// The map goes from Android key codes (KeyEvent / KeyMapper axis codes) to J2ME keys. It is
	// stored only when it differs from the default, like the old KeyMapperActivity did.

	private SparseIntArray workingKeyMap() {
		return params.keyMappings == null ? KeyMapper.getDefaultKeyMap() : params.keyMappings.clone();
	}

	private void storeKeyMap(SparseIntArray map) {
		params.keyMappings = equalMaps(map, KeyMapper.getDefaultKeyMap()) ? null : map;
		saveParams();
	}

	private static void removeMappingsTo(SparseIntArray map, int j2meKey) {
		for (int i = map.size() - 1; i >= 0; i--) {
			if (map.valueAt(i) == j2meKey) map.removeAt(i);
		}
	}

	private static boolean equalMaps(SparseIntArray a, SparseIntArray b) {
		if (a == b) return true;
		if (a == null || b == null || a.size() != b.size()) return false;
		for (int i = 0, size = a.size(); i < size; i++) {
			if (a.keyAt(i) != b.keyAt(i) || a.valueAt(i) != b.valueAt(i)) return false;
		}
		return true;
	}

	/** [{android, j2me, name}] */
	private List<Map<String, Object>> keyMappings() {
		SparseIntArray map = workingKeyMap();
		List<Map<String, Object>> r = new ArrayList<>();
		for (int i = 0, size = map.size(); i < size; i++) {
			Map<String, Object> m = new HashMap<>();
			m.put("android", map.keyAt(i));
			m.put("j2me", map.valueAt(i));
			m.put("name", androidKeyName(map.keyAt(i)));
			r.add(m);
		}
		return r;
	}

	private static String androidKeyName(int keyCode) {
		return switch (keyCode) {
			case KeyMapper.AXIS_RIGHT_STICK_UP -> "AXIS_RIGHT_STICK_UP";
			case KeyMapper.AXIS_RIGHT_STICK_DOWN -> "AXIS_RIGHT_STICK_DOWN";
			case KeyMapper.AXIS_RIGHT_STICK_LEFT -> "AXIS_RIGHT_STICK_LEFT";
			case KeyMapper.AXIS_RIGHT_STICK_RIGHT -> "AXIS_RIGHT_STICK_RIGHT";
			case KeyMapper.AXIS_LEFT_TRIGGER -> "AXIS_LEFT_TRIGGER";
			case KeyMapper.AXIS_RIGHT_TRIGGER -> "AXIS_RIGHT_TRIGGER";
			default -> KeyEvent.keyCodeToString(keyCode);
		};
	}

	/** Binds the hardware key to the J2ME key waiting for one and tells the page. */
	private void bindCaptured(int androidKey) {
		int key = captureKey;
		captureKey = NO_CAPTURE;
		handler.removeCallbacks(captureTimeout);
		SparseIntArray map = workingKeyMap();
		removeMappingsTo(map, key);
		map.put(androidKey, key);
		storeKeyMap(map);
		if (channel != null) channel.invokeMethod("keyCaptured", keyMappings());
	}

	/** Drops an armed capture (timeout, app paused) and tells the page. */
	private void cancelCapture() {
		handler.removeCallbacks(captureTimeout);
		if (captureKey == NO_CAPTURE) return;
		captureKey = NO_CAPTURE;
		if (channel != null) channel.invokeMethod("keyCaptured", null);
	}

	/**
	 * While the key mapping page waits for a key, take it here as an Android key code (the
	 * stored map uses them) before Flutter sees it. Every key binds, Back and Enter / D-pad center
	 * included (the natural Fire key); only Home and volume keep working. The capture ends when
	 * the armed key is touched again or after {@link #CAPTURE_TIMEOUT_MS}.
	 */
	@Override
	public boolean dispatchKeyEvent(KeyEvent event) {
		int code = event.getKeyCode();
		int action = event.getAction();
		if (captureKey != NO_CAPTURE && action == KeyEvent.ACTION_DOWN && code != KeyEvent.KEYCODE_HOME
				&& code != KeyEvent.KEYCODE_VOLUME_UP && code != KeyEvent.KEYCODE_VOLUME_DOWN) {
			// A repeat belongs to a key pressed before the capture (e.g. the Enter that armed it):
			// skip it, and let its ACTION_UP through since Flutter saw its ACTION_DOWN
			if (event.getRepeatCount() == 0) {
				swallowedKeys.add(code);
				bindCaptured(code);
			}
			return true;
		}
		if (action == KeyEvent.ACTION_UP && swallowedKeys.remove(code)) {
			return true;
		}
		return super.dispatchKeyEvent(event);
	}

	/** Gamepad right stick and triggers can be bound too (not to the menu key, as before). */
	@Override
	public boolean dispatchGenericMotionEvent(MotionEvent event) {
		if (captureKey != NO_CAPTURE && captureKey != KeyMapper.KEY_OPTIONS_MENU
				&& event.getAction() == MotionEvent.ACTION_MOVE && KeyMapper.isGamepadEvent(event)) {
			int axisKey = KeyMapper.getTriggerDirection(event);
			if (axisKey == 0) axisKey = KeyMapper.getRightStickDirection(event);
			if (axisKey != 0) {
				bindCaptured(axisKey);
				return true;
			}
		}
		return super.dispatchGenericMotionEvent(event);
	}

	// ---- Key codes (Custom layout) -------------------------------------------------------------

	/** [{label, def, value}] */
	private List<Map<String, Object>> keyCodes() {
		SparseIntArray custom = params.keyCodeMap;
		List<Map<String, Object>> r = new ArrayList<>();
		for (int i = 0; i < KEY_CODE_DEFAULTS.length; i++) {
			int def = KEY_CODE_DEFAULTS[i];
			Map<String, Object> m = new HashMap<>();
			m.put("label", KEY_CODE_LABELS[i]);
			m.put("def", def);
			m.put("value", custom == null ? def : custom.get(def, def));
			r.add(m);
		}
		return r;
	}

	/**
	 * Values as typed, one per key (empty = default). Returns null when saved, else
	 * {index, message} for the first bad field (not a number, or a code used twice).
	 */
	@Nullable
	private Map<String, Object> setKeyCodes(@Nullable List<String> texts) {
		if (texts == null || texts.size() != KEY_CODE_DEFAULTS.length) return null;
		int[] values = new int[KEY_CODE_DEFAULTS.length];
		Set<Integer> used = new HashSet<>();
		for (int i = 0; i < values.length; i++) {
			String text = texts.get(i) == null ? "" : texts.get(i).trim();
			int value;
			if (text.isEmpty()) {
				value = KEY_CODE_DEFAULTS[i];
			} else {
				try {
					value = Integer.parseInt(text);
				} catch (NumberFormatException e) {
					return keyCodeError(i, getString(R.string.key_code_invalid));
				}
			}
			if (!used.add(value)) {
				return keyCodeError(i, getString(R.string.key_code_duplicate, value));
			}
			values[i] = value;
		}
		SparseIntArray custom = null;
		for (int i = 0; i < values.length; i++) {
			if (values[i] != KEY_CODE_DEFAULTS[i]) {
				if (custom == null) custom = new SparseIntArray();
				custom.put(KEY_CODE_DEFAULTS[i], values[i]);
			}
		}
		params.keyCodeMap = custom;
		saveParams();
		return null;
	}

	private static Map<String, Object> keyCodeError(int index, String message) {
		Map<String, Object> m = new HashMap<>();
		m.put("index", index);
		m.put("message", message);
		return m;
	}

	// ---- Shader / soundbank files --------------------------------------------------------------

	private static String filesSubDir(@Nullable String type) {
		return "soundbanks".equals(type) ? Config.SOUNDBANKS_DIR : Config.SHADERS_DIR;
	}

	/** Answers {@code result} once the picked files are copied: ok, cancel, error or noPicker. */
	private void importFiles(@Nullable String type, MethodChannel.Result result) {
		if (pendingImport != null) {
			result.success("cancel");
			return;
		}
		File dir = new File(workDir + filesSubDir(type));
		if (!dir.isDirectory() && !dir.mkdirs()) {
			result.success("error");
			return;
		}
		pendingImport = result;
		pendingImportDir = dir;
		try {
			importLauncher.launch("");
		} catch (Exception e) {
			Log.e(TAG, "importFiles: no file picker", e);
			pendingImport = null;
			pendingImportDir = null;
			result.success("noPicker");
		}
	}

	/**
	 * [pendingImport] is null when this instance was recreated while the picker was open (its
	 * call was answered in onDestroy): copy anyway and tell Dart with "filesChanged".
	 */
	private void onImportPicked(@Nullable List<Uri> uris) {
		MethodChannel.Result result = pendingImport;
		File dir = pendingImportDir;
		pendingImport = null;
		pendingImportDir = null;
		if (uris == null || uris.isEmpty() || dir == null) {
			if (result != null) result.success("cancel");
			return;
		}
		new Thread(() -> {
			String status = "ok";
			try {
				for (Uri uri : uris) {
					FileUtils.copyFileFromUri(this, uri, uniqueFile(dir, FileUtils.getDisplayName(this, uri)));
				}
			} catch (Exception e) {
				Log.e(TAG, "onImportPicked", e);
				status = "error";
			}
			String r = status;
			runOnUiThread(() -> {
				if (result != null) {
					result.success(r);
				} else if (channel != null) {
					channel.invokeMethod("filesChanged", r);
				}
			});
		}, "ImportConfigFiles").start();
	}

	private static File uniqueFile(File dir, String name) {
		File file = new File(dir, name);
		if (!file.exists()) return file;
		int dot = name.lastIndexOf('.');
		String base = dot > 0 ? name.substring(0, dot) : name;
		String extension = dot > 0 ? name.substring(dot) : "";
		for (int i = 1; ; i++) {
			file = new File(dir, base + " (" + i + ")" + extension);
			if (!file.exists()) return file;
		}
	}

	// ---- Resolution presets ----------------------------------------------------------------

	private Map<String, Object> presets() {
		fillScreenSizePresets();
		Map<String, Object> m = new HashMap<>();
		m.put("all", new ArrayList<>(screenPresets));
		m.put("custom", new ArrayList<>(customPresets));
		return m;
	}

	private void fillScreenSizePresets() {
		DisplayMetrics dm = getResources().getDisplayMetrics();
		int w = dm.widthPixels;
		int h = dm.heightPixels;
		screenPresets.clear();
		customPresets.clear();
		Collections.addAll(screenPresets, "128 x 128", "128 x 160", "132 x 176", "176 x 220",
				"240 x 320", "352 x 416", "640 x 360", "800 x 480");
		if (w > h) {
			screenPresets.add(h * 3 / 4 + RESOLUTION_TEMPLATE + h);
			screenPresets.add(h * 4 / 3 + RESOLUTION_TEMPLATE + h);
		} else {
			screenPresets.add(w + RESOLUTION_TEMPLATE + w * 4 / 3);
			screenPresets.add(w + RESOLUTION_TEMPLATE + w * 3 / 4);
		}
		screenPresets.add(w + RESOLUTION_TEMPLATE + h);
		Set<String> saved = PreferenceManager.getDefaultSharedPreferences(this).getStringSet(PREF_RESOLUTIONS, null);
		if (saved != null) {
			screenPresets.addAll(saved);
			customPresets.addAll(saved);
		}
		Collections.sort(screenPresets, (o1, o2) -> {
			int[] a = parsePreset(o1);
			int[] b = parsePreset(o2);
			if (a == null || b == null) return a == null ? (b == null ? 0 : -1) : 1;
			return a[0] != b[0] ? Integer.compare(a[0], b[0]) : Integer.compare(a[1], b[1]);
		});
		String prev = null;
		for (Iterator<String> it = screenPresets.iterator(); it.hasNext(); ) {
			String next = it.next();
			if (next.equals(prev)) it.remove();
			else prev = next;
		}
	}

	@Nullable
	private static int[] parsePreset(String s) {
		int sep = s.indexOf(RESOLUTION_TEMPLATE);
		if (sep == -1) return null;
		try {
			return new int[]{Integer.parseInt(s.substring(0, sep).trim()),
					Integer.parseInt(s.substring(sep + RESOLUTION_TEMPLATE.length()).trim())};
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private Set<String> savedPresets() {
		Set<String> saved = PreferenceManager.getDefaultSharedPreferences(this).getStringSet(PREF_RESOLUTIONS, null);
		return saved == null ? new HashSet<>() : new HashSet<>(saved);
	}

	/** {status: ok | exists | error, presets} */
	private Map<String, Object> presetAdd(String preset) {
		Map<String, Object> r = new HashMap<>();
		fillScreenSizePresets();
		int[] p = preset == null ? null : parsePreset(preset);
		if (p == null || p[0] <= 0 || p[1] <= 0) {
			r.put("status", "error");
		} else if (screenPresets.contains(preset)) {
			r.put("status", "exists");
		} else {
			Set<String> set = savedPresets();
			set.add(preset);
			PreferenceManager.getDefaultSharedPreferences(this).edit().putStringSet(PREF_RESOLUTIONS, set).apply();
			r.put("status", "ok");
		}
		r.put("presets", presets());
		return r;
	}

	private Map<String, Object> presetEdit(String old, String preset) {
		Map<String, Object> r = new HashMap<>();
		fillScreenSizePresets();
		int[] p = preset == null ? null : parsePreset(preset);
		if (p == null || p[0] <= 0 || p[1] <= 0) {
			r.put("status", "error");
		} else if (!preset.equals(old) && screenPresets.contains(preset)) {
			r.put("status", "exists");
		} else {
			Set<String> set = savedPresets();
			set.remove(old);
			set.add(preset);
			PreferenceManager.getDefaultSharedPreferences(this).edit().putStringSet(PREF_RESOLUTIONS, set).apply();
			r.put("status", "ok");
		}
		r.put("presets", presets());
		return r;
	}

	private void presetDelete(String preset) {
		Set<String> set = savedPresets();
		if (set.remove(preset)) {
			PreferenceManager.getDefaultSharedPreferences(this).edit().putStringSet(PREF_RESOLUTIONS, set).apply();
		}
	}

	// ---- Start -----------------------------------------------------------------------------

	@NonNull
	private static String getSystemProperties(String text) {
		String[] lines = text.split("[\\r\\n]+");
		ArrayList<String> list = new ArrayList<>();
		Set<String> keys = new HashSet<>();
		for (int i = lines.length - 1; i >= 0; i--) {
			String line = lines[i];
			int colon = line.indexOf(':');
			if (colon != -1 && keys.add(line.substring(0, colon).trim())) {
				list.add(line);
			}
		}
		Collections.sort(list);
		StringBuilder sb = new StringBuilder();
		for (String string : list) {
			sb.append(string).append("\n");
		}
		return sb.toString();
	}

	private void startMIDlet() {
		// Only one MIDlet can run at a time: stop a game that is still running in the background,
		// so it is not resurrected from the back stack when the new one exits.
		killRunningMidlet();
		Intent i = new Intent(this, MicroActivity.class);
		i.setData(getIntent().getData());
		i.putExtra(KEY_MIDLET_NAME, getIntent().getStringExtra(KEY_MIDLET_NAME));
		if (!isTaskRoot()) {
			// a launcher shortcut can land in the task of a previous game: drop that game's activity
			i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
		}
		startActivity(i);
		finish();
	}

	private void killRunningMidlet() {
		android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
		if (am == null) return;
		List<android.app.ActivityManager.RunningAppProcessInfo> processes = am.getRunningAppProcesses();
		if (processes == null) return;
		for (android.app.ActivityManager.RunningAppProcessInfo info : processes) {
			if (info.processName != null && info.processName.endsWith(":midlet")) {
				android.os.Process.killProcess(info.pid);
			}
		}
	}
}
