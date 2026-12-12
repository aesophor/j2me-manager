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
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.view.ViewCompat;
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

import io.flutter.embedding.android.FlutterFragment;
import io.flutter.embedding.android.RenderMode;
import io.flutter.embedding.engine.FlutterEngine;
import io.flutter.plugin.common.MethodCall;
import io.flutter.plugin.common.MethodChannel;
import javax.microedition.shell.MicroActivity;
import javax.microedition.util.ContextHolder;
import ru.playsoftware.j2meloader.R;
import ru.playsoftware.j2meloader.base.BaseActivity;
import ru.playsoftware.j2meloader.base.FlutterEngines;
import ru.playsoftware.j2meloader.settings.KeyMapperActivity;
import ru.playsoftware.j2meloader.util.FileUtils;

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
	};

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

	private final ActivityResultLauncher<Intent> filesLauncher =
			registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
				// New shader or soundbank files: onResume reloads the lists
			});

	@Override
	public void onCreate(@Nullable Bundle savedInstanceState) {
		// A FlutterFragment restored by super.onCreate looks its engine up as it re-attaches
		if (savedInstanceState != null) {
			FlutterEngines.get(this, FlutterEngines.CONFIG, "configMain");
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
				alertMissingApp(appDir);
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

		FrameLayout container = new FrameLayout(this);
		container.setId(R.id.container);
		setContentView(container);
		// Flutter draws under the system bars itself
		ViewCompat.setOnApplyWindowInsetsListener(findViewById(android.R.id.content), null);

		FlutterEngine engine = FlutterEngines.get(this, FlutterEngines.CONFIG, "configMain");
		channel = new MethodChannel(engine.getDartExecutor().getBinaryMessenger(), CHANNEL);
		channel.setMethodCallHandler(this);
		if (getSupportFragmentManager().findFragmentByTag(TAG_FLUTTER) == null) {
			FlutterFragment fragment = FlutterFragment.withCachedEngine(FlutterEngines.CONFIG)
					.renderMode(RenderMode.surface)
					.shouldAutomaticallyHandleOnBackPressed(true)
					.build();
			getSupportFragmentManager().beginTransaction().add(container.getId(), fragment, TAG_FLUTTER).commit();
		}
	}

	private void alertMissingApp(File appDir) {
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
		new AlertDialog.Builder(this)
				.setTitle(R.string.error)
				.setMessage(getString(R.string.err_missing_app, storageName))
				.setPositiveButton(R.string.exit, (d, w) -> finish())
				.setCancelable(false)
				.show();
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

	/** Kept for LoadProfileDialog: reload the file and refresh the screen. */
	public void loadParams(boolean reloadFromFile) {
		if (reloadFromFile) loadConfig();
		if (channel != null) channel.invokeMethod("reload", null);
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
		if (needShow && configDir != null) {
			saveParams();
		}
		super.onPause();
	}

	@Override
	protected void onResume() {
		super.onResume();
		if (needShow && channel != null) {
			// Key mapper, layout editor and file browser write to the config dir: start from the file
			loadConfig();
			channel.invokeMethod("reload", null);
		}
	}

	@Override
	protected void onDestroy() {
		if (channel != null) {
			channel.setMethodCallHandler(null);
			channel = null;
		}
		if (isFinishing()) {
			FlutterEngines.destroy(FlutterEngines.CONFIG);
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
			default -> result.notImplemented();
		}
	}

	private Map<String, Object> init() {
		Map<String, Object> r = new HashMap<>();
		r.put("title", isProfile ? getIntent().getDataString() : getIntent().getStringExtra(KEY_MIDLET_NAME));
		r.put("isProfile", isProfile);
		SharedPreferences sp = PreferenceManager.getDefaultSharedPreferences(this);
		r.put("pitchBlack", sp.getBoolean(PREF_BLACK_BACKGROUND, false));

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
		if (screen == null) return;
		Uri dir = Uri.parse(configDir.getPath());
		String action = getIntent().getAction();
		switch (screen) {
			case "keyMapper" -> startActivity(new Intent(action, dir, this, KeyMapperActivity.class));
			case "keyCodes" -> {
				saveParams(); // KeyCodesActivity reads the layout type from the file
				startActivity(new Intent(action, dir, this, KeyCodesActivity.class));
			}
			case "keyboardLayout" -> {
				saveParams();
				startActivity(new Intent(action, dir, this, KeyboardLayoutActivity.class));
			}
			case "shaders", "soundbanks" -> {
				Intent intent = new Intent(this, ConfigFilesActivity.class).putExtra(ConfigFilesActivity.EXTRA_TYPE,
						"shaders".equals(screen) ? ConfigFilesActivity.FileType.SHADERS
								: ConfigFilesActivity.FileType.SOUNDBANKS);
				try {
					filesLauncher.launch(intent);
				} catch (Exception e) {
					Toast.makeText(this, R.string.error_no_picker, Toast.LENGTH_SHORT).show();
				}
			}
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
