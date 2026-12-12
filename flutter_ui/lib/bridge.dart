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

  Bridge() {
    _channel.setMethodCallHandler((call) async {
      if (call.method == 'apps') {
        _setApps(call.arguments as List<Object?>);
        notifyListeners();
      } else if (call.method == 'sort') {
        sort = call.arguments as int;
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
      final list = r['apps'] as List<Object?>?;
      if (list != null) _setApps(list);
    } on MissingPluginException {
      // Running without the host (flutter run on its own): show the empty state.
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

  void setGrid(bool value) {
    grid = value;
    notifyListeners();
    _call('setGrid', {'grid': value});
  }
}
