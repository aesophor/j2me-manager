import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../theme.dart';

/// One button of a [HostedDialogState]; [kind] is 'primary', 'text' or 'destructive'.
class HostedButton {
  final String id;
  final String label;
  final String kind;

  HostedButton.fromMap(Map<Object?, Object?> m)
    : id = m['id'] as String,
      label = (m['label'] as String?) ?? '',
      kind = (m['kind'] as String?) ?? 'text';
}

/// What Java wants on screen (HostedDialog.java). Text arrives localized.
class HostedDialogState {
  final int seq;
  final bool visible;
  final String? title;
  final String? message;
  final String? status;
  final bool busy;
  final String? icon;
  final String? symbol;
  final List<HostedButton> buttons;

  HostedDialogState.fromMap(Map<Object?, Object?> m)
    : seq = m['seq'] as int,
      visible = (m['visible'] as bool?) ?? false,
      title = m['title'] as String?,
      message = m['message'] as String?,
      status = m['status'] as String?,
      busy = (m['busy'] as bool?) ?? false,
      icon = m['icon'] as String?,
      symbol = m['symbol'] as String?,
      buttons = [
        for (final b in (m['buttons'] as List<Object?>?) ?? const []) HostedButton.fromMap(b as Map<Object?, Object?>),
      ];
}

/// Mirrors one Java HostedDialog channel ('j2me/installer', 'j2me/startup'). Java pushes "state";
/// pushes sent before this handler existed are lost, so it also asks for the current one.
class HostedDialogChannel extends ChangeNotifier {
  final MethodChannel _channel;
  HostedDialogState? state;

  /// The last visible state, kept so a closing dialog does not go blank.
  HostedDialogState? shown;

  HostedDialogChannel(String name) : _channel = MethodChannel(name) {
    _channel.setMethodCallHandler((call) async {
      if (call.method == 'state') _set(call.arguments as Map<Object?, Object?>);
      return null;
    });
    refresh();
  }

  Future<void> refresh() async {
    try {
      final r = await _channel.invokeMethod<Map<Object?, Object?>>('getState');
      if (r != null) _set(r);
    } on MissingPluginException {
      // No activity attached yet: its attach pushes the state
    } catch (e) {
      debugPrint('${_channel.name} getState failed: $e');
    }
  }

  void _set(Map<Object?, Object?> m) {
    final s = HostedDialogState.fromMap(m);
    // A getState reply can arrive after a newer push
    if (state != null && s.seq < state!.seq) return;
    state = s;
    if (s.visible) shown = s;
    notifyListeners();
  }

  /// False if Java did not get it (no activity attached).
  Future<bool> choose(String id) async {
    final s = state;
    if (s == null || !s.visible) return false;
    try {
      await _channel.invokeMethod<void>('choose', {'seq': s.seq, 'id': id});
      return true;
    } catch (_) {
      return false;
    }
  }

  @override
  void dispose() {
    _channel.setMethodCallHandler(null);
    super.dispose();
  }
}

/// Shows the Java-driven dialogs over the launcher. Mount it under the Navigator (MaterialApp.home).
/// Each channel gets its own dialog route, pushed and removed as its state says; if something
/// else pops it (HomeScreen clears the stack when the activity reattaches) it is pushed again.
class DialogHost extends StatefulWidget {
  final List<String> channels;
  final Widget child;
  const DialogHost({super.key, required this.channels, required this.child});

  @override
  State<DialogHost> createState() => _DialogHostState();
}

class _DialogHostState extends State<DialogHost> {
  late final List<_Slot> _slots = [for (final name in widget.channels) _Slot(HostedDialogChannel(name), this)];

  @override
  void initState() {
    super.initState();
    for (final s in _slots) {
      s.channel.addListener(s.schedule);
      s.schedule();
    }
  }

  @override
  void dispose() {
    for (final s in _slots) {
      s.channel.removeListener(s.schedule);
      s.channel.dispose();
    }
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => widget.child;
}

class _Slot {
  final HostedDialogChannel channel;
  final _DialogHostState host;
  Route<void>? _route;
  bool _scheduled = false;

  _Slot(this.channel, this.host);

  /// Routes can't change mid-build: sync after the frame.
  void schedule() {
    if (_scheduled) return;
    _scheduled = true;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      _scheduled = false;
      _sync();
    });
    WidgetsBinding.instance.ensureVisualUpdate();
  }

  void _sync() {
    if (!host.mounted) return;
    final visible = channel.state?.visible ?? false;
    final navigator = Navigator.of(host.context);
    if (visible && _route == null) {
      final route = DialogRoute<void>(
        context: host.context,
        barrierDismissible: false,
        builder: (_) => _HostedDialogView(channel: channel),
      );
      _route = route;
      navigator.push(route).then((_) {
        if (identical(_route, route)) {
          // Popped by someone else: show it again if Java still wants it
          _route = null;
          schedule();
        }
      });
    } else if (!visible && _route != null) {
      final route = _route!;
      _route = null;
      if (route.isActive) navigator.removeRoute(route);
    }
  }
}

class _HostedDialogView extends StatefulWidget {
  final HostedDialogChannel channel;
  const _HostedDialogView({required this.channel});

  @override
  State<_HostedDialogView> createState() => _HostedDialogViewState();
}

class _HostedDialogViewState extends State<_HostedDialogView> {
  final _scroll = ScrollController();
  final _preferred = FocusNode();
  final _content = FocusNode(skipTraversal: true);
  int? _focusedSeq;

  /// Seq of the state a button was pressed on: no second press until Java answers.
  int? _pressedSeq;

  @override
  void dispose() {
    _scroll.dispose();
    _preferred.dispose();
    _content.dispose();
    super.dispose();
  }

  /// Up/Down scroll a long message while focus stays on the buttons; at the ends they move focus.
  KeyEventResult _onKey(FocusNode node, KeyEvent e) {
    if (e is! KeyDownEvent && e is! KeyRepeatEvent) return KeyEventResult.ignored;
    if (!_scroll.hasClients) return KeyEventResult.ignored;
    final pos = _scroll.position;
    double delta;
    if (e.logicalKey == LogicalKeyboardKey.arrowDown) {
      delta = 48;
    } else if (e.logicalKey == LogicalKeyboardKey.arrowUp) {
      delta = -48;
    } else if (e.logicalKey == LogicalKeyboardKey.pageDown) {
      delta = pos.viewportDimension * 0.8;
    } else if (e.logicalKey == LogicalKeyboardKey.pageUp) {
      delta = -pos.viewportDimension * 0.8;
    } else {
      return KeyEventResult.ignored;
    }
    final target = (pos.pixels + delta).clamp(pos.minScrollExtent, pos.maxScrollExtent);
    if (target == pos.pixels) return KeyEventResult.ignored;
    _scroll.animateTo(target, duration: const Duration(milliseconds: 120), curve: Curves.easeOut);
    return KeyEventResult.handled;
  }

  IconData _symbol(String? s) => switch (s) {
    'error' => Icons.error_outline_rounded,
    'warning' => Icons.warning_amber_rounded,
    'folder' => Icons.folder_outlined,
    _ => Icons.download_rounded,
  };

  Widget _icon(HostedDialogState s, ThemeData theme) {
    final path = s.icon;
    final color = s.symbol == 'error' ? ContextMenu.destructiveColor : theme.colorScheme.primary;
    final fallback = Icon(_symbol(s.symbol), color: color, size: 32);
    if (path == null || path.isEmpty || !File(path).existsSync()) return fallback;
    return ClipRRect(
      borderRadius: BorderRadius.circular(10),
      child: Image.file(
        File(path),
        width: 48,
        height: 48,
        fit: BoxFit.contain,
        filterQuality: FilterQuality.medium,
        errorBuilder: (_, _, _) => fallback,
      ),
    );
  }

  Widget _button(HostedDialogState s, HostedButton b, HostedButton? preferred) {
    final enabled = _pressedSeq != s.seq;
    Future<void> press() async {
      setState(() => _pressedSeq = s.seq);
      if (!await widget.channel.choose(b.id) && mounted) setState(() => _pressedSeq = null);
    }

    final focus = identical(b, preferred) ? _preferred : null;
    final child = Text(b.label);
    return switch (b.kind) {
      'primary' => FilledButton(focusNode: focus, onPressed: enabled ? press : null, child: child),
      'destructive' => FilledButton(
        focusNode: focus,
        style: FilledButton.styleFrom(backgroundColor: ContextMenu.destructiveColor, foregroundColor: Colors.white),
        onPressed: enabled ? press : null,
        child: child,
      ),
      _ => TextButton(focusNode: focus, onPressed: enabled ? press : null, child: child),
    };
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return PopScope(
      // Not cancelable, like the native dialogs it replaces
      canPop: false,
      child: ListenableBuilder(
        listenable: widget.channel,
        builder: (context, _) {
          final s = widget.channel.shown;
          if (s == null) return const SizedBox.shrink();
          final buttons = s.buttons;
          final preferred = buttons.isEmpty
              ? null
              : buttons.firstWhere((b) => b.kind == 'primary', orElse: () => buttons.last);
          if (_focusedSeq != s.seq) {
            // New state, new buttons: put focus on the main one (or on the dialog while it works)
            _focusedSeq = s.seq;
            WidgetsBinding.instance.addPostFrameCallback((_) {
              if (!mounted) return;
              if (preferred != null && _preferred.context != null) {
                _preferred.requestFocus();
              } else {
                _content.requestFocus();
              }
            });
          }
          final message = s.message;
          final status = s.status;
          return Focus(
            focusNode: _content,
            onKeyEvent: _onKey,
            child: AlertDialog(
              icon: _icon(s, theme),
              title: s.title == null ? null : Text(s.title!, maxLines: 2, overflow: TextOverflow.ellipsis),
              content: SizedBox(
                width: double.maxFinite,
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    if (message != null && message.isNotEmpty)
                      Flexible(
                        child: SingleChildScrollView(
                          controller: _scroll,
                          child: Text(message, style: const TextStyle(fontSize: 15, height: 1.35)),
                        ),
                      ),
                    if (status != null && status.isNotEmpty) ...[
                      if (message != null && message.isNotEmpty) const SizedBox(height: 16),
                      if (s.busy) ...[
                        ClipRRect(borderRadius: BorderRadius.circular(4), child: const LinearProgressIndicator()),
                        const SizedBox(height: 10),
                      ],
                      Text(
                        status,
                        textAlign: TextAlign.center,
                        style: TextStyle(
                          fontWeight: FontWeight.w600,
                          color: s.busy ? theme.colorScheme.onSurface.withAlpha(180) : theme.colorScheme.primary,
                        ),
                      ),
                    ],
                  ],
                ),
              ),
              actions: buttons.isEmpty ? null : [for (final b in buttons) _button(s, b, preferred)],
            ),
          );
        },
      ),
    );
  }
}
