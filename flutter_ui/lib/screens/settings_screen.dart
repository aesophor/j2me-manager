import 'package:flutter/material.dart';

import '../bridge.dart';
import '../widgets/settings_tile.dart';
import 'backup_screen.dart';
import 'profiles_screen.dart';

/// App Settings (was SettingsActivity + res/xml/preferences.xml).
class SettingsScreen extends StatelessWidget {
  final Bridge bridge;
  const SettingsScreen({super.key, required this.bridge});

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: bridge,
      builder: (context, _) {
        final b = bridge;
        final st = b.settings;
        return Scaffold(
          appBar: AppBar(title: Text(b.s('action_settings'))),
          body: st == null
              ? const SizedBox.shrink()
              : SafeArea(
                  top: false,
                  child: ListView(
                    padding: const EdgeInsets.fromLTRB(16, 0, 16, 16),
                    children: [
                      SectionHeader(b.s('appearance', 'Appearance')),
                      _choice(
                        context,
                        st,
                        icon: Icons.palette_outlined,
                        title: b.s('pref_theme_title'),
                        entries: st.themeEntries,
                        values: st.themeValues,
                        current: st.str('pref_theme'),
                        onPick: (v) => b.setPref('pref_theme', v),
                        autofocus: true,
                      ),
                      _choice(
                        context,
                        st,
                        icon: Icons.translate_rounded,
                        title: b.s('pref_language'),
                        entries: st.languageNames,
                        values: st.languageTags,
                        current: st.language,
                        onPick: b.setLanguage,
                      ),
                      _switch(
                        Icons.contrast_rounded,
                        'pref_black_background',
                        b.s('pref_black_background_title'),
                        b.s('pref_black_background_summary'),
                      ),
                      SectionHeader(b.s('display', 'Game screen')),
                      _switch(
                        Icons.web_asset_rounded,
                        'pref_actionbar_switch',
                        b.s('pref_enable_actionbar_title'),
                        b.s('pref_enable_actionbar_summary'),
                      ),
                      _switch(
                        Icons.signal_cellular_alt_rounded,
                        'pref_statusbar_switch',
                        b.s('pref_enable_statusbar_title'),
                        b.s('pref_enable_actionbar_summary'),
                      ),
                      if (st.showCutout)
                        _switch(Icons.crop_free_rounded, 'pref_add_cutout_area', b.s('pref_add_cutout_area_title')),
                      _switch(Icons.light_mode_outlined, 'pref_wakelock_switch', b.s('pref_wakelock_title')),
                      _switch(
                        Icons.screenshot_outlined,
                        'pref_screenshot_switch',
                        b.s('pref_screenshot_title'),
                        b.s('pref_screenshot_summary'),
                      ),
                      _switch(Icons.vibration_rounded, 'pref_vibration_switch', b.s('pref_vibration_title')),
                      SectionHeader(b.s('storage', 'Storage')),
                      SettingsTile(
                        icon: Icons.tune_rounded,
                        title: b.s('profiles'),
                        trailing: const _Chevron(),
                        onTap: () => _push(context, const ProfilesScreen()),
                      ),
                      SettingsTile(
                        icon: Icons.folder_outlined,
                        title: b.s('pref_emulator_dir'),
                        subtitle: st.emulatorDir,
                        trailing: const _Chevron(),
                        onTap: b.pickEmulatorDir,
                      ),
                      SettingsTile(
                        icon: Icons.settings_backup_restore_rounded,
                        title: b.s('pref_backup'),
                        subtitle: b.s('pref_backup_summary'),
                        trailing: const _Chevron(),
                        onTap: () => _push(context, const BackupScreen()),
                      ),
                      SectionHeader(b.s('pref_category_experimental')),
                      _switch(
                        Icons.message_outlined,
                        'micro3d_using_message',
                        b.s('pref_mascot_title'),
                        b.s('pref_mascot_summary'),
                      ),
                    ],
                  ),
                ),
        );
      },
    );
  }

  static void _push(BuildContext context, Widget page) =>
      Navigator.of(context).push(MaterialPageRoute<void>(builder: (_) => page));

  Widget _switch(IconData icon, String key, String title, [String? subtitle]) {
    final on = bridge.settings!.flag(key);
    return SettingsTile(icon: icon, title: title, subtitle: subtitle, value: on, onTap: () => bridge.setPref(key, !on));
  }

  Widget _choice(
    BuildContext context,
    EmulatorSettings st, {
    required IconData icon,
    required String title,
    required List<String> entries,
    required List<String> values,
    required String current,
    required void Function(String) onPick,
    bool autofocus = false,
  }) {
    final index = values.indexOf(current);
    return SettingsTile(
      icon: icon,
      title: title,
      subtitle: index >= 0 && index < entries.length ? entries[index] : current,
      trailing: const _Chevron(),
      autofocus: autofocus,
      onTap: () async {
        final picked = await showChoiceDialog(context, title: title, entries: entries, selected: index);
        if (picked != null && picked != index) onPick(values[picked]);
      },
    );
  }
}

class _Chevron extends StatelessWidget {
  const _Chevron();

  @override
  Widget build(BuildContext context) =>
      Icon(Icons.chevron_right_rounded, color: Theme.of(context).colorScheme.onSurface.withAlpha(100), size: 22);
}
