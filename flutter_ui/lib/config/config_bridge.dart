import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

/// A shader from the shaders dir; [settings] has 4 slots, null where unused.
class ShaderOption {
  final String name;
  final List<ShaderSetting?> settings;

  ShaderOption.fromMap(Map<Object?, Object?> m)
    : name = m['name'] as String,
      settings = (m['settings'] as List<Object?>)
          .map((e) => e == null ? null : ShaderSetting.fromMap(e as Map<Object?, Object?>))
          .toList();
}

class ShaderSetting {
  final String name;
  final double def, min, max, step;

  ShaderSetting.fromMap(Map<Object?, Object?> m)
    : name = (m['name'] as String?) ?? '',
      def = (m['def'] as num).toDouble(),
      min = (m['min'] as num).toDouble(),
      max = (m['max'] as num).toDouble(),
      step = (m['step'] as num).toDouble();
}

/// One entry of the key map: Android key code (or KeyMapper axis code) -> J2ME key.
class KeyBinding {
  final int android, j2me;

  /// KeyEvent.keyCodeToString, e.g. KEYCODE_DPAD_UP.
  final String name;

  KeyBinding.fromMap(Map<Object?, Object?> m)
    : android = m['android'] as int,
      j2me = m['j2me'] as int,
      name = m['name'] as String;

  /// Short form for the keypad: "DPAD UP" instead of "KEYCODE_DPAD_UP".
  String get shortName => name.replaceFirst('KEYCODE_', '').replaceAll('_', ' ');
}

/// A J2ME key code of the Custom layout.
class KeyCodeEntry {
  final String label;
  final int def, value;

  KeyCodeEntry.fromMap(Map<Object?, Object?> m)
    : label = m['label'] as String,
      def = m['def'] as int,
      value = m['value'] as int;
}

class ProfileEntry {
  final String name;
  final bool hasConfig, hasKeyboard, isDefault;

  ProfileEntry.fromMap(Map<Object?, Object?> m)
    : name = m['name'] as String,
      hasConfig = m['hasConfig'] as bool,
      hasKeyboard = m['hasKeyboard'] as bool,
      isDefault = m['isDefault'] as bool;
}

/// Talks to ConfigActivity over 'j2me/config'. [model] holds the config's plain fields
/// keyed by their config.json names (ScreenWidth, ShowFps, ...); Java keeps the file.
class ConfigBridge extends ChangeNotifier {
  static const _channel = MethodChannel('j2me/config');

  bool loaded = false;
  String title = '';
  bool isProfile = false;
  bool pitchBlack = false;
  Map<String, String> _strings = const {};
  Map<String, List<String>> arrays = const {};
  Map<String, Object?> model = {};
  List<String> fonts = const [];
  List<String> soundbanks = const [];
  List<ShaderOption> shaders = const [];
  int shaderIndex = 0;
  List<double>? shaderValues;
  List<String> presets = const [];
  Set<String> customPresets = const {};
  List<(String, List<int>)> fontPresets = const [];

  /// Bumped on every reload from Java, so text fields pick up the new values.
  int generation = 0;

  /// Bumped when Java copied picked shader / soundbank files on its own (the activity was
  /// recreated while the picker was open, so the importFiles call had already returned).
  int filesVersion = 0;

  /// Set instead of everything else when the app's folder is gone: the error to show.
  String? missingApp;

  /// Set by the key mapping page while it is open: the captured key's new map, or null when
  /// the capture was cancelled (Back, app paused).
  void Function(List<KeyBinding>? mappings)? onKeyCaptured;

  ConfigBridge() {
    _channel.setMethodCallHandler((call) async {
      switch (call.method) {
        case 'reload':
          await load();
        case 'filesChanged':
          filesVersion++;
          await load();
        case 'keyCaptured':
          final args = call.arguments as List<Object?>?;
          onKeyCaptured?.call(args == null ? null : _bindings(args));
      }
      return null;
    });
    load();
  }

  Future<void> load() async {
    try {
      final r = await _channel.invokeMethod<Map<Object?, Object?>>('init');
      if (r != null) _apply(r);
    } on MissingPluginException {
      loaded = true;
    } catch (e, st) {
      debugPrint('ConfigBridge init failed: $e\n$st');
      loaded = true;
    }
    notifyListeners();
  }

  void _apply(Map<Object?, Object?> r) {
    title = (r['title'] as String?) ?? '';
    isProfile = r['isProfile'] as bool;
    pitchBlack = r['pitchBlack'] as bool;
    _strings = (r['strings'] as Map<Object?, Object?>).cast<String, String>();
    missingApp = r['missingApp'] as String?;
    if (missingApp != null) {
      loaded = true;
      return;
    }
    arrays = (r['arrays'] as Map<Object?, Object?>).map(
      (k, v) => MapEntry(k as String, (v as List<Object?>).cast<String>()),
    );
    model = (r['model'] as Map<Object?, Object?>).cast<String, Object?>();
    fonts = (r['fonts'] as List<Object?>).cast<String>();
    soundbanks = (r['soundbanks'] as List<Object?>).cast<String>();
    shaders = (r['shaders'] as List<Object?>).map((e) => ShaderOption.fromMap(e as Map<Object?, Object?>)).toList();
    shaderIndex = r['shaderIndex'] as int;
    shaderValues = (r['shaderValues'] as List<Object?>?)?.map((e) => (e as num).toDouble()).toList();
    _applyPresets(r['presets'] as Map<Object?, Object?>);
    fontPresets = (r['fontPresets'] as List<Object?>).map((e) {
      final m = e as Map<Object?, Object?>;
      return (m['title'] as String, (m['sizes'] as List<Object?>).cast<int>());
    }).toList();
    generation++;
    loaded = true;
  }

  void _applyPresets(Map<Object?, Object?> p) {
    presets = (p['all'] as List<Object?>).cast<String>();
    customPresets = (p['custom'] as List<Object?>).cast<String>().toSet();
  }

  String s(String key, [String? fallback]) => _strings[key] ?? fallback ?? key;

  /// [s] with its Android %1$s / %1$d placeholder filled.
  String sf(String key, Object arg) => s(key).replaceAll(RegExp(r'%1\$[sd]'), '$arg');
  List<String> array(String key) => arrays[key] ?? const [];

  int i(String key) => (model[key] as num?)?.toInt() ?? 0;
  bool b(String key) => model[key] == true;
  String? str(String key) => model[key] as String?;

  Future<T?> _call<T>(String method, [Object? args]) async {
    try {
      return await _channel.invokeMethod<T>(method, args);
    } on MissingPluginException {
      return null;
    }
  }

  void set(String key, Object? value) {
    model[key] = value;
    notifyListeners();
    _call('set', {'key': key, 'value': value});
  }

  Future<void> setShader(int index) async {
    shaderIndex = index;
    notifyListeners();
    final v = await _call<List<Object?>>('setShader', {'index': index});
    shaderValues = v?.map((e) => (e as num).toDouble()).toList();
    notifyListeners();
  }

  void setShaderValues(List<double> values) {
    shaderValues = values;
    notifyListeners();
    _call('setShaderValues', {'values': values});
  }

  void start() => _call('start');
  void clearData() => _call('clearData');
  void resetLayout() => _call('resetLayout');
  void open(String screen) => _call('open', {'screen': screen});
  void close() => _call('close');

  Future<void> resetSettings() async {
    final r = await _call<Map<Object?, Object?>>('resetSettings');
    if (r != null) _apply(r);
    notifyListeners();
  }

  Future<List<String>> charsets() async => ((await _call<List<Object?>>('charsets')) ?? const []).cast<String>();

  Future<List<ProfileEntry>> profiles() async => ((await _call<List<Object?>>('profiles')) ?? const [])
      .map((e) => ProfileEntry.fromMap(e as Map<Object?, Object?>))
      .toList();

  Future<bool> loadProfile(String name, {required bool config, required bool keyboard}) async {
    final r = await _call<Map<Object?, Object?>>('loadProfile', {'name': name, 'config': config, 'keyboard': keyboard});
    if (r == null) return false;
    _apply(r);
    notifyListeners();
    return true;
  }

  /// 'ok', 'exists' or 'error'.
  Future<String> saveProfile(
    String name, {
    required bool config,
    required bool keyboard,
    required bool setDefault,
    bool overwrite = false,
  }) async =>
      (await _call<String>('saveProfile', {
        'name': name,
        'config': config,
        'keyboard': keyboard,
        'setDefault': setDefault,
        'overwrite': overwrite,
      })) ??
      'error';

  /// 'ok', 'exists' or 'error'.
  Future<String> presetAdd(String preset) => _presetCall('presetAdd', {'preset': preset});
  Future<String> presetEdit(String old, String preset) => _presetCall('presetEdit', {'old': old, 'preset': preset});

  Future<void> presetDelete(String preset) async {
    final r = await _call<Map<Object?, Object?>>('presetDelete', {'preset': preset});
    if (r != null) _applyPresets(r);
    notifyListeners();
  }

  // ---- Key mapping page

  static List<KeyBinding> _bindings(List<Object?> list) =>
      list.map((e) => KeyBinding.fromMap(e as Map<Object?, Object?>)).toList();

  Future<List<KeyBinding>> keyMappings() async => _bindings(await _call<List<Object?>>('keyMappings') ?? const []);

  /// Arms (or with null disarms) the native capture: the next hardware key is bound to [j2meKey]
  /// and reported through [onKeyCaptured].
  Future<void> captureKey(int? j2meKey) => _call('captureKey', {'key': j2meKey});

  Future<List<KeyBinding>> clearKey(int j2meKey) async =>
      _bindings(await _call<List<Object?>>('clearKey', {'key': j2meKey}) ?? const []);

  Future<List<KeyBinding>> resetKeyMappings() async =>
      _bindings(await _call<List<Object?>>('resetKeyMappings') ?? const []);

  // ---- Key code page

  Future<List<KeyCodeEntry>> keyCodes() async => ((await _call<List<Object?>>('keyCodes')) ?? const [])
      .map((e) => KeyCodeEntry.fromMap(e as Map<Object?, Object?>))
      .toList();

  /// Saves the typed codes (empty = default); null when saved, else the first bad field.
  Future<(int, String)?> setKeyCodes(List<String> values) async {
    final r = await _call<Map<Object?, Object?>>('setKeyCodes', {'values': values});
    return r == null ? null : (r['index'] as int, r['message'] as String);
  }

  // ---- Shader / soundbank browser ('shaders' or 'soundbanks')

  Future<List<String>> files(String type) async =>
      ((await _call<List<Object?>>('files', {'type': type})) ?? const []).cast<String>();

  Future<bool> deleteFile(String type, String name) async =>
      (await _call<bool>('deleteFile', {'type': type, 'name': name})) ?? false;

  /// Opens the system picker and copies the picked files: 'ok', 'cancel', 'error' or 'noPicker'.
  Future<String> importFiles(String type) async => (await _call<String>('importFiles', {'type': type})) ?? 'error';

  Future<String> _presetCall(String method, Map<String, Object?> args) async {
    final r = await _call<Map<Object?, Object?>>(method, args);
    if (r == null) return 'error';
    _applyPresets(r['presets'] as Map<Object?, Object?>);
    notifyListeners();
    return r['status'] as String;
  }
}
