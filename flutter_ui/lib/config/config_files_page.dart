import 'package:flutter/material.dart';

import '../theme.dart';
import '../widgets/settings_tile.dart';
import 'config_bridge.dart';
import 'config_dialogs.dart';

/// Shader or soundbank files in the emulator dir (was ConfigFilesActivity): import with the
/// system picker, delete. [type] is 'shaders' or 'soundbanks'. Every change reloads the settings
/// screen so its pickers list the same files.
class ConfigFilesPage extends StatefulWidget {
  final ConfigBridge bridge;
  final String type;
  const ConfigFilesPage({super.key, required this.bridge, required this.type});

  @override
  State<ConfigFilesPage> createState() => _ConfigFilesPageState();
}

class _ConfigFilesPageState extends State<ConfigFilesPage> {
  List<String>? _files;
  bool _busy = false;
  late int _filesVersion = b.filesVersion;

  ConfigBridge get b => widget.bridge;
  bool get _shaders => widget.type == 'shaders';

  @override
  void initState() {
    super.initState();
    b.addListener(_onBridge);
    _load();
  }

  @override
  void dispose() {
    b.removeListener(_onBridge);
    super.dispose();
  }

  /// Files copied after a recreation arrive as "filesChanged", not as the import's answer.
  void _onBridge() {
    if (b.filesVersion == _filesVersion) return;
    _filesVersion = b.filesVersion;
    _load();
  }

  Future<void> _load() async {
    final files = await b.files(widget.type);
    if (mounted) setState(() => _files = files);
  }

  Future<void> _changed() async {
    await _load();
    await b.load();
  }

  Future<void> _import() async {
    if (_busy) return;
    setState(() => _busy = true);
    final status = await b.importFiles(widget.type);
    if (!mounted) return;
    setState(() => _busy = false);
    switch (status) {
      case 'ok':
        await _changed();
      case 'noPicker':
        toast(context, b.s('error_no_picker'));
      case 'error':
        toast(context, b.s('error'));
        await _changed(); // some files may have been copied
    }
  }

  Future<void> _delete(String name) async {
    final ok = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: Text(b.s('delete_file_title')),
        content: Text(b.sf('delete_file_message', name)),
        actions: [
          TextButton(autofocus: true, onPressed: () => Navigator.pop(ctx, false), child: Text(b.s('cancel', 'Cancel'))),
          FilledButton(
            style: FilledButton.styleFrom(backgroundColor: ContextMenu.destructiveColor, foregroundColor: Colors.white),
            onPressed: () => Navigator.pop(ctx, true),
            child: Text(b.s('action_context_delete')),
          ),
        ],
      ),
    );
    if (ok != true) return;
    if (!await b.deleteFile(widget.type, name) && mounted) {
      toast(context, b.sf('error_delete_file', name));
    }
    await _changed();
  }

  void _help() => showDialog<void>(
    context: context,
    builder: (ctx) => AlertDialog(
      title: Text(b.s('help')),
      content: Text(b.s(_shaders ? 'config_files_shader_help' : 'config_files_soundbank_help')),
      actions: [FilledButton(autofocus: true, onPressed: () => Navigator.pop(ctx), child: Text(b.s('ok', 'OK')))],
    ),
  );

  @override
  Widget build(BuildContext context) {
    final files = _files;
    final muted = Theme.of(context).colorScheme.onSurface.withAlpha(153);
    return Scaffold(
      appBar: AppBar(
        titleSpacing: 0,
        title: Text(b.s(widget.type)),
        actions: [IconButton(icon: const Icon(Icons.help_outline_rounded), tooltip: b.s('help'), onPressed: _help)],
        bottom: _busy
            ? const PreferredSize(preferredSize: Size.fromHeight(3), child: LinearProgressIndicator(minHeight: 3))
            : null,
      ),
      body: ListView(
        padding: const EdgeInsets.fromLTRB(16, 8, 16, 24),
        children: [
          SettingsTile(
            icon: Icons.add_rounded,
            title: b.s('add'),
            subtitle: b.s(_shaders ? 'config_files_shader_help' : 'config_files_soundbank_help'),
            autofocus: true,
            onTap: _import, // stays enabled while busy so it keeps the D-pad focus
          ),
          if (files != null && files.isEmpty)
            Padding(
              padding: const EdgeInsets.all(24),
              child: Text(
                b.s('no_data_for_display'),
                textAlign: TextAlign.center,
                style: TextStyle(color: muted),
              ),
            ),
          if (files != null && files.isNotEmpty) ...[
            const SizedBox(height: 8),
            for (final f in files)
              SettingsTile(
                icon: _shaders ? Icons.auto_awesome_outlined : Icons.library_music_outlined,
                title: f,
                trailing: const Icon(Icons.delete_outline_rounded, color: ContextMenu.destructiveColor),
                onTap: () => _delete(f),
              ),
          ],
        ],
      ),
    );
  }
}
