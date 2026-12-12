import 'package:flutter/material.dart';

import '../bridge.dart';
import '../screens/info_screens.dart';
import '../screens/profiles_screen.dart';
import '../screens/screens_bridge.dart';
import '../screens/settings_screen.dart';

/// Side drawer in nfile's layout: big title, small caps section labels, rounded rows.
class AppDrawer extends StatelessWidget {
  final Bridge bridge;
  final VoidCallback onSaveLog;
  const AppDrawer({super.key, required this.bridge, required this.onSaveLog});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final navigator = Navigator.of(context);
    void push(Widget page) => navigator.push(MaterialPageRoute<void>(builder: (_) => page));
    void go(VoidCallback action) {
      Navigator.of(context).pop();
      action();
    }

    return Drawer(
      width: 290,
      child: SafeArea(
        child: Column(
          children: [
            Expanded(
              child: ListView(
                padding: EdgeInsets.zero,
                children: [
                  Padding(
                    padding: const EdgeInsets.fromLTRB(28, 18, 16, 10),
                    child: Text(
                      'J2ME Manager',
                      style: TextStyle(
                        fontSize: 22,
                        fontWeight: FontWeight.w700,
                        color: theme.colorScheme.onSurface.withAlpha(230),
                      ),
                    ),
                  ),
                  const _Section('Library'),
                  _Row(
                    icon: Icons.videogame_asset_outlined,
                    label: 'Games',
                    selected: true,
                    onTap: () => Navigator.pop(context),
                  ),
                  _Row(
                    icon: Icons.tune_rounded,
                    label: bridge.s('profiles'),
                    onTap: () => go(() => push(const ProfilesScreen())),
                  ),
                  _Row(icon: Icons.add_rounded, label: bridge.s('install', 'Install'), onTap: () => go(bridge.install)),
                  const Padding(
                    padding: EdgeInsets.symmetric(horizontal: 26, vertical: 8),
                    child: Divider(radius: BorderRadius.all(Radius.circular(4))),
                  ),
                  const _Section('Emulator'),
                  _Row(
                    icon: Icons.settings_outlined,
                    label: bridge.s('action_settings'),
                    onTap: () => go(
                      () => Navigator.of(
                        context,
                      ).push(MaterialPageRoute<void>(builder: (_) => SettingsScreen(bridge: bridge))),
                    ),
                  ),
                  _Row(
                    icon: Icons.help_outline_rounded,
                    label: bridge.s('help'),
                    onTap: () => go(() => push(TextScreen(titleKey: 'help', load: ScreensBridge.instance.help))),
                  ),
                  _Row(
                    icon: Icons.info_outline_rounded,
                    label: bridge.s('about'),
                    onTap: () => go(() => push(const AboutScreen())),
                  ),
                  _Row(icon: Icons.bug_report_outlined, label: bridge.s('save_log'), onTap: () => go(onSaveLog)),
                  _Row(icon: Icons.logout_rounded, label: bridge.s('exit'), onTap: () => go(bridge.exit)),
                ],
              ),
            ),
            Padding(
              padding: const EdgeInsets.symmetric(vertical: 12),
              child: Text(
                'J2ME Manager ${bridge.version}',
                style: TextStyle(
                  fontSize: 11.5,
                  fontWeight: FontWeight.w600,
                  color: theme.colorScheme.onSurface.withAlpha(100),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _Section extends StatelessWidget {
  final String label;
  const _Section(this.label);

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.only(left: 26, top: 12, bottom: 8),
    child: Text(
      label.toUpperCase(),
      style: TextStyle(
        fontSize: 11,
        fontWeight: FontWeight.w700,
        letterSpacing: 1.0,
        color: Theme.of(context).colorScheme.primary.withAlpha(200),
      ),
    ),
  );
}

class _Row extends StatelessWidget {
  final IconData icon;
  final String label;
  final bool selected;
  final VoidCallback onTap;
  const _Row({required this.icon, required this.label, required this.onTap, this.selected = false});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final fg = selected ? theme.colorScheme.primary : theme.colorScheme.onSurface.withAlpha(230);
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 2),
      child: Material(
        color: selected ? theme.colorScheme.primary.withAlpha(38) : Colors.transparent,
        borderRadius: BorderRadius.circular(16),
        child: InkWell(
          borderRadius: BorderRadius.circular(16),
          onTap: onTap,
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 12),
            child: Row(
              children: [
                Icon(icon, size: 22, color: selected ? fg : null),
                const SizedBox(width: 20),
                Expanded(
                  child: Text(
                    label,
                    style: TextStyle(fontSize: 15, fontWeight: selected ? FontWeight.bold : FontWeight.w600, color: fg),
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
