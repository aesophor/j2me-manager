import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import 'bridge.dart';
import 'screens/settings_screen.dart';
import 'theme.dart';
import 'widgets/app_drawer.dart';
import 'widgets/app_tile.dart';

enum _AppAction { play, settings, rename, shortcut, reinstall, delete }

class HomeScreen extends StatefulWidget {
  final Bridge bridge;
  const HomeScreen({super.key, required this.bridge});

  @override
  State<HomeScreen> createState() => _HomeScreenState();
}

class _HomeScreenState extends State<HomeScreen> {
  final _scaffoldKey = GlobalKey<ScaffoldState>();
  final _search = TextEditingController();
  final _searchFocus = FocusNode();
  final _firstTileFocus = FocusNode();
  String _query = '';
  int _reloads = 0;
  int _settingsRequests = 0;

  Bridge get b => widget.bridge;

  @override
  void initState() {
    super.initState();
    b.addListener(_onBridge);
    b.onToast = _toast;
    // A request that came before this screen was built
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) _checkSettingsRequest();
    });
    _search.addListener(() {
      final q = _search.text.trim().toLowerCase();
      if (q != _query) setState(() => _query = q);
    });
  }

  @override
  void dispose() {
    b.removeListener(_onBridge);
    if (b.onToast == _toast) b.onToast = null;
    _search.dispose();
    _searchFocus.dispose();
    _firstTileFocus.dispose();
    super.dispose();
  }

  void _onBridge() {
    if (b.reloads != _reloads) {
      // Activity recreated or relaunched (e.g. after Exit): start from a clean list
      _reloads = b.reloads;
      Navigator.of(context).popUntil((r) => r.isFirst);
      _search.clear();
    }
    _checkSettingsRequest();
    setState(() {});
    // A deleted tile takes focus with it: put it back on the list
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted || ModalRoute.of(context)?.isCurrent != true) return;
      final primary = FocusManager.instance.primaryFocus;
      if (primary == null || primary is FocusScopeNode) _focusList();
    });
  }

  /// Java asked for the Settings page: show it on top of the list, once per request.
  void _checkSettingsRequest() {
    if (b.settingsRequests == _settingsRequests) return;
    _settingsRequests = b.settingsRequests;
    _scaffoldKey.currentState?.closeDrawer();
    final navigator = Navigator.of(context);
    navigator.popUntil((r) => r.isFirst);
    navigator.push(MaterialPageRoute<void>(builder: (_) => SettingsScreen(bridge: b)));
  }

  void _focusList() {
    if (_firstTileFocus.context != null) _firstTileFocus.requestFocus();
  }

  void _toast(String msg) {
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(SnackBar(content: Text(msg)));
  }

  Future<void> _saveLog() async {
    final ok = await b.saveLog();
    if (mounted) _toast(ok ? b.s('log_saved') : b.s('error'));
  }

  /// Typing a letter anywhere on the list jumps into the search field (Q25 keyboard).
  KeyEventResult _onKey(FocusNode node, KeyEvent e) {
    if (e is! KeyDownEvent || _searchFocus.hasFocus) return KeyEventResult.ignored;
    if (_scaffoldKey.currentState?.isDrawerOpen ?? false) return KeyEventResult.ignored;
    final ch = e.character;
    if (ch == null || ch.isEmpty || ch.codeUnitAt(0) < 0x20 || ch.trim().isEmpty) return KeyEventResult.ignored;
    if (HardwareKeyboard.instance.isControlPressed || HardwareKeyboard.instance.isAltPressed) {
      return KeyEventResult.ignored;
    }
    _search.text = _search.text + ch;
    _search.selection = TextSelection.collapsed(offset: _search.text.length);
    _searchFocus.requestFocus();
    return KeyEventResult.handled;
  }

  Future<void> _showAppMenu(MidletApp app, Offset at) async {
    final overlay = Overlay.of(context).context.findRenderObject() as RenderBox;
    final action = await showMenu<_AppAction>(
      context: context,
      position: RelativeRect.fromRect(at & const Size(1, 1), Offset.zero & overlay.size),
      items: [
        ContextMenu.item(_AppAction.play, Icons.play_arrow_rounded, b.s('start', 'Play')),
        ContextMenu.item(_AppAction.settings, Icons.tune_rounded, b.s('action_settings')),
        ContextMenu.item(_AppAction.rename, Icons.edit_outlined, b.s('action_context_rename')),
        if (b.shortcutSupported)
          ContextMenu.item(_AppAction.shortcut, Icons.add_to_home_screen_rounded, b.s('action_context_shortcut')),
        if (app.canReinstall) ContextMenu.item(_AppAction.reinstall, Icons.refresh_rounded, b.s('action_reinstall')),
        ContextMenu.destructive(_AppAction.delete, Icons.delete_outline_rounded, b.s('action_context_delete')),
      ],
    );
    switch (action) {
      case _AppAction.play:
        b.launch(app);
      case _AppAction.settings:
        b.openSettings(app);
      case _AppAction.rename:
        _rename(app);
      case _AppAction.shortcut:
        b.addShortcut(app);
      case _AppAction.reinstall:
        b.reinstall(app);
      case _AppAction.delete:
        _delete(app);
      case null:
    }
  }

  Future<void> _rename(MidletApp app) async {
    final ctl = TextEditingController(text: app.title)
      ..selection = TextSelection(baseOffset: 0, extentOffset: app.title.length);
    final title = await showDialog<String>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: Text(b.s('action_context_rename')),
        content: TextField(
          controller: ctl,
          autofocus: true,
          textInputAction: TextInputAction.done,
          onSubmitted: (v) => Navigator.pop(ctx, v),
        ),
        actions: [
          TextButton(onPressed: () => Navigator.pop(ctx), child: Text(b.s('cancel', 'Cancel'))),
          FilledButton(onPressed: () => Navigator.pop(ctx, ctl.text), child: Text(b.s('ok', 'OK'))),
        ],
      ),
    );
    ctl.dispose();
    if (title == null) return;
    if (title.trim().isEmpty) {
      _toast(b.s('error'));
    } else if (title.trim() != app.title) {
      b.rename(app, title.trim());
    }
  }

  Future<void> _delete(MidletApp app) async {
    final ok = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        icon: const Icon(Icons.delete_outline_rounded, color: ContextMenu.destructiveColor, size: 32),
        title: Text(app.title, maxLines: 2, overflow: TextOverflow.ellipsis),
        content: Text(b.s('message_delete')),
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
    if (ok == true) b.delete(app);
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final apps = b.apps.where((a) => a.matches(_query)).toList(growable: false);

    return PopScope(
      canPop: _query.isEmpty,
      onPopInvokedWithResult: (didPop, _) {
        if (!didPop) {
          _search.clear();
          _searchFocus.unfocus();
        }
      },
      child: Focus(
        canRequestFocus: false,
        skipTraversal: true,
        onKeyEvent: _onKey,
        child: Scaffold(
          key: _scaffoldKey,
          drawer: AppDrawer(bridge: b, onSaveLog: _saveLog),
          appBar: AppBar(
            // Same places as File Manager's title bar: default height, title 10dp from the menu button
            titleSpacing: 0,
            centerTitle: false,
            title: Row(
              children: [
                const SizedBox(width: 10),
                Text(b.s('applist_title', 'Applications'), style: const TextStyle(fontSize: 22, fontWeight: FontWeight.bold, letterSpacing: -0.5)),
                const SizedBox(width: 8),
                if (b.loaded && b.apps.isNotEmpty)
                  Container(
                    padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
                    decoration: BoxDecoration(
                      color: theme.colorScheme.primary.withAlpha(36),
                      borderRadius: BorderRadius.circular(8),
                    ),
                    child: Text(
                      '${b.apps.length}',
                      style: TextStyle(fontSize: 13, fontWeight: FontWeight.w700, color: theme.colorScheme.primary),
                    ),
                  ),
              ],
            ),
            actions: [
              PopupMenuButton<int>(
                icon: const Icon(Icons.swap_vert_rounded),
                tooltip: b.s('pref_app_sort_title'),
                onSelected: b.setSort,
                itemBuilder: (_) => [
                  for (var i = 0; i < b.sortEntries.length; i++)
                    ContextMenu.checked(
                      i,
                      b.sortEntries[i],
                      checked: b.sortIndex == i,
                      trailing: b.sortIndex == i
                          ? (b.sortDescending ? Icons.arrow_downward_rounded : Icons.arrow_upward_rounded)
                          : null,
                    ),
                ],
              ),
              IconButton(
                icon: Icon(b.grid ? Icons.view_list_rounded : Icons.grid_view_rounded),
                onPressed: () => b.setGrid(!b.grid),
              ),
              IconButton(icon: const Icon(Icons.add_rounded, size: 28), onPressed: b.install),
              const SizedBox(width: 4),
            ],
          ),
          body: SafeArea(
            top: false,
            child: Column(
              children: [
                Padding(
                  // File Manager's address bar: 48dp tall, 16dp from the sides, 8dp above and below
                  padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 8),
                  child: _SearchBar(
                    controller: _search,
                    focusNode: _searchFocus,
                    hint: b.s('search'),
                    onDown: _focusList,
                  ),
                ),
                Expanded(child: _body(apps)),
              ],
            ),
          ),
        ),
      ),
    );
  }

  Widget _body(List<MidletApp> apps) {
    if (!b.loaded) return const SizedBox.shrink();
    if (b.apps.isEmpty) {
      return _EmptyState(text: b.s('no_data_for_display'), action: b.s('install', 'Install'), onAction: b.install);
    }
    if (apps.isEmpty) return _EmptyState(text: b.s('no_data_for_display'));

    if (b.grid) {
      return GridView.builder(
        padding: const EdgeInsets.fromLTRB(16, 0, 16, 10),
        gridDelegate: const SliverGridDelegateWithMaxCrossAxisExtent(
          maxCrossAxisExtent: 112,
          mainAxisSpacing: 6,
          crossAxisSpacing: 6,
          childAspectRatio: 0.84,
        ),
        itemCount: apps.length,
        itemBuilder: (_, i) => AppGridCard(
          key: ValueKey(apps[i].id),
          app: apps[i],
          autofocus: i == 0,
          focusNode: i == 0 ? _firstTileFocus : null,
          onTap: () => b.launch(apps[i]),
          onMenu: (p) => _showAppMenu(apps[i], p),
        ),
      );
    }
    return ListView.separated(
      padding: const EdgeInsets.fromLTRB(16, 0, 16, 10),
      itemCount: apps.length,
      separatorBuilder: (_, _) => const SizedBox(height: 4),
      itemBuilder: (_, i) => AppListRow(
        key: ValueKey(apps[i].id),
        app: apps[i],
        autofocus: i == 0,
        focusNode: i == 0 ? _firstTileFocus : null,
        onTap: () => b.launch(apps[i]),
        onMenu: (p) => _showAppMenu(apps[i], p),
      ),
    );
  }
}

/// Search field drawn like nfile's address bar card.
class _SearchBar extends StatelessWidget {
  final TextEditingController controller;
  final FocusNode focusNode;
  final String hint;
  final VoidCallback onDown;
  const _SearchBar({required this.controller, required this.focusNode, required this.hint, required this.onDown});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Container(
      height: 48,
      decoration: BoxDecoration(
        color: theme.colorScheme.surfaceContainerHighest.withAlpha(89),
        borderRadius: BorderRadius.circular(12),
        border: Border.all(color: theme.dividerColor.withAlpha(26)),
      ),
      child: Row(
        children: [
          // The 48dp box File Manager's volume button takes
          SizedBox(
            width: 48,
            child: Icon(Icons.search_rounded, size: 20, color: theme.colorScheme.onSurface.withAlpha(153)),
          ),
          // Its path segments are padded 8dp
          const SizedBox(width: 8),
          Expanded(
            // A one-line field has no use for Up/Down: let the D-pad leave it
            child: CallbackShortcuts(
              bindings: {
                const SingleActivator(LogicalKeyboardKey.arrowDown): onDown,
                const SingleActivator(LogicalKeyboardKey.arrowUp): () =>
                    focusNode.focusInDirection(TraversalDirection.up),
              },
              child: TextField(
                controller: controller,
                focusNode: focusNode,
                textInputAction: TextInputAction.search,
                textAlignVertical: TextAlignVertical.center,
                onSubmitted: (_) => onDown(),
                style: TextStyle(fontSize: 14, fontWeight: FontWeight.w500, color: theme.colorScheme.primary),
                decoration: InputDecoration(
                  hintText: hint,
                  filled: false,
                  border: InputBorder.none,
                  enabledBorder: InputBorder.none,
                  focusedBorder: InputBorder.none,
                  isCollapsed: true,
                  // The theme's field padding pushed the text up: the bar centers it
                  contentPadding: EdgeInsets.zero,
                  hintStyle: TextStyle(fontSize: 14, fontWeight: FontWeight.w500, color: theme.hintColor),
                ),
              ),
            ),
          ),
          ListenableBuilder(
            listenable: controller,
            builder: (_, _) => controller.text.isEmpty
                ? const SizedBox(width: 12)
                : IconButton(
                    icon: const Icon(Icons.close_rounded, size: 20),
                    onPressed: () {
                      controller.clear();
                      focusNode.unfocus();
                    },
                  ),
          ),
        ],
      ),
    );
  }
}

class _EmptyState extends StatelessWidget {
  final String text;
  final String? action;
  final VoidCallback? onAction;
  const _EmptyState({required this.text, this.action, this.onAction});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Center(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Container(
            padding: const EdgeInsets.all(20),
            decoration: BoxDecoration(color: theme.colorScheme.primary.withAlpha(20), shape: BoxShape.circle),
            child: Icon(Icons.videogame_asset_off_outlined, size: 44, color: theme.colorScheme.primary),
          ),
          const SizedBox(height: 16),
          Text(
            text,
            style: TextStyle(
              fontSize: 16,
              fontWeight: FontWeight.w600,
              color: theme.colorScheme.onSurface.withAlpha(180),
            ),
          ),
          if (action != null) ...[
            const SizedBox(height: 16),
            FilledButton.icon(
              autofocus: true,
              onPressed: onAction,
              icon: const Icon(Icons.add_rounded),
              label: Text(action!),
            ),
          ],
        ],
      ),
    );
  }
}
