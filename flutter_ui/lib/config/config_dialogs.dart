import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../theme.dart';
import 'config_bridge.dart';
import 'dpad.dart';

void toast(BuildContext context, String msg) {
  ScaffoldMessenger.of(context)
    ..hideCurrentSnackBar()
    ..showSnackBar(SnackBar(content: Text(msg)));
}

Widget _actions(BuildContext ctx, ConfigBridge b, VoidCallback onOk, {String? okLabel}) => Row(
  mainAxisAlignment: MainAxisAlignment.end,
  children: [
    TextButton(onPressed: () => Navigator.pop(ctx), child: Text(b.s('cancel', 'Cancel'))),
    const SizedBox(width: 8),
    FilledButton(onPressed: onOk, child: Text(okLabel ?? b.s('ok', 'OK'))),
  ],
);

/// Whole number entry; empty input returns [emptyValue] (e.g. 0 for "unlimited").
Future<int?> showNumberDialog(
  BuildContext context,
  ConfigBridge b, {
  required String title,
  required int value,
  String? hint,
  String? suffix,
  int max = 99999,
  int? emptyValue,
}) {
  final ctl = TextEditingController(text: value == 0 && emptyValue != null ? '' : '$value');
  ctl.selection = TextSelection(baseOffset: 0, extentOffset: ctl.text.length);
  return showDialog<int>(
    context: context,
    builder: (ctx) {
      void done() {
        final t = ctl.text.trim();
        if (t.isEmpty) {
          Navigator.pop(ctx, emptyValue);
          return;
        }
        final v = int.tryParse(t);
        if (v != null) Navigator.pop(ctx, v.clamp(0, max));
      }

      return AlertDialog(
        title: Text(title),
        content: DpadField(
          controller: ctl,
          child: TextField(
            controller: ctl,
            autofocus: true,
            keyboardType: TextInputType.number,
            inputFormatters: [FilteringTextInputFormatter.digitsOnly],
            decoration: InputDecoration(hintText: hint, suffixText: suffix),
            onSubmitted: (_) => done(),
          ),
        ),
        actions: [_actions(ctx, b, done)],
      );
    },
  );
}

String hex6(int color) => (color & 0xFFFFFF).toRadixString(16).padLeft(6, '0').toUpperCase();

/// RGB color picker (replaces AmbilWarna): sliders, hex field and a few swatches.
Future<int?> showColorDialog(BuildContext context, ConfigBridge b, {required String title, required int color}) {
  return showDialog<int>(
    context: context,
    builder: (ctx) => _ColorDialog(b: b, title: title, color: color & 0xFFFFFF),
  );
}

class _ColorDialog extends StatefulWidget {
  final ConfigBridge b;
  final String title;
  final int color;
  const _ColorDialog({required this.b, required this.title, required this.color});

  @override
  State<_ColorDialog> createState() => _ColorDialogState();
}

class _ColorDialogState extends State<_ColorDialog> {
  late int _c = widget.color;
  late final _hex = TextEditingController(text: hex6(widget.color));

  static const _swatches = [
    0x000000,
    0xFFFFFF,
    0xD0D0D0,
    0x808080,
    0x000080,
    0x369FE7,
    0xE53935,
    0x43A047,
    0xFDD835,
    0xFB8C00,
  ];

  void _setColor(int c, {bool fromHex = false}) {
    setState(() => _c = c & 0xFFFFFF);
    if (!fromHex) _hex.text = hex6(_c);
  }

  Widget _slider(String label, int shift, Color color, {bool autofocus = false}) {
    final v = (_c >> shift) & 0xFF;
    return Row(
      children: [
        SizedBox(
          width: 20,
          child: Text(label, style: const TextStyle(fontWeight: FontWeight.w700)),
        ),
        Expanded(
          child: DpadSlider(
            Slider(
              value: v.toDouble(),
              max: 255,
              autofocus: autofocus,
              activeColor: color,
              onChanged: (x) => _setColor((_c & ~(0xFF << shift)) | (x.round() << shift)),
            ),
          ),
        ),
        SizedBox(width: 32, child: Text('$v', textAlign: TextAlign.end)),
      ],
    );
  }

  @override
  Widget build(BuildContext context) {
    final b = widget.b;
    return AlertDialog(
      title: Text(widget.title),
      content: SizedBox(
        width: 320,
        child: SingleChildScrollView(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              Row(
                children: [
                  Container(
                    width: 52,
                    height: 52,
                    decoration: BoxDecoration(
                      color: Color(0xFF000000 | _c),
                      borderRadius: BorderRadius.circular(14),
                      border: Border.all(color: Theme.of(context).dividerColor.withAlpha(60)),
                    ),
                  ),
                  const SizedBox(width: 16),
                  Expanded(
                    child: DpadField(
                      controller: _hex,
                      child: TextField(
                        controller: _hex,
                        decoration: const InputDecoration(prefixText: '#'),
                        inputFormatters: [
                          FilteringTextInputFormatter.allow(RegExp('[0-9a-fA-F]')),
                          LengthLimitingTextInputFormatter(6),
                        ],
                        onChanged: (t) {
                          final v = int.tryParse(t, radix: 16);
                          if (v != null && t.length == 6) _setColor(v, fromHex: true);
                        },
                      ),
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 8),
              // Sliders first for the D-pad: the hex field would grab the letter keys
              _slider('R', 16, Colors.red, autofocus: true),
              _slider('G', 8, Colors.green),
              _slider('B', 0, Colors.blue),
              const SizedBox(height: 8),
              Wrap(
                spacing: 8,
                runSpacing: 8,
                children: [
                  for (final s in _swatches)
                    InkWell(
                      borderRadius: BorderRadius.circular(10),
                      onTap: () => _setColor(s),
                      child: Container(
                        width: 28,
                        height: 28,
                        decoration: BoxDecoration(
                          color: Color(0xFF000000 | s),
                          borderRadius: BorderRadius.circular(10),
                          border: Border.all(
                            color: s == _c
                                ? Theme.of(context).colorScheme.primary
                                : Theme.of(context).dividerColor.withAlpha(60),
                            width: s == _c ? 2 : 1,
                          ),
                        ),
                      ),
                    ),
                ],
              ),
            ],
          ),
        ),
      ),
      actions: [_actions(context, b, () => Navigator.pop(context, _c))],
    );
  }
}

/// Small / medium / large font sizes with the old preset list.
Future<List<int>?> showFontSizesDialog(BuildContext context, ConfigBridge b) {
  final keys = ['FontSizeSmall', 'FontSizeMedium', 'FontSizeLarge'];
  final labels = [b.s('PREF_FONT_SMALL'), b.s('PREF_FONT_MEDIUM'), b.s('PREF_FONT_LARGE')];
  final ctls = [for (final k in keys) TextEditingController(text: '${b.i(k)}')];
  return showDialog<List<int>>(
    context: context,
    builder: (ctx) => AlertDialog(
      title: Text(b.s('PREF_FONT_OPTIONS')),
      content: SizedBox(
        width: 360,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                for (var i = 0; i < 3; i++) ...[
                  if (i > 0) const SizedBox(width: 8),
                  Expanded(
                    child: DpadField(
                      controller: ctls[i],
                      child: TextField(
                        controller: ctls[i],
                        autofocus: i == 0,
                        keyboardType: TextInputType.number,
                        inputFormatters: [FilteringTextInputFormatter.digitsOnly, LengthLimitingTextInputFormatter(3)],
                        decoration: InputDecoration(labelText: labels[i]),
                      ),
                    ),
                  ),
                ],
              ],
            ),
            const SizedBox(height: 16),
            Text(b.s('SIZE_PRESETS'), style: const TextStyle(fontWeight: FontWeight.w600)),
            const SizedBox(height: 8),
            Wrap(
              spacing: 8,
              runSpacing: 8,
              children: [
                for (final (title, sizes) in b.fontPresets)
                  ActionChip(
                    label: Text(title),
                    onPressed: () {
                      for (var i = 0; i < 3; i++) {
                        ctls[i].text = '${sizes[i]}';
                      }
                    },
                  ),
              ],
            ),
          ],
        ),
      ),
      actions: [
        _actions(ctx, b, () => Navigator.pop(ctx, [for (final c in ctls) int.tryParse(c.text.trim()) ?? 0])),
      ],
    ),
  );
}

/// Resolution presets: pick one; custom ones can be edited or deleted from their ⋮ button
/// (Right from the row), or with long-press, the Menu key or Shift/Alt+Enter on the row.
Future<(int, int)?> showPresetsDialog(BuildContext context, ConfigBridge b) {
  // Focus starts on the current resolution when it is in the list
  final current = b.presets.indexOf('${b.i('ScreenWidth')} x ${b.i('ScreenHeight')}');
  return showDialog<(int, int)>(
    context: context,
    builder: (ctx) => ListenableBuilder(
      listenable: b,
      builder: (ctx, _) => AlertDialog(
        title: Text(b.s('SIZE_PRESETS')),
        contentPadding: const EdgeInsets.fromLTRB(12, 16, 12, 8),
        content: SizedBox(
          width: double.maxFinite,
          child: ListView.builder(
            shrinkWrap: true,
            itemCount: b.presets.length,
            itemBuilder: (_, i) {
              final p = b.presets[i];
              final custom = b.customPresets.contains(p);
              final menu = GlobalKey<PopupMenuButtonState<int>>();
              final tile = ListTile(
                autofocus: i == (current < 0 ? 0 : current),
                shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
                leading: Icon(custom ? Icons.bookmark_rounded : Icons.aspect_ratio_rounded, size: 20),
                title: Text(p, style: const TextStyle(fontWeight: FontWeight.w600)),
                onTap: () => Navigator.pop(ctx, parseResolution(p)),
                onLongPress: custom ? () => menu.currentState?.showButtonMenu() : null,
              );
              if (!custom) return tile;
              // The button sits beside the row (not in its trailing slot) so Right reaches it
              return Row(
                children: [
                  Expanded(
                    child: Focus(
                      canRequestFocus: false,
                      skipTraversal: true,
                      onKeyEvent: (_, e) {
                        if (!isMenuKey(e)) return KeyEventResult.ignored;
                        menu.currentState?.showButtonMenu();
                        return KeyEventResult.handled;
                      },
                      child: tile,
                    ),
                  ),
                  PopupMenuButton<int>(
                    key: menu,
                    icon: const Icon(Icons.more_vert),
                    onSelected: (v) => v == 0 ? _editPreset(ctx, b, p) : _deletePreset(ctx, b, p),
                    itemBuilder: (_) => [
                      ContextMenu.item(0, Icons.edit_outlined, b.s('edit')),
                      ContextMenu.destructive(1, Icons.delete_outline_rounded, b.s('action_context_delete')),
                    ],
                  ),
                ],
              );
            },
          ),
        ),
        actions: [TextButton(onPressed: () => Navigator.pop(ctx), child: Text(b.s('cancel', 'Cancel')))],
      ),
    ),
  );
}

/// Menu key, or Shift/Alt + Enter / D-pad center: opens a row's context menu.
bool isMenuKey(KeyEvent e) {
  if (e is! KeyDownEvent) return false;
  if (e.logicalKey == LogicalKeyboardKey.contextMenu) return true;
  final enter =
      e.logicalKey == LogicalKeyboardKey.enter ||
      e.logicalKey == LogicalKeyboardKey.numpadEnter ||
      e.logicalKey == LogicalKeyboardKey.select;
  final kb = HardwareKeyboard.instance;
  return enter && (kb.isShiftPressed || kb.isAltPressed);
}

(int, int)? parseResolution(String p) {
  final parts = p.split('x');
  if (parts.length != 2) return null;
  final w = int.tryParse(parts[0].trim());
  final h = int.tryParse(parts[1].trim());
  return w == null || h == null ? null : (w, h);
}

Future<void> _editPreset(BuildContext context, ConfigBridge b, String preset) async {
  final cur = parseResolution(preset) ?? (0, 0);
  final w = TextEditingController(text: '${cur.$1}');
  final h = TextEditingController(text: '${cur.$2}');
  final res = await showDialog<String>(
    context: context,
    builder: (ctx) => AlertDialog(
      title: Text(b.s('edit_resolution_title')),
      content: _ResolutionFields(w: w, h: h, b: b),
      actions: [
        _actions(ctx, b, () => Navigator.pop(ctx, '${w.text.trim()} x ${h.text.trim()}'), okLabel: b.s('save')),
      ],
    ),
  );
  if (res == null || res == preset || !context.mounted) return;
  final status = await b.presetEdit(preset, res);
  if (status != 'ok' && context.mounted) {
    toast(context, status == 'exists' ? b.s('not_saved_exists') : b.s('error'));
  }
}

Future<void> _deletePreset(BuildContext context, ConfigBridge b, String preset) async {
  final ok = await showDialog<bool>(
    context: context,
    builder: (ctx) => AlertDialog(
      title: Text(b.s('delete_resolution_title')),
      content: Text(preset),
      actions: [
        TextButton(onPressed: () => Navigator.pop(ctx, false), child: Text(b.s('cancel', 'Cancel'))),
        FilledButton(
          style: FilledButton.styleFrom(backgroundColor: ContextMenu.destructiveColor, foregroundColor: Colors.white),
          onPressed: () => Navigator.pop(ctx, true),
          child: Text(b.s('action_context_delete')),
        ),
      ],
    ),
  );
  if (ok == true) await b.presetDelete(preset);
}

class _ResolutionFields extends StatelessWidget {
  final TextEditingController w, h;
  final ConfigBridge b;
  const _ResolutionFields({required this.w, required this.h, required this.b});

  @override
  Widget build(BuildContext context) => Row(
    children: [
      Expanded(
        child: DpadField(
          controller: w,
          child: TextField(
            controller: w,
            autofocus: true,
            keyboardType: TextInputType.number,
            inputFormatters: [FilteringTextInputFormatter.digitsOnly, LengthLimitingTextInputFormatter(4)],
            decoration: InputDecoration(labelText: b.s('PREF_WIDTH')),
          ),
        ),
      ),
      const Padding(
        padding: EdgeInsets.symmetric(horizontal: 10),
        child: Text('×', style: TextStyle(fontSize: 18)),
      ),
      Expanded(
        child: DpadField(
          controller: h,
          child: TextField(
            controller: h,
            keyboardType: TextInputType.number,
            inputFormatters: [FilteringTextInputFormatter.digitsOnly, LengthLimitingTextInputFormatter(4)],
            decoration: InputDecoration(labelText: b.s('PREF_HEIGHT')),
          ),
        ),
      ),
    ],
  );
}

/// Sliders for the selected shader's settings (was ShaderTuneDialog).
Future<void> showShaderTuneDialog(BuildContext context, ConfigBridge b) {
  final shader = b.shaders[b.shaderIndex];
  final values = List<double>.from(b.shaderValues ?? List.filled(4, 0));
  final first = shader.settings.indexWhere((st) => st != null);
  return showDialog<void>(
    context: context,
    builder: (ctx) => StatefulBuilder(
      builder: (ctx, setState) => AlertDialog(
        title: Text(shader.name),
        content: SizedBox(
          width: 360,
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              for (var i = 0; i < shader.settings.length; i++)
                if (shader.settings[i] case final st?) ...[
                  Row(
                    children: [
                      Expanded(
                        child: Text(st.name, style: const TextStyle(fontWeight: FontWeight.w600)),
                      ),
                      Text(_fmt(values[i], st.step)),
                    ],
                  ),
                  DpadSlider(
                    Slider(
                      value: values[i].clamp(st.min, st.max),
                      min: st.min,
                      max: st.max,
                      autofocus: i == first,
                      divisions: st.step > 0 && st.max > st.min
                          ? ((st.max - st.min) / st.step).round().clamp(1, 1000)
                          : null,
                      onChanged: (v) => setState(() => values[i] = v),
                    ),
                  ),
                ],
            ],
          ),
        ),
        actions: [
          Row(
            children: [
              TextButton(
                onPressed: () => setState(() {
                  for (var i = 0; i < shader.settings.length; i++) {
                    if (shader.settings[i] case final st?) values[i] = st.def;
                  }
                }),
                child: Text(b.s('reset', 'Reset')),
              ),
              const Spacer(),
              _actions(ctx, b, () {
                b.setShaderValues(values);
                Navigator.pop(ctx);
              }),
            ],
          ),
        ],
      ),
    ),
  );
}

String _fmt(double v, double step) {
  if (step >= 1) return v.round().toString();
  final digits = step <= 0 ? 2 : (step.toString().split('.').elementAtOrNull(1)?.length ?? 2).clamp(1, 4);
  return v.toStringAsFixed(digits);
}

/// Encoding list with a filter field (≈170 charsets).
Future<String?> showCharsetDialog(BuildContext context, ConfigBridge b) async {
  final all = await b.charsets();
  if (!context.mounted) return null;
  final search = TextEditingController();
  return showDialog<String>(
    context: context,
    builder: (ctx) {
      var filter = '';
      return StatefulBuilder(
        builder: (ctx, setState) {
          final list = all.where((c) => c.toLowerCase().contains(filter)).toList();
          return AlertDialog(
            title: Text(b.s('pref_encoding_title')),
            contentPadding: const EdgeInsets.fromLTRB(16, 16, 16, 8),
            content: SizedBox(
              width: double.maxFinite,
              height: 420,
              child: Column(
                children: [
                  DpadField(
                    controller: search,
                    child: TextField(
                      controller: search,
                      autofocus: true,
                      decoration: const InputDecoration(prefixIcon: Icon(Icons.search_rounded), hintText: 'UTF-8'),
                      onChanged: (t) => setState(() => filter = t.trim().toLowerCase()),
                      onSubmitted: (_) {
                        if (list.isNotEmpty) Navigator.pop(ctx, list.first);
                      },
                    ),
                  ),
                  const SizedBox(height: 8),
                  Expanded(
                    child: ListView.builder(
                      itemCount: list.length,
                      itemBuilder: (_, i) => ListTile(
                        dense: true,
                        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
                        title: Text(list[i], style: const TextStyle(fontWeight: FontWeight.w500)),
                        onTap: () => Navigator.pop(ctx, list[i]),
                      ),
                    ),
                  ),
                ],
              ),
            ),
            actions: [TextButton(onPressed: () => Navigator.pop(ctx), child: Text(b.s('cancel', 'Cancel')))],
          );
        },
      );
    },
  );
}

/// Load profile: pick a profile, then which parts to copy (was LoadProfileDialog).
Future<void> showLoadProfileDialog(BuildContext context, ConfigBridge b) async {
  final profiles = await b.profiles();
  if (!context.mounted) return;
  if (profiles.isEmpty) {
    toast(context, b.s('error'));
    return;
  }
  var sel = profiles.indexWhere((p) => p.isDefault).clamp(0, profiles.length - 1);
  var config = profiles[sel].hasConfig;
  var keyboard = profiles[sel].hasKeyboard;
  final ok = await showDialog<bool>(
    context: context,
    builder: (ctx) => StatefulBuilder(
      builder: (ctx, setState) {
        final p = profiles[sel];
        final both = p.hasConfig && p.hasKeyboard;
        final primary = Theme.of(ctx).colorScheme.primary;
        return AlertDialog(
          title: Text(b.s('load_profile')),
          contentPadding: const EdgeInsets.fromLTRB(12, 16, 12, 8),
          content: SizedBox(
            width: double.maxFinite,
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                Flexible(
                  child: ListView.builder(
                    shrinkWrap: true,
                    itemCount: profiles.length,
                    itemBuilder: (_, i) => ListTile(
                      autofocus: i == sel,
                      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
                      leading: SizedBox(
                        width: 24,
                        child: i == sel ? Icon(Icons.check, color: primary, size: 20) : null,
                      ),
                      title: Text(
                        profiles[i].name,
                        style: TextStyle(
                          fontWeight: i == sel ? FontWeight.w700 : FontWeight.w500,
                          color: i == sel ? primary : null,
                        ),
                      ),
                      trailing: profiles[i].isDefault ? const Icon(Icons.star_rounded, size: 18) : null,
                      onTap: () => setState(() {
                        sel = i;
                        config = profiles[i].hasConfig;
                        keyboard = profiles[i].hasKeyboard;
                      }),
                    ),
                  ),
                ),
                const Divider(height: 16, thickness: 1),
                CheckboxListTile(
                  dense: true,
                  value: config,
                  title: Text(b.s('action_settings')),
                  onChanged: both ? (v) => setState(() => config = v ?? false) : null,
                ),
                CheckboxListTile(
                  dense: true,
                  value: keyboard,
                  title: Text(b.s('PREF_VIRTUAL_KEYBOARD_OPTIONS')),
                  onChanged: both ? (v) => setState(() => keyboard = v ?? false) : null,
                ),
              ],
            ),
          ),
          actions: [_actions(ctx, b, () => Navigator.pop(ctx, true))],
        );
      },
    ),
  );
  if (ok != true || !context.mounted) return;
  final done = await b.loadProfile(profiles[sel].name, config: config, keyboard: keyboard);
  if (!done && context.mounted) toast(context, b.s('error'));
}

/// Save profile: name plus what to include (was SaveProfileDialog).
Future<void> showSaveProfileDialog(BuildContext context, ConfigBridge b) async {
  final name = TextEditingController();
  var config = true, keyboard = true, setDefault = false;
  final res = await showDialog<bool>(
    context: context,
    builder: (ctx) => StatefulBuilder(
      builder: (ctx, setState) => AlertDialog(
        title: Text(b.s('save_profile')),
        content: SizedBox(
          width: 360,
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              DpadField(
                controller: name,
                child: TextField(
                  controller: name,
                  autofocus: true,
                  decoration: InputDecoration(hintText: b.title),
                  onSubmitted: (_) => Navigator.pop(ctx, true),
                ),
              ),
              const SizedBox(height: 8),
              CheckboxListTile(
                dense: true,
                value: config,
                title: Text(b.s('action_settings')),
                onChanged: (v) => setState(() => config = v ?? false),
              ),
              CheckboxListTile(
                dense: true,
                value: keyboard,
                title: Text(b.s('PREF_VIRTUAL_KEYBOARD_OPTIONS')),
                onChanged: (v) => setState(() => keyboard = v ?? false),
              ),
              CheckboxListTile(
                dense: true,
                value: setDefault,
                title: Text(b.s('set_as_default')),
                onChanged: (v) => setState(() => setDefault = v ?? false),
              ),
            ],
          ),
        ),
        actions: [_actions(ctx, b, () => Navigator.pop(ctx, true))],
      ),
    ),
  );
  if (res != true || !context.mounted) return;
  final n = name.text.trim();
  if (n.isEmpty) {
    toast(context, b.s('error_name'));
    return;
  }
  var status = await b.saveProfile(n, config: config, keyboard: keyboard, setDefault: setDefault);
  if (status == 'exists' && context.mounted) {
    final overwrite = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: Text(b.s('save_profile')),
        content: Text('"$n"'),
        icon: const Icon(Icons.warning_amber_rounded, color: Colors.orange),
        actions: [_actions(ctx, b, () => Navigator.pop(ctx, true))],
      ),
    );
    if (overwrite != true) return;
    status = await b.saveProfile(n, config: config, keyboard: keyboard, setDefault: setDefault, overwrite: true);
  }
  if (context.mounted) toast(context, status == 'ok' ? '${b.s('saved')}: $n' : b.s('error'));
}
