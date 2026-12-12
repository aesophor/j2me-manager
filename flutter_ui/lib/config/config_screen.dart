import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../theme.dart';
import '../widgets/settings_tile.dart';
import 'config_bridge.dart';
import 'config_dialogs.dart';
import 'config_files_page.dart';
import 'dpad.dart';
import 'key_codes_page.dart';
import 'key_mapper_page.dart';

enum _Menu { clearData, resetSettings, resetLayout, loadProfile, saveProfile }

/// Per-game / per-profile settings (was ConfigActivity + activity_config.xml).
class ConfigScreen extends StatefulWidget {
  final ConfigBridge bridge;
  const ConfigScreen({super.key, required this.bridge});

  @override
  State<ConfigScreen> createState() => _ConfigScreenState();
}

class _ConfigScreenState extends State<ConfigScreen> {
  final _width = TextEditingController();
  final _height = TextEditingController();
  final _props = TextEditingController();
  final _menuKey = GlobalKey<PopupMenuButtonState<_Menu>>();
  bool _keepAspect = false;
  double _aspect = 1;
  int _generation = -1;

  ConfigBridge get b => widget.bridge;

  @override
  void initState() {
    super.initState();
    b.addListener(_onBridge);
    _onBridge();
  }

  @override
  void dispose() {
    b.removeListener(_onBridge);
    _width.dispose();
    _height.dispose();
    _props.dispose();
    super.dispose();
  }

  void _onBridge() {
    if (b.generation != _generation) {
      // Fresh values from the file (first load, back from a sub-screen, profile loaded)
      _generation = b.generation;
      _width.text = b.i('ScreenWidth') == 0 ? '' : '${b.i('ScreenWidth')}';
      _height.text = b.i('ScreenHeight') == 0 ? '' : '${b.i('ScreenHeight')}';
      _props.text = b.str('SystemProperties') ?? '';
    }
    if (mounted) setState(() {});
  }

  void _setResolution(int w, int h) {
    _width.text = '$w';
    _height.text = '$h';
    b.set('ScreenWidth', w);
    b.set('ScreenHeight', h);
  }

  void _onWidthChanged(String t) {
    final w = int.tryParse(t) ?? 0;
    b.set('ScreenWidth', w);
    if (_keepAspect && w > 0) {
      final h = (w * _aspect).round();
      _height.text = '$h';
      b.set('ScreenHeight', h);
    }
  }

  void _onHeightChanged(String t) {
    final h = int.tryParse(t) ?? 0;
    b.set('ScreenHeight', h);
    if (_keepAspect && h > 0) {
      final w = (h / _aspect).round();
      _width.text = '$w';
      b.set('ScreenWidth', w);
    }
  }

  void _toggleKeepAspect() {
    final w = b.i('ScreenWidth'), h = b.i('ScreenHeight');
    if (!_keepAspect && (w <= 0 || h <= 0)) return;
    setState(() {
      _keepAspect = !_keepAspect;
      if (_keepAspect) _aspect = h / w;
    });
  }

  Future<void> _addPreset() async {
    final status = await b.presetAdd('${b.i('ScreenWidth')} x ${b.i('ScreenHeight')}');
    if (!mounted) return;
    toast(context, switch (status) {
      'ok' => b.s('saved'),
      'exists' => b.s('not_saved_exists'),
      _ => b.s('error'),
    });
  }

  Future<void> _menu(_Menu m) async {
    switch (m) {
      case _Menu.clearData:
        final ok = await _confirm(b.s('CLEAR_DATA_CMD'), b.s('message_clear_data'));
        if (ok) b.clearData();
      case _Menu.resetSettings:
        final ok = await _confirm(b.s('RESET_SETTINGS_CMD'), null);
        if (ok) await b.resetSettings();
      case _Menu.resetLayout:
        final ok = await _confirm(b.s('RESET_LAYOUT_CMD'), null);
        if (ok) b.resetLayout();
      case _Menu.loadProfile:
        await showLoadProfileDialog(context, b);
      case _Menu.saveProfile:
        await showSaveProfileDialog(context, b);
    }
  }

  /// Sub-pages run on this engine's navigator; they edit the config through the bridge.
  void _push(Widget page) => Navigator.of(context).push(MaterialPageRoute<void>(builder: (_) => page));

  void _openFiles(String type) => _push(ConfigFilesPage(bridge: b, type: type));

  /// The hardware Menu key opens the overflow menu from anywhere in the list.
  KeyEventResult _onKey(FocusNode node, KeyEvent e) {
    if (e is KeyDownEvent && e.logicalKey == LogicalKeyboardKey.contextMenu) {
      _menuKey.currentState?.showButtonMenu();
      return KeyEventResult.handled;
    }
    return KeyEventResult.ignored;
  }

  Future<bool> _confirm(String title, String? message) async =>
      await showDialog<bool>(
        context: context,
        builder: (ctx) => AlertDialog(
          title: Text(title),
          content: message == null ? null : Text(message),
          actions: [
            TextButton(onPressed: () => Navigator.pop(ctx, false), child: Text(b.s('cancel', 'Cancel'))),
            FilledButton(autofocus: true, onPressed: () => Navigator.pop(ctx, true), child: Text(b.s('ok', 'OK'))),
          ],
        ),
      ) ??
      false;

  Future<void> _pickEncoding() async {
    final cs = await showCharsetDialog(context, b);
    if (cs == null) return;
    const key = 'microedition.encoding:';
    var text = _props.text;
    final idx = text.lastIndexOf(key);
    if (idx != -1) {
      final nl = text.indexOf('\n', idx);
      text = '${text.substring(0, idx + key.length)} $cs${nl == -1 ? '\n' : text.substring(nl)}';
    } else {
      if (text.isNotEmpty && !text.endsWith('\n')) text += '\n';
      text += '$key $cs\n';
    }
    _props.text = text;
    b.set('SystemProperties', text);
  }

  // ---- Tiles -------------------------------------------------------------------------

  Widget _switch(IconData icon, String key, String title, {String? subtitle}) {
    final on = b.b(key);
    return SettingsTile(icon: icon, title: title, subtitle: subtitle, value: on, onTap: () => b.set(key, !on));
  }

  Widget _choice(IconData icon, String key, String title, List<String> entries) {
    final index = b.i(key);
    return SettingsTile(
      icon: icon,
      title: title,
      subtitle: index >= 0 && index < entries.length ? entries[index] : '$index',
      trailing: const _Chevron(),
      onTap: () async {
        final picked = await showChoiceDialog(context, title: title, entries: entries, selected: index);
        if (picked != null) b.set(key, picked);
      },
    );
  }

  /// Font file / soundbank: null means the default entry.
  Widget _fileChoice(IconData icon, String key, String title, String defaultLabel, List<String> files) {
    final current = b.str(key);
    final entries = [defaultLabel, ...files];
    if (current != null && !files.contains(current)) entries.insert(1, current); // keep a missing file's name
    final index = current == null ? 0 : entries.indexOf(current);
    return SettingsTile(
      icon: icon,
      title: title,
      subtitle: entries[index < 0 ? 0 : index],
      trailing: const _Chevron(),
      onTap: () async {
        final picked = await showChoiceDialog(context, title: title, entries: entries, selected: index);
        if (picked != null) b.set(key, picked == 0 ? null : entries[picked]);
      },
    );
  }

  Widget _number(IconData icon, String key, String title, {String? suffix, int max = 99999, bool unlimited = false}) {
    final v = b.i(key);
    return SettingsTile(
      icon: icon,
      title: title,
      subtitle: v == 0 && unlimited ? b.s('unlimited') : '$v${suffix == null ? '' : ' $suffix'}',
      trailing: const _Chevron(),
      onTap: () async {
        final n = await showNumberDialog(
          context,
          b,
          title: title,
          value: v,
          suffix: suffix,
          max: max,
          emptyValue: unlimited ? 0 : null,
          hint: unlimited ? b.s('unlimited') : null,
        );
        if (n != null) b.set(key, n);
      },
    );
  }

  Widget _color(String key, String title) {
    final c = b.i(key);
    return SettingsTile(
      icon: Icons.palette_outlined,
      title: title,
      subtitle: '#${hex6(c)}',
      trailing: Container(
        width: 28,
        height: 28,
        decoration: BoxDecoration(
          color: Color(0xFF000000 | c),
          borderRadius: BorderRadius.circular(8),
          border: Border.all(color: Theme.of(context).dividerColor.withAlpha(80)),
        ),
      ),
      onTap: () async {
        final n = await showColorDialog(context, b, title: title, color: c);
        if (n != null) b.set(key, n);
      },
    );
  }

  Widget _link(IconData icon, String title, VoidCallback onTap, {String? subtitle}) =>
      SettingsTile(icon: icon, title: title, subtitle: subtitle, trailing: const _Chevron(), onTap: onTap);

  // ---- Build ----------------------------------------------------------------------------

  @override
  Widget build(BuildContext context) {
    if (b.missingApp != null) return _MissingApp(b: b);
    if (!b.loaded) return const Scaffold();
    final theme = Theme.of(context);
    final mode = b.i('GraphicsMode');
    final shader = b.shaders.isEmpty ? null : b.shaders[b.shaderIndex.clamp(0, b.shaders.length - 1)];
    final showVk = b.b('ShowKeyboard');

    return Focus(
      canRequestFocus: false,
      skipTraversal: true,
      onKeyEvent: _onKey,
      child: Scaffold(
        appBar: AppBar(
          leading: IconButton(icon: const Icon(Icons.arrow_back_rounded), onPressed: b.close),
          titleSpacing: 0,
          title: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(b.title, maxLines: 1, overflow: TextOverflow.ellipsis),
              Text(
                b.s('action_settings'),
                style: TextStyle(fontSize: 12, fontWeight: FontWeight.w500, color: theme.colorScheme.primary),
              ),
            ],
          ),
          actions: [
            if (!b.isProfile)
              Padding(
                padding: const EdgeInsets.symmetric(horizontal: 4),
                child: FilledButton.icon(
                  onPressed: b.start,
                  icon: const Icon(Icons.play_arrow_rounded),
                  label: Text(b.s('START_CMD')),
                ),
              ),
            PopupMenuButton<_Menu>(
              key: _menuKey,
              icon: const Icon(Icons.more_vert),
              onSelected: _menu,
              itemBuilder: (_) => [
                if (!b.isProfile)
                  ContextMenu.destructive(_Menu.clearData, Icons.delete_sweep_outlined, b.s('CLEAR_DATA_CMD')),
                ContextMenu.item(_Menu.resetSettings, Icons.restart_alt_rounded, b.s('RESET_SETTINGS_CMD')),
                ContextMenu.item(_Menu.resetLayout, Icons.keyboard_outlined, b.s('RESET_LAYOUT_CMD')),
                ContextMenu.item(_Menu.loadProfile, Icons.file_download_outlined, b.s('load_profile')),
                ContextMenu.item(_Menu.saveProfile, Icons.save_outlined, b.s('save_profile')),
              ],
            ),
          ],
        ),
        body: SafeArea(
          top: false,
          child: ListView(
            padding: const EdgeInsets.fromLTRB(16, 0, 16, 24),
            children: [
              // ---- Screen
              SectionHeader(b.s('PREF_SCREEN_OPTIONS')),
              _ResolutionCard(
                b: b,
                width: _width,
                height: _height,
                keepAspect: _keepAspect,
                onWidth: _onWidthChanged,
                onHeight: _onHeightChanged,
                onPresets: () async {
                  final r = await showPresetsDialog(context, b);
                  if (r != null) _setResolution(r.$1, r.$2);
                },
                onSwap: () => _setResolution(b.i('ScreenHeight'), b.i('ScreenWidth')),
                onAddPreset: _addPreset,
                onKeepAspect: _toggleKeepAspect,
              ),
              _color('ScreenBackgroundColor', b.s('PREF_BACKGROUND')),
              _number(Icons.zoom_in_rounded, 'ScreenScaleRatio', b.s('PREF_SCALE_RATIO'), suffix: '%', max: 1000),
              _choice(Icons.screen_rotation_rounded, 'Orientation', b.s('PREF_ORIENTATION'), b.array('orientation')),
              _choice(
                Icons.vertical_align_center_rounded,
                'ScreenGravity',
                b.s('pref_screen_gravity'),
                b.array('gravity'),
              ),
              _choice(
                Icons.fit_screen_outlined,
                'ScreenScaleType',
                b.s('pref_screen_scale_type'),
                b.array('scaleType'),
              ),
              _switch(Icons.blur_on_rounded, 'ScreenFilter', b.s('PREF_FILTER')),
              _switch(Icons.bolt_rounded, 'ImmediateMode', b.s('PREF_IMMEDIATE')),
              _choice(Icons.memory_rounded, 'GraphicsMode', b.s('pref_graphics_mode_title'), b.array('graphicsMode')),
              // Tuning and the files page are rows of their own: buttons inside a row can't get D-pad focus
              if (mode == 1 && shader != null) ...[
                SettingsTile(
                  icon: Icons.auto_awesome_outlined,
                  title: b.s('PREF_SHADER_FILTER'),
                  subtitle: shader.name,
                  trailing: const _Chevron(),
                  onTap: () async {
                    final picked = await showChoiceDialog(
                      context,
                      title: b.s('PREF_SHADER_FILTER'),
                      entries: [for (final s in b.shaders) s.name],
                      selected: b.shaderIndex,
                    );
                    if (picked != null) await b.setShader(picked);
                  },
                ),
                if (b.shaderValues != null)
                  _link(Icons.tune_rounded, b.s('shader_tuning'), () => showShaderTuneDialog(context, b)),
                _link(
                  Icons.folder_open_rounded,
                  b.s('shaders'),
                  () => _openFiles('shaders'),
                  subtitle: b.s('config_files_shader_help'),
                ),
              ],
              if (mode == 0 || mode == 3)
                _switch(Icons.splitscreen_outlined, 'ParallelRedrawScreen', b.s('parallel_screen_redrawing')),
              _switch(Icons.fullscreen_rounded, 'ForceFullscreen', b.s('PREF_FORCE_FULLSCREEN')),
              _switch(Icons.speed_rounded, 'ShowFps', b.s('PREF_SHOW_FPS')),
              _number(Icons.timer_outlined, 'FpsLimit', b.s('PREF_LIMIT_FPS'), max: 999, unlimited: true),

              // ---- Font
              SectionHeader(b.s('PREF_FONT_OPTIONS')),
              _fileChoice(Icons.font_download_outlined, 'FontFile', b.s('pref_font_file'), b.s('font_system'), b.fonts),
              SettingsTile(
                icon: Icons.format_size_rounded,
                title: '${b.s('PREF_FONT_SMALL')} / ${b.s('PREF_FONT_MEDIUM')} / ${b.s('PREF_FONT_LARGE')}',
                subtitle: '${b.i('FontSizeSmall')} / ${b.i('FontSizeMedium')} / ${b.i('FontSizeLarge')}',
                trailing: const _Chevron(),
                onTap: () async {
                  final sizes = await showFontSizesDialog(context, b);
                  if (sizes == null) return;
                  b.set('FontSizeSmall', sizes[0]);
                  b.set('FontSizeMedium', sizes[1]);
                  b.set('FontSizeLarge', sizes[2]);
                },
              ),
              _switch(Icons.text_fields_rounded, 'FontApplyDimensions', b.s('PREF_FONT_SIZE_IN_SP')),
              _switch(Icons.gradient_rounded, 'FontAntiAlias', b.s('PREF_FONT_ANTI_ALIASING')),

              // ---- Input
              SectionHeader(b.s('pref_input_devices_title')),
              _switch(Icons.touch_app_outlined, 'TouchInput', b.s('PREF_TOUCH_INPUT')),
              _choice(Icons.dialpad_rounded, 'Layout', b.s('PREF_LAYOUT'), b.array('layout')),
              if (b.i('Layout') == 3)
                _link(
                  Icons.pin_outlined,
                  b.s('key_code_settings'),
                  () => _push(KeyCodesPage(bridge: b)),
                  subtitle: b.array('layout')[3],
                ),
              _link(Icons.keyboard_alt_outlined, b.s('pref_map_keys'), () => _push(KeyMapperPage(bridge: b))),
              _switch(Icons.keyboard_outlined, 'ShowKeyboard', b.s('PREF_VIRTUAL_KEYBOARD_OPTIONS')),
              if (showVk) ...[
                _link(Icons.dashboard_customize_outlined, b.s('pref_edit_layout'), () => b.open('keyboardLayout')),
                _choice(
                  Icons.crop_square_rounded,
                  'ButtonShape',
                  b.s('pref_button_shape_title'),
                  b.array('buttonShape'),
                ),
                _switch(Icons.vibration_rounded, 'VirtualKeyboardFeedback', b.s('PREF_VK_FEEDBACK')),
                _OpacityTile(b: b),
                _switch(Icons.opacity_rounded, 'VirtualKeyboardForceOpacity', b.s('PREF_VK_FORCE_OPACITY')),
                _number(
                  Icons.visibility_off_outlined,
                  'VirtualKeyboardDelay',
                  b.s('PREF_VK_HIDE_DELAY'),
                  suffix: b.s('PREF_UNIT_MS'),
                  unlimited: true,
                ),
                _color('VirtualKeyboardColorForeground', b.s('PREF_VK_FORE')),
                _color('VirtualKeyboardColorBackground', b.s('PREF_VK_BACK')),
                _color('VirtualKeyboardColorForegroundSelected', b.s('PREF_VK_SEL_FORE')),
                _color('VirtualKeyboardColorBackgroundSelected', b.s('PREF_VK_SEL_BACK')),
                _color('VirtualKeyboardColorOutline', b.s('PREF_VK_OUTLINE')),
              ],

              // ---- Audio
              const SectionHeader('Audio'),
              _fileChoice(
                Icons.library_music_outlined,
                'SoundBank',
                'Soundbank',
                b.s('soundbank_default'),
                b.soundbanks,
              ),
              _link(
                Icons.folder_open_rounded,
                b.s('soundbanks'),
                () => _openFiles('soundbanks'),
                subtitle: b.s('config_files_soundbank_help'),
              ),

              // ---- Other
              SectionHeader(b.s('pref_other_options_title')),
              _switch(Icons.pause_circle_outline_rounded, 'DisablePause', b.s('pref_disable_pause')),
              _switch(Icons.light_mode_outlined, 'M3GForceDisableLighting', b.s('PREF_FORCE_DISABLE_3D_LIGHTING')),

              // ---- System properties
              SectionHeader(b.s('PREF_SYS_PROPS')),
              _PropertiesCard(controller: _props, b: b, onEncoding: _pickEncoding),
            ],
          ),
        ),
      ),
    );
  }
}

/// Width × height fields with presets, swap and save-as-preset buttons.
class _ResolutionCard extends StatelessWidget {
  final ConfigBridge b;
  final TextEditingController width, height;
  final bool keepAspect;
  final ValueChanged<String> onWidth, onHeight;
  final VoidCallback onPresets, onSwap, onAddPreset, onKeepAspect;

  const _ResolutionCard({
    required this.b,
    required this.width,
    required this.height,
    required this.keepAspect,
    required this.onWidth,
    required this.onHeight,
    required this.onPresets,
    required this.onSwap,
    required this.onAddPreset,
    required this.onKeepAspect,
  });

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    InputDecoration deco(String label) => InputDecoration(labelText: label, isDense: true);
    final fmt = [FilteringTextInputFormatter.digitsOnly, LengthLimitingTextInputFormatter(4)];
    return Card(
      elevation: 0,
      margin: const EdgeInsets.symmetric(vertical: 3),
      color: theme.colorScheme.surface.withAlpha(128),
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(16),
        side: BorderSide(color: theme.colorScheme.outline.withAlpha(26)),
      ),
      child: Padding(
        padding: const EdgeInsets.fromLTRB(14, 14, 8, 6),
        child: Column(
          children: [
            Row(
              children: [
                Container(
                  padding: const EdgeInsets.all(8),
                  decoration: BoxDecoration(
                    color: theme.colorScheme.primary.withAlpha(26),
                    borderRadius: BorderRadius.circular(12),
                  ),
                  child: Icon(Icons.aspect_ratio_rounded, color: theme.colorScheme.primary, size: 22),
                ),
                const SizedBox(width: 14),
                Expanded(
                  child: DpadField(
                    controller: width,
                    child: TextField(
                      controller: width,
                      keyboardType: TextInputType.number,
                      inputFormatters: fmt,
                      decoration: deco(b.s('PREF_WIDTH')),
                      onChanged: onWidth,
                    ),
                  ),
                ),
                IconButton(icon: const Icon(Icons.swap_horiz_rounded), tooltip: '⇄', onPressed: onSwap),
                Expanded(
                  child: DpadField(
                    controller: height,
                    child: TextField(
                      controller: height,
                      keyboardType: TextInputType.number,
                      inputFormatters: fmt,
                      decoration: deco(b.s('PREF_HEIGHT')),
                      onChanged: onHeight,
                    ),
                  ),
                ),
              ],
            ),
            const SizedBox(height: 4),
            Row(
              children: [
                const SizedBox(width: 44),
                Expanded(
                  child: InkWell(
                    borderRadius: BorderRadius.circular(10),
                    onTap: onKeepAspect,
                    child: Row(
                      children: [
                        Checkbox(value: keepAspect, onChanged: (_) => onKeepAspect()),
                        Flexible(
                          child: Text(
                            b.s('PREF_KEEP_ASPECT_RATIO'),
                            style: const TextStyle(fontSize: 13, fontWeight: FontWeight.w500),
                          ),
                        ),
                      ],
                    ),
                  ),
                ),
                // First focus of the screen: a button, so the D-pad starts outside the text fields
                IconButton(
                  icon: const Icon(Icons.list_rounded),
                  tooltip: b.s('SIZE_PRESETS'),
                  autofocus: true,
                  onPressed: onPresets,
                ),
                IconButton(icon: const Icon(Icons.bookmark_add_outlined), tooltip: b.s('save'), onPressed: onAddPreset),
              ],
            ),
          ],
        ),
      ),
    );
  }
}

class _OpacityTile extends StatelessWidget {
  final ConfigBridge b;
  const _OpacityTile({required this.b});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final v = b.i('VirtualKeyboardAlpha').clamp(0, 255);
    return Card(
      elevation: 0,
      margin: const EdgeInsets.symmetric(vertical: 3),
      color: theme.colorScheme.surface.withAlpha(128),
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(16),
        side: BorderSide(color: theme.colorScheme.outline.withAlpha(26)),
      ),
      child: Padding(
        padding: const EdgeInsets.fromLTRB(14, 10, 14, 2),
        child: Column(
          children: [
            Row(
              children: [
                Container(
                  padding: const EdgeInsets.all(8),
                  decoration: BoxDecoration(
                    color: theme.colorScheme.primary.withAlpha(26),
                    borderRadius: BorderRadius.circular(12),
                  ),
                  child: Icon(Icons.opacity_rounded, color: theme.colorScheme.primary, size: 22),
                ),
                const SizedBox(width: 16),
                Expanded(
                  child: Text(b.s('PREF_VK_ALPHA'), style: const TextStyle(fontWeight: FontWeight.w600, fontSize: 16)),
                ),
                Text(
                  '${(v * 100 / 255).round()}%',
                  style: TextStyle(color: theme.colorScheme.onSurface.withAlpha(153)),
                ),
              ],
            ),
            DpadSlider(
              Slider(value: v.toDouble(), max: 255, onChanged: (x) => b.set('VirtualKeyboardAlpha', x.round())),
            ),
          ],
        ),
      ),
    );
  }
}

class _PropertiesCard extends StatelessWidget {
  final TextEditingController controller;
  final ConfigBridge b;
  final VoidCallback onEncoding;
  const _PropertiesCard({required this.controller, required this.b, required this.onEncoding});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Card(
      elevation: 0,
      margin: const EdgeInsets.symmetric(vertical: 3),
      color: theme.colorScheme.surface.withAlpha(128),
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(16),
        side: BorderSide(color: theme.colorScheme.outline.withAlpha(26)),
      ),
      child: Padding(
        padding: const EdgeInsets.all(12),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            DpadField(
              controller: controller,
              multiline: true,
              child: TextField(
                controller: controller,
                maxLines: null,
                minLines: 4,
                keyboardType: TextInputType.multiline,
                style: const TextStyle(fontFamily: 'monospace', fontSize: 13),
                decoration: InputDecoration(hintText: b.s('PREF_SYS_PROPS_HINT')),
                onChanged: (t) => b.set('SystemProperties', t),
              ),
            ),
            const SizedBox(height: 8),
            Align(
              alignment: Alignment.centerRight,
              child: OutlinedButton.icon(
                onPressed: onEncoding,
                icon: const Icon(Icons.translate_rounded, size: 18),
                label: Text(b.s('pref_encoding_title')),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _Chevron extends StatelessWidget {
  const _Chevron();

  @override
  Widget build(BuildContext context) =>
      Icon(Icons.chevron_right_rounded, color: Theme.of(context).colorScheme.onSurface.withAlpha(100), size: 22);
}

/// The app's folder is gone (ConfigActivity found no settings to show): the error and Exit,
/// as the native dialog did. Back exits too.
class _MissingApp extends StatelessWidget {
  final ConfigBridge b;
  const _MissingApp({required this.b});

  @override
  Widget build(BuildContext context) => Scaffold(
    body: Center(
      child: AlertDialog(
        icon: const Icon(Icons.error_outline_rounded, color: ContextMenu.destructiveColor, size: 32),
        title: Text(b.s('error')),
        content: Text(b.missingApp!),
        actions: [FilledButton(autofocus: true, onPressed: b.close, child: Text(b.s('exit', 'Exit')))],
      ),
    ),
  );
}
