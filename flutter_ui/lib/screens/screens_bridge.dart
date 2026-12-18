import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

/// One profile folder, as listed by ScreensChannel.java.
class ProfileItem {
  final String name;

  /// Name with the "(default)" mark when it is the default profile.
  final String label;
  final bool isDefault;

  /// Has a config file: can be opened for editing and made the default.
  final bool editable;

  ProfileItem.fromMap(Map<Object?, Object?> m)
    : name = m['name'] as String,
      label = (m['label'] as String?) ?? m['name'] as String,
      isDefault = (m['default'] as bool?) ?? false,
      editable = (m['editable'] as bool?) ?? false;
}

/// A piece of styled text converted from the HTML resources in Java.
class TextRun {
  final String text;
  final bool bold;
  final bool italic;
  final String? url;
  final double scale;

  TextRun.fromMap(Map<Object?, Object?> m)
    : text = (m['t'] as String?) ?? '',
      bold = (m['b'] as bool?) ?? false,
      italic = (m['i'] as bool?) ?? false,
      url = m['u'] as String?,
      scale = (m['s'] as num?)?.toDouble() ?? 1;

  static List<TextRun> list(Object? l) =>
      ((l as List<Object?>?) ?? const []).map((e) => TextRun.fromMap(e as Map<Object?, Object?>)).toList();
}

class AboutLink {
  final String label;
  final String text;
  final String url;
  AboutLink.fromMap(Map<Object?, Object?> m)
    : label = m['label'] as String,
      text = m['text'] as String,
      url = m['url'] as String;
}

class AboutInfo {
  final String version;
  final Uint8List? icon;
  final List<TextRun> description;
  final List<AboutLink> links;
  final String copyright;

  AboutInfo.fromMap(Map<Object?, Object?> m)
    : version = (m['version'] as String?) ?? '',
      icon = m['icon'] as Uint8List?,
      description = TextRun.list(m['description']),
      links = ((m['links'] as List<Object?>?) ?? const [])
          .map((e) => AboutLink.fromMap(e as Map<Object?, Object?>))
          .toList(),
      copyright = (m['copyright'] as String?) ?? '';
}

/// The 'j2me/screens' channel (ScreensChannel.java) behind the Profiles, Backup, About,
/// Help and Licenses pages. Profiles, backups and texts stay in Java; this only asks for them.
class ScreensBridge extends ChangeNotifier {
  static final ScreensBridge instance = ScreensBridge._();
  static const _channel = MethodChannel('j2me/screens');

  Map<String, String> _strings = const {};

  /// Bumped when the user comes back from editing a profile: the list is read again.
  int profilesVersion = 0;

  /// Progress of the running export/import, 0..100.
  final ValueNotifier<int> backupProgress = ValueNotifier(0);

  ScreensBridge._() {
    _channel.setMethodCallHandler((call) async {
      if (call.method == 'profilesChanged') {
        profilesVersion++;
        notifyListeners();
      } else if (call.method == 'backupProgress') {
        backupProgress.value = call.arguments as int;
      }
      return null;
    });
  }

  Future<T?> _call<T>(String method, [Object? args]) async {
    try {
      return await _channel.invokeMethod<T>(method, args);
    } on MissingPluginException {
      return null;
    }
  }

  /// Fetched each time a page opens, so a language change shows up.
  Future<void> loadStrings() async {
    final m = await _call<Map<Object?, Object?>>('strings');
    if (m != null) {
      _strings = m.cast<String, String>();
      notifyListeners();
    }
  }

  String s(String key, [String? fallback]) => _strings[key] ?? fallback ?? key;

  Future<List<ProfileItem>> profiles() async {
    final l = await _call<List<Object?>>('profiles');
    return (l ?? const []).map((e) => ProfileItem.fromMap(e as Map<Object?, Object?>)).toList();
  }

  /// Error text, or null when the name was taken and ConfigActivity opened for the new profile.
  Future<String?> addProfile(String name) => _call<String>('profileAdd', {'name': name});
  Future<String?> renameProfile(String name, String newName) =>
      _call<String>('profileRename', {'name': name, 'newName': newName});
  Future<void> deleteProfile(String name) => _call<void>('profileDelete', {'name': name});
  Future<void> setDefaultProfile(String name, bool isDefault) =>
      _call<void>('profileSetDefault', {'name': name, 'default': isDefault});
  Future<void> editProfile(String name) => _call<void>('profileEdit', {'name': name});

  /// Opens the system file picker; true once a file was chosen.
  Future<bool> backupPick({required bool import}) async =>
      (await _call<bool>('backupPick', {'op': import ? 'import' : 'export'})) ?? false;

  /// Exports to / imports from the picked file. True on success, false on failure,
  /// null after a finished import (Java restarts the app) or with no activity attached.
  Future<bool?> backupRun({required bool import}) {
    backupProgress.value = 0;
    return _call<bool>('backupRun', {'op': import ? 'import' : 'export'});
  }

  Future<AboutInfo?> about() async {
    final m = await _call<Map<Object?, Object?>>('about');
    return m == null ? null : AboutInfo.fromMap(m);
  }

  Future<List<TextRun>> help() async => TextRun.list(await _call<List<Object?>>('help'));
  Future<List<TextRun>> licenses() async => TextRun.list(await _call<List<Object?>>('licenses'));

  /// Opened by an Android app (Intent.ACTION_VIEW); false if none can.
  Future<bool> openUrl(String url) async => (await _call<bool>('openUrl', {'url': url})) ?? false;

  /// Android's share sheet with [text]; false if no app can take it.
  Future<bool> share(String text) async => (await _call<bool>('share', {'text': text})) ?? false;
}
