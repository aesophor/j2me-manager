import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../theme.dart';
import '../widgets/settings_tile.dart';
import 'screens_bridge.dart';

enum _ProfileAction { setDefault, unsetDefault, edit, rename, delete }

/// Settings profiles (was ProfilesActivity + EditNameDialog). Profiles are folders under the
/// emulator dir, managed in Java; editing one opens ConfigActivity like before.
class ProfilesScreen extends StatefulWidget {
  const ProfilesScreen({super.key});

  @override
  State<ProfilesScreen> createState() => _ProfilesScreenState();
}

class _ProfilesScreenState extends State<ProfilesScreen> {
  final _sb = ScreensBridge.instance;
  final _addFocus = FocusNode();
  List<ProfileItem>? _profiles;
  int _version = 0;

  @override
  void initState() {
    super.initState();
    _version = _sb.profilesVersion;
    _sb.addListener(_onBridge);
    _sb.loadStrings();
    _reload();
  }

  @override
  void dispose() {
    _sb.removeListener(_onBridge);
    _addFocus.dispose();
    super.dispose();
  }

  void _onBridge() {
    if (_sb.profilesVersion != _version) {
      // Back from ConfigActivity: a profile may have been saved
      _version = _sb.profilesVersion;
      _reload();
    } else {
      setState(() {});
    }
  }

  Future<void> _reload() async {
    final list = await _sb.profiles();
    if (!mounted) return;
    setState(() => _profiles = list);
    // A deleted or renamed tile takes focus with it: put it back on the list
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted || ModalRoute.of(context)?.isCurrent != true) return;
      final primary = FocusManager.instance.primaryFocus;
      if (primary == null || primary is FocusScopeNode) _addFocus.descendants.firstOrNull?.requestFocus();
    });
  }

  Future<void> _add() async {
    await _askName(title: _sb.s('enter_name'), initial: '', submit: _sb.addProfile);
  }

  Future<void> _showMenu(BuildContext tileContext, ProfileItem p) async {
    final box = tileContext.findRenderObject() as RenderBox;
    final overlay = Overlay.of(context).context.findRenderObject() as RenderBox;
    final at = box.localToGlobal(Offset(box.size.width / 3, box.size.height), ancestor: overlay);
    final action = await showMenu<_ProfileAction>(
      context: context,
      position: RelativeRect.fromRect(at & const Size(1, 1), Offset.zero & overlay.size),
      items: [
        if (p.editable && !p.isDefault)
          ContextMenu.item(_ProfileAction.setDefault, Icons.star_outline_rounded, _sb.s('set_as_default')),
        if (p.isDefault) ContextMenu.item(_ProfileAction.unsetDefault, Icons.star_rounded, 'Unset default'),
        if (p.editable) ContextMenu.item(_ProfileAction.edit, Icons.tune_rounded, _sb.s('edit')),
        ContextMenu.item(_ProfileAction.rename, Icons.edit_outlined, _sb.s('action_context_rename')),
        ContextMenu.destructive(_ProfileAction.delete, Icons.delete_outline_rounded, _sb.s('action_context_delete')),
      ],
    );
    switch (action) {
      case _ProfileAction.setDefault:
        await _sb.setDefaultProfile(p.name, true);
        _reload();
      case _ProfileAction.unsetDefault:
        await _sb.setDefaultProfile(p.name, false);
        _reload();
      case _ProfileAction.edit:
        _sb.editProfile(p.name);
      case _ProfileAction.rename:
        final renamed = await _askName(
          title: _sb.s('enter_new_name'),
          initial: p.name,
          submit: (name) => _sb.renameProfile(p.name, name),
        );
        if (renamed) _reload();
      case _ProfileAction.delete:
        if (await _confirmDelete(p)) {
          await _sb.deleteProfile(p.name);
          _reload();
        }
      case null:
    }
  }

  Future<bool> _confirmDelete(ProfileItem p) async {
    final ok = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        icon: const Icon(Icons.delete_outline_rounded, color: ContextMenu.destructiveColor, size: 32),
        title: Text(p.name, maxLines: 2, overflow: TextOverflow.ellipsis),
        actions: [
          TextButton(
            autofocus: true,
            onPressed: () => Navigator.pop(ctx, false),
            child: Text(_sb.s('cancel', 'Cancel')),
          ),
          FilledButton(
            style: FilledButton.styleFrom(backgroundColor: ContextMenu.destructiveColor, foregroundColor: Colors.white),
            onPressed: () => Navigator.pop(ctx, true),
            child: Text(_sb.s('action_context_delete')),
          ),
        ],
      ),
    );
    return ok == true;
  }

  /// Name prompt that stays open on a bad name (empty, taken) and shows why, like EditNameDialog.
  /// [submit] returns the error text, or null when the name was accepted.
  Future<bool> _askName({
    required String title,
    required String initial,
    required Future<String?> Function(String) submit,
  }) async {
    final ctl = TextEditingController(text: initial)
      ..selection = TextSelection(baseOffset: 0, extentOffset: initial.length);
    final focus = FocusNode();
    String? error;
    var busy = false;
    final ok = await showDialog<bool>(
      context: context,
      builder: (ctx) => StatefulBuilder(
        builder: (ctx, setState) {
          Future<void> done() async {
            if (busy) return;
            busy = true;
            final e = await submit(ctl.text);
            busy = false;
            if (!ctx.mounted) return;
            if (e == null) {
              Navigator.pop(ctx, true);
            } else {
              setState(() => error = e);
              focus.requestFocus();
            }
          }

          return AlertDialog(
            title: Text(title),
            content: SizedBox(
              width: 360,
              // A one-line field has no use for Up/Down: let the D-pad reach the buttons
              child: CallbackShortcuts(
                bindings: {
                  const SingleActivator(LogicalKeyboardKey.arrowDown): () =>
                      focus.focusInDirection(TraversalDirection.down),
                  const SingleActivator(LogicalKeyboardKey.arrowUp): () =>
                      focus.focusInDirection(TraversalDirection.up),
                },
                child: TextField(
                  controller: ctl,
                  focusNode: focus,
                  autofocus: true,
                  textInputAction: TextInputAction.done,
                  inputFormatters: [FilteringTextInputFormatter.deny(RegExp(r'[/\\:*?"<>|]'))],
                  decoration: InputDecoration(errorText: error),
                  onChanged: (_) {
                    if (error != null) setState(() => error = null);
                  },
                  onSubmitted: (_) => done(),
                ),
              ),
            ),
            actions: [
              TextButton(onPressed: () => Navigator.pop(ctx, false), child: Text(_sb.s('cancel', 'Cancel'))),
              FilledButton(onPressed: done, child: Text(_sb.s('ok', 'OK'))),
            ],
          );
        },
      ),
    );
    ctl.dispose();
    focus.dispose();
    return ok == true;
  }

  @override
  Widget build(BuildContext context) {
    final profiles = _profiles;
    final theme = Theme.of(context);
    return Scaffold(
      appBar: AppBar(title: Text(_sb.s('profiles'))),
      body: profiles == null
          ? const SizedBox.shrink()
          : ListView(
              padding: const EdgeInsets.fromLTRB(16, 8, 16, 16),
              children: [
                // Only a handle to give focus back to the tile inside
                Focus(
                  focusNode: _addFocus,
                  canRequestFocus: false,
                  skipTraversal: true,
                  child: SettingsTile(
                    icon: Icons.add_rounded,
                    title: _sb.s('add_profile_description'),
                    autofocus: true,
                    onTap: _add,
                  ),
                ),
                if (profiles.isEmpty)
                  Padding(
                    padding: const EdgeInsets.symmetric(vertical: 32),
                    child: Center(
                      child: Text(
                        _sb.s('no_data_for_display'),
                        style: TextStyle(color: theme.colorScheme.onSurface.withAlpha(120), fontSize: 15),
                      ),
                    ),
                  )
                else ...[
                  SectionHeader(_sb.s('profiles')),
                  for (final p in profiles)
                    Builder(
                      builder: (tileContext) => SettingsTile(
                        icon: p.isDefault ? Icons.star_rounded : Icons.tune_rounded,
                        title: p.label,
                        trailing: Icon(
                          Icons.more_vert_rounded,
                          size: 20,
                          color: theme.colorScheme.onSurface.withAlpha(100),
                        ),
                        onTap: () => _showMenu(tileContext, p),
                      ),
                    ),
                ],
              ],
            ),
    );
  }
}
