import 'package:flutter/material.dart';

/// Colors, shapes and type taken from nfile (q25/file-manager, lib/core/theme.dart)
/// so the two apps look like one family.
class AppTheme {
  static const Color seedColor = Color(0xFF369FE7);
  static final _buttonShape = RoundedRectangleBorder(borderRadius: BorderRadius.circular(12));

  static ThemeData build({required bool light, bool pitchBlack = false}) {
    final brightness = light ? Brightness.light : Brightness.dark;
    final colorScheme = ColorScheme.fromSeed(
      seedColor: seedColor,
      brightness: brightness,
      contrastLevel: 0.05,
      dynamicSchemeVariant: DynamicSchemeVariant.fidelity,
    ).copyWith(primary: seedColor);

    final primary = colorScheme.primary;
    final pitchGrey = pitchBlack ? const Color.fromARGB(255, 20, 20, 20) : const Color.fromARGB(255, 35, 35, 35);
    final black = pitchBlack && !light ? Colors.black : null;
    Color tint(int a) => primary.withAlpha((a * (pitchBlack ? 0.1 : 0.8)).round());

    final cardColor = Color.alphaBlend(tint(35), light ? Colors.white : pitchGrey);
    final iconColor = light ? const Color.fromARGB(200, 40, 40, 40) : const Color.fromARGB(200, 233, 233, 233);

    return ThemeData(
      brightness: brightness,
      useMaterial3: true,
      colorScheme: black == null ? colorScheme : colorScheme.copyWith(surface: Colors.black),
      fontFamilyFallback: const ['sans-serif', 'Roboto'],
      scaffoldBackgroundColor: black ?? (light ? Color.alphaBlend(primary.withAlpha(10), Colors.white) : null),
      splashColor: Colors.transparent,
      highlightColor: light ? Colors.black.withAlpha(20) : Colors.white.withAlpha(10),
      focusColor: primary.withAlpha(40),
      applyElevationOverlayColor: false,
      appBarTheme: AppBarTheme(
        elevation: 0,
        scrolledUnderElevation: 0,
        surfaceTintColor: Colors.transparent,
        backgroundColor: black ?? (light ? Color.alphaBlend(primary.withAlpha(25), Colors.white) : null),
        actionsIconTheme: IconThemeData(color: iconColor),
        iconTheme: IconThemeData(color: iconColor),
        titleTextStyle: TextStyle(
          color: light ? Colors.black.withAlpha(160) : Colors.white.withAlpha(210),
          fontSize: 20,
          fontWeight: FontWeight.w600,
        ),
      ),
      iconTheme: IconThemeData(color: iconColor),
      dividerTheme: const DividerThemeData(thickness: 4, indent: 0, endIndent: 0),
      cardColor: cardColor,
      dialogTheme: DialogThemeData(
        surfaceTintColor: Colors.transparent,
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(36)),
        backgroundColor: light
            ? Color.alphaBlend(tint(60), Colors.white)
            : Color.alphaBlend(tint(20), black ?? const Color.fromARGB(255, 12, 12, 12)),
      ),
      popupMenuTheme: PopupMenuThemeData(
        surfaceTintColor: Colors.transparent,
        elevation: ContextMenu.elevation,
        shape: ContextMenu.shape,
        position: ContextMenu.position,
        color: light
            ? Color.alphaBlend(cardColor.withAlpha(180), Colors.white)
            : Color.alphaBlend(cardColor.withAlpha(180), Colors.black),
      ),
      drawerTheme: DrawerThemeData(
        shape: const RoundedRectangleBorder(
          borderRadius: BorderRadius.only(topRight: Radius.circular(28), bottomRight: Radius.circular(28)),
        ),
        backgroundColor: light ? null : (black ?? colorScheme.surfaceContainerLow),
      ),
      snackBarTheme: const SnackBarThemeData(
        behavior: SnackBarBehavior.floating,
        dismissDirection: DismissDirection.horizontal,
      ),
      // Outlined, no fill, label on the border: nfile's fields (Create Archive dialog)
      inputDecorationTheme: InputDecorationTheme(
        filled: false,
        border: OutlineInputBorder(borderRadius: BorderRadius.circular(12)),
        enabledBorder: OutlineInputBorder(
          borderRadius: BorderRadius.circular(12),
          borderSide: BorderSide(color: colorScheme.outline),
        ),
        focusedBorder: OutlineInputBorder(
          borderRadius: BorderRadius.circular(12),
          borderSide: BorderSide(color: primary, width: 2),
        ),
        contentPadding: const EdgeInsets.symmetric(horizontal: 16, vertical: 14),
      ),
      filledButtonTheme: FilledButtonThemeData(style: FilledButton.styleFrom(shape: _buttonShape)),
      elevatedButtonTheme: ElevatedButtonThemeData(style: ElevatedButton.styleFrom(shape: _buttonShape)),
      outlinedButtonTheme: OutlinedButtonThemeData(style: OutlinedButton.styleFrom(shape: _buttonShape)),
      textButtonTheme: TextButtonThemeData(style: TextButton.styleFrom(shape: _buttonShape)),
    );
  }
}

/// One look for every popup menu (nfile's ContextMenu).
abstract final class ContextMenu {
  static const double itemHeight = 40;
  static const double elevation = 8;
  static const double iconSize = 20;
  static const double iconGap = 12;
  static const ShapeBorder shape = RoundedRectangleBorder(borderRadius: BorderRadius.all(Radius.circular(16)));
  static const PopupMenuPosition position = PopupMenuPosition.under;
  static const TextStyle labelStyle = TextStyle(fontWeight: FontWeight.w500);
  static const Color destructiveColor = Colors.redAccent;

  static PopupMenuItem<T> item<T>(T value, IconData icon, String label, {Color? color}) => PopupMenuItem<T>(
    height: itemHeight,
    value: value,
    child: Row(
      children: [
        Icon(icon, size: iconSize, color: color),
        const SizedBox(width: iconGap),
        Flexible(
          child: Text(label, style: labelStyle.copyWith(color: color)),
        ),
      ],
    ),
  );

  static PopupMenuItem<T> destructive<T>(T value, IconData icon, String label) =>
      item(value, icon, label, color: destructiveColor);

  /// Check mark in front when [checked]; [trailing] after the label (sort direction).
  static PopupMenuItem<T> checked<T>(T value, String label, {required bool checked, IconData? trailing}) =>
      PopupMenuItem<T>(
        height: itemHeight,
        value: value,
        child: Builder(
          builder: (context) {
            final primary = Theme.of(context).colorScheme.primary;
            return Row(
              children: [
                SizedBox(
                  width: 24,
                  child: checked ? Icon(Icons.check, size: iconSize, color: primary) : null,
                ),
                const SizedBox(width: iconGap),
                Flexible(child: Text(label, style: labelStyle)),
                if (trailing != null) ...[const SizedBox(width: 8), Icon(trailing, size: 16, color: primary)],
              ],
            );
          },
        ),
      );
}
