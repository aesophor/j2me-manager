import 'package:flutter/material.dart';

import '../widgets/settings_tile.dart';
import 'screens_bridge.dart';

/// Import/export of all app data (was BackupActivity). The zip is written and read by
/// BackupManager in Java; the file comes from the system picker.
class BackupScreen extends StatefulWidget {
  const BackupScreen({super.key});

  @override
  State<BackupScreen> createState() => _BackupScreenState();
}

class _BackupScreenState extends State<BackupScreen> {
  final _sb = ScreensBridge.instance;
  var _busy = false;

  @override
  void initState() {
    super.initState();
    _sb.loadStrings();
  }

  Future<void> _start({required bool import}) async {
    if (_busy) return;
    _busy = true;
    try {
      await _run(import: import);
    } finally {
      _busy = false;
    }
  }

  Future<void> _run({required bool import}) async {
    if (!await _sb.backupPick(import: import) || !mounted) return;
    if (import && !await _confirmImport()) return;
    if (!mounted) return;
    final navigator = Navigator.of(context);
    final progress = DialogRoute<void>(
      context: context,
      barrierDismissible: false,
      builder: (_) => _ProgressDialog(title: _sb.s(import ? 'backup_import_title' : 'backup_export_title')),
    );
    navigator.push(progress);
    final ok = await _sb.backupRun(import: import);
    if (progress.isActive) navigator.removeRoute(progress);
    // null: a finished import (Java shows its message and restarts the app) or no answer
    if (!mounted || ok == null) return;
    if (ok) {
      ScaffoldMessenger.of(context)
        ..hideCurrentSnackBar()
        ..showSnackBar(SnackBar(content: Text(_sb.s(import ? 'backup_import_done' : 'backup_export_done'))));
    } else {
      await showDialog<void>(
        context: context,
        builder: (ctx) => AlertDialog(
          title: Text(_sb.s('error')),
          content: Text(_sb.s(import ? 'backup_import_failed' : 'backup_export_failed')),
          actions: [FilledButton(autofocus: true, onPressed: () => Navigator.pop(ctx), child: Text(_sb.s('ok', 'OK')))],
        ),
      );
    }
  }

  Future<bool> _confirmImport() async {
    final ok = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        icon: const Icon(Icons.warning_amber_rounded, size: 32),
        title: Text(_sb.s('pref_import_data')),
        content: Text(_sb.s('backup_import_confirm')),
        actions: [
          TextButton(
            autofocus: true,
            onPressed: () => Navigator.pop(ctx, false),
            child: Text(_sb.s('cancel', 'Cancel')),
          ),
          FilledButton(onPressed: () => Navigator.pop(ctx, true), child: Text(_sb.s('pref_import_data'))),
        ],
      ),
    );
    return ok == true;
  }

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: _sb,
      builder: (context, _) => Scaffold(
        appBar: AppBar(title: Text(_sb.s('pref_backup'))),
        body: ListView(
          padding: const EdgeInsets.fromLTRB(16, 8, 16, 16),
          children: [
            Padding(
              padding: const EdgeInsets.fromLTRB(8, 4, 8, 8),
              child: Text(
                _sb.s('pref_backup_summary'),
                style: TextStyle(fontSize: 14, color: Theme.of(context).colorScheme.onSurface.withAlpha(153)),
              ),
            ),
            SettingsTile(
              icon: Icons.upload_file_rounded,
              title: _sb.s('pref_export_data'),
              autofocus: true,
              onTap: () => _start(import: false),
            ),
            SettingsTile(
              icon: Icons.download_rounded,
              title: _sb.s('pref_import_data'),
              onTap: () => _start(import: true),
            ),
          ],
        ),
      ),
    );
  }
}

class _ProgressDialog extends StatelessWidget {
  final String title;
  const _ProgressDialog({required this.title});

  @override
  Widget build(BuildContext context) => PopScope(
    canPop: false,
    child: AlertDialog(
      title: Text(title),
      content: SizedBox(
        width: 360,
        child: ValueListenableBuilder<int>(
          valueListenable: ScreensBridge.instance.backupProgress,
          builder: (context, percent, _) => Row(
            children: [
              Expanded(
                child: LinearProgressIndicator(
                  value: percent / 100,
                  minHeight: 6,
                  borderRadius: BorderRadius.circular(3),
                ),
              ),
              const SizedBox(width: 14),
              SizedBox(
                width: 44,
                child: Text(
                  '$percent%',
                  textAlign: TextAlign.end,
                  style: const TextStyle(fontWeight: FontWeight.w600),
                ),
              ),
            ],
          ),
        ),
      ),
    ),
  );
}
