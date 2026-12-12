import 'package:flutter/material.dart';

import '../theme.dart';

/// nfile's settings row: tinted icon tile, bold title, muted subtitle, optional switch.
class SettingsTile extends StatelessWidget {
  final IconData icon;
  final String title;
  final String? subtitle;
  final VoidCallback? onTap;
  final Widget? trailing;

  /// On/off setting: a switch showing this value, toggled by [onTap].
  final bool? value;
  final bool autofocus;

  /// [trailing] holds its own buttons: it sits beside the row instead of inside it, so taps and
  /// the D-pad (Right from the row) reach them. Inside the row only Tab could get there.
  final bool interactiveTrailing;

  const SettingsTile({
    super.key,
    required this.icon,
    required this.title,
    this.subtitle,
    this.onTap,
    this.trailing,
    this.value,
    this.autofocus = false,
    this.interactiveTrailing = false,
  });

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final trailing = value == null
        ? this.trailing
        // The row toggles it: keep the switch from being a second D-pad stop
        : ExcludeFocus(
            child: Transform.scale(
              scale: 0.85,
              child: Switch(value: value!, onChanged: onTap == null ? null : (_) => onTap!()),
            ),
          );
    final beside = interactiveTrailing ? trailing : null;
    final tile = ListTile(
      autofocus: autofocus,
      contentPadding: const EdgeInsets.symmetric(horizontal: 14),
      visualDensity: const VisualDensity(vertical: -1),
      // A row without a subtitle is as tall as one with a one-line subtitle
      minTileHeight: 68,
      leading: Container(
        padding: const EdgeInsets.all(8),
        decoration: BoxDecoration(
          color: theme.colorScheme.primary.withAlpha(26),
          borderRadius: BorderRadius.circular(12),
        ),
        child: Icon(icon, color: theme.colorScheme.primary, size: 22),
      ),
      title: Text(title, style: const TextStyle(fontWeight: FontWeight.w600, fontSize: 16)),
      subtitle: subtitle == null || subtitle!.isEmpty
          ? null
          : Text(subtitle!, style: TextStyle(fontSize: 13, color: theme.colorScheme.onSurface.withAlpha(153))),
      trailing: trailing == null || beside != null ? null : IgnorePointer(child: trailing),
      onTap: onTap,
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(16)),
    );
    return Card(
      elevation: 0,
      margin: const EdgeInsets.symmetric(vertical: 3),
      color: theme.colorScheme.surface.withAlpha(128),
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(16),
        side: BorderSide(color: theme.colorScheme.outline.withAlpha(26)),
      ),
      child: beside == null
          ? tile
          : Row(
              children: [
                Expanded(child: tile),
                Padding(padding: const EdgeInsets.only(right: 6), child: beside),
              ],
            ),
    );
  }
}

/// Small caps section label (nfile's _buildSectionHeader).
class SectionHeader extends StatelessWidget {
  final String title;
  const SectionHeader(this.title, {super.key});

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.only(left: 8, bottom: 8, top: 16),
    child: Text(
      title.toUpperCase(),
      style: TextStyle(
        color: Theme.of(context).colorScheme.primary.withAlpha(204),
        fontSize: 12,
        fontWeight: FontWeight.bold,
        letterSpacing: 1.2,
      ),
    ),
  );
}

/// One-of-many picker as a dialog of check-marked rows; returns the chosen index.
Future<int?> showChoiceDialog(
  BuildContext context, {
  required String title,
  required List<String> entries,
  required int selected,
}) {
  return showDialog<int>(
    context: context,
    builder: (ctx) {
      final primary = Theme.of(ctx).colorScheme.primary;
      return AlertDialog(
        title: Text(title),
        contentPadding: const EdgeInsets.fromLTRB(12, 16, 12, 16),
        content: SizedBox(
          width: double.maxFinite,
          child: ListView.builder(
            shrinkWrap: true,
            itemCount: entries.length,
            itemBuilder: (_, i) => ListTile(
              autofocus: i == selected,
              shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
              leading: SizedBox(
                width: 24,
                child: i == selected ? Icon(Icons.check, size: ContextMenu.iconSize, color: primary) : null,
              ),
              title: Text(
                entries[i],
                style: TextStyle(
                  fontWeight: i == selected ? FontWeight.w700 : FontWeight.w500,
                  color: i == selected ? primary : null,
                ),
              ),
              onTap: () => Navigator.pop(ctx, i),
            ),
          ),
        ),
      );
    },
  );
}
