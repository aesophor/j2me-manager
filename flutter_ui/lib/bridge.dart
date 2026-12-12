import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

/// One installed MIDlet, as sent by MainActivity.
class MidletApp {
  final int id;
  final String title;
  final String author;
  final String version;
  final String? icon;
  final bool canReinstall;

  MidletApp.fromMap(Map<Object?, Object?> m)
    : id = m['id'] as int,
      title = (m['title'] as String?) ?? '',
      author = (m['author'] as String?) ?? '',
      version = (m['version'] as String?) ?? '',
      icon = m['icon'] as String?,
      canReinstall = (m['canReinstall'] as bool?) ?? false;

  bool matches(String q) => q.isEmpty || title.toLowerCase().contains(q) || author.toLowerCase().contains(q);
}

/// Values behind the app Settings screen (SharedPreferences, read and written in Java).
class EmulatorSettings {
  final Map<String, Object?> values;
  final List<String> themeEntries;
  final List<String> themeValues;
  final List<String> languageTags;
  final List<String> languageNames;
  final String language;
  final String emulatorDir;
  final bool showCutout;

  EmulatorSettings.fromMap(Map<Object?, Object?> m)
    : values = (m['values'] as Map<Object?, Object?>).cast<String, Object?>(),
      themeEntries = (m['themeEntries'] as List<Object?>).cast<String>(),
      themeValues = (m['themeValues'] as List<Object?>).cast<String>(),
      languageTags = (m['languageTags'] as List<Object?>).cast<String>(),
      languageNames = (m['languageNames'] as List<Object?>).cast<String>(),
      language = m['language'] as String,
      emulatorDir = m['emulatorDir'] as String,
      showCutout = m['showCutout'] as bool;

  bool flag(String key) => values[key] == true;
  String str(String key) => (values[key] as String?) ?? '';
}

/// Talks to MainActivity over the 'j2me/bridge' channel. The app list, sort
/// order and settings stay in Java (Room DB + SharedPreferences); this only mirrors them.
class Bridge extends ChangeNotifier {
  static const _channel = MethodChannel('j2me/bridge');

  List<MidletApp> apps = const [];
  Map<String, String> _strings = const {};
  List<String> sortEntries = const ['Name', 'Date', 'Vendor'];
  int sort = 0;
  bool grid = true;
  bool shortcutSupported = false;
  String version = '';
  bool loaded = false;
  EmulatorSettings? settings;

  /// Bumped when the host activity attaches again; the UI resets its state.
  int reloads = 0;

  /// Bumped when Java asks for the Settings page (the system's "App settings" entry).
  int settingsRequests = 0;

  /// Shows a short message from Java (its Toasts), set by the home screen.
  void Function(String message)? onToast;

  /// Black background setting: pitch black dark theme, like nfile's AMOLED mode.
  bool get pitchBlack => settings?.flag('pref_black_background') ?? false;

  Bridge() {
    _channel.setMethodCallHandler((call) async {
      if (call.method == 'apps') {
        _setApps(call.arguments as List<Object?>);
        notifyListeners();
      } else if (call.method == 'reload') {
        reloads++;
        await _init();
      } else if (call.method == 'settings') {
        settings = EmulatorSettings.fromMap(call.arguments as Map<Object?, Object?>);
        notifyListeners();
      } else if (call.method == 'sort') {
        sort = call.arguments as int;
        notifyListeners();
      } else if (call.method == 'toast') {
        onToast?.call(call.arguments as String);
      } else if (call.method == 'openSettings') {
        settingsRequests++;
        notifyListeners();
      }
      return null;
    });
    _init();
  }

  Future<void> _init() async {
    try {
      final r = (await _channel.invokeMethod<Map<Object?, Object?>>('init'))!;
      _strings = (r['strings'] as Map<Object?, Object?>).cast<String, String>();
      sortEntries = (r['sortEntries'] as List<Object?>).cast<String>();
      sort = r['sort'] as int;
      grid = r['grid'] as bool;
      shortcutSupported = r['shortcutSupported'] as bool;
      version = r['version'] as String;
      settings = EmulatorSettings.fromMap(r['settings'] as Map<Object?, Object?>);
      final list = r['apps'] as List<Object?>?;
      if (list != null) _setApps(list);
    } on MissingPluginException {
      // Running without the host (flutter run on its own): show the empty state.
      loaded = true;
    } catch (e, st) {
      debugPrint('Bridge init failed: $e\n$st');
      loaded = true;
    }
    notifyListeners();
  }

  void _setApps(List<Object?> list) {
    apps = list.map((e) => MidletApp.fromMap(e as Map<Object?, Object?>)).toList(growable: false);
    loaded = true;
  }

  /// Localized string from the Android resources, [fallback] if the host didn't send it.
  String s(String key, [String? fallback]) => _strings[key] ?? fallback ?? key;

  int get sortIndex => sort & 0x7FFFFFFF;
  bool get sortDescending => sort < 0 || sort & 0x80000000 != 0;

  Future<T?> _call<T>(String method, [Object? args]) async {
    try {
      return await _channel.invokeMethod<T>(method, args);
    } on MissingPluginException {
      return null;
    }
  }

  void launch(MidletApp a) => _call('launch', {'id': a.id});
  void openSettings(MidletApp a) => _call('settings', {'id': a.id});
  void rename(MidletApp a, String title) => _call('rename', {'id': a.id, 'title': title});
  void delete(MidletApp a) => _call('delete', {'id': a.id});
  void reinstall(MidletApp a) => _call('reinstall', {'id': a.id});
  void addShortcut(MidletApp a) => _call('shortcut', {'id': a.id});
  void install() => _call('install');
  void setSort(int index) => _call('setSort', {'index': index});
  void open(String screen) => _call('open', {'screen': screen});
  Future<bool> saveLog() async => (await _call<bool>('saveLog')) ?? false;
  void exit() => _call('exit');
  void pickEmulatorDir() => _call('pickEmulatorDir');
  void setLanguage(String tag) => _call('setLanguage', {'tag': tag});

  /// Saved in Java; the change comes back as a 'settings' message. Updated here
  /// too so the switch moves at once.
  void setPref(String key, Object value) {
    settings?.values[key] = value;
    notifyListeners();
    _call('setPref', {'key': key, 'value': value});
  }

  void setGrid(bool value) {
    grid = value;
    notifyListeners();
    _call('setGrid', {'grid': value});
  }
}
