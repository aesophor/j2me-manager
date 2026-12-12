import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import 'config_bridge.dart';

/// A key of the phone keypad: [code] is the J2ME key code (Canvas / KeyMapper constants).
typedef _Key = ({int code, String label, String desc});

// The keypad of the old activity_keymapper.xml: game / soft / navigation keys, then digits.
const List<List<_Key>> _navRows = [
  [
    (code: -13, label: 'A', desc: 'Game A'),
    (code: 0, label: 'M', desc: 'Menu (emulator options)'),
    (code: -14, label: 'B', desc: 'Game B'),
  ],
  [
    (code: -6, label: 'L', desc: 'Left soft key'),
    (code: -1, label: '↑', desc: 'Up'),
    (code: -7, label: 'R', desc: 'Right soft key'),
  ],
  [(code: -3, label: '←', desc: 'Left'), (code: -5, label: 'F', desc: 'Fire'), (code: -4, label: '→', desc: 'Right')],
  [
    (code: -10, label: 'D', desc: 'Call'),
    (code: -2, label: '↓', desc: 'Down'),
    (code: -11, label: 'C', desc: 'End call'),
  ],
];
const List<List<_Key>> _numRows = [
  [(code: 49, label: '1', desc: '1'), (code: 50, label: '2', desc: '2'), (code: 51, label: '3', desc: '3')],
  [(code: 52, label: '4', desc: '4'), (code: 53, label: '5', desc: '5'), (code: 54, label: '6', desc: '6')],
  [(code: 55, label: '7', desc: '7'), (code: 56, label: '8', desc: '8'), (code: 57, label: '9', desc: '9')],
  [(code: 42, label: '*', desc: 'Star'), (code: 48, label: '0', desc: '0'), (code: 35, label: '#', desc: 'Pound')],
];
const int _menuKey = 0;

/// ConfigActivity.CAPTURE_TIMEOUT_MS: Java drops the capture after this, the page counts it down.
const Duration _captureTimeout = Duration(seconds: 5);

/// Hardware key -> J2ME key bindings (was KeyMapperActivity). Pick a keypad key, then press the
/// hardware key for it. The press is caught natively (ConfigActivity.dispatchKeyEvent) so the map
/// keeps Android key codes; the page only arms the capture and shows the result. While armed every
/// key binds (Back and Enter too), so the capture is cancelled by touching the key again or by
/// the timeout.
class KeyMapperPage extends StatefulWidget {
  final ConfigBridge bridge;
  const KeyMapperPage({super.key, required this.bridge});

  @override
  State<KeyMapperPage> createState() => _KeyMapperPageState();
}

class _KeyMapperPageState extends State<KeyMapperPage> with SingleTickerProviderStateMixin {
  late final _countdown = AnimationController(vsync: this, duration: _captureTimeout);
  List<KeyBinding> _bindings = const [];
  _Key _focused = _navRows[0][0];

  /// J2ME key waiting for a hardware key.
  int? _armed;

  ConfigBridge get b => widget.bridge;

  @override
  void initState() {
    super.initState();
    b.onKeyCaptured = _onCaptured;
    b.keyMappings().then((m) {
      if (mounted) setState(() => _bindings = m);
    });
  }

  @override
  void dispose() {
    b.onKeyCaptured = null;
    if (_armed != null) b.captureKey(null);
    _countdown.dispose();
    super.dispose();
  }

  void _onCaptured(List<KeyBinding>? mappings) {
    if (!mounted) return;
    _countdown.reset();
    setState(() {
      _armed = null;
      if (mappings != null) _bindings = mappings;
    });
  }

  void _arm(int code) {
    setState(() => _armed = code);
    // Display only: Java's own timer ends the capture and answers with keyCaptured(null)
    _countdown.forward(from: 0);
    b.captureKey(code);
  }

  void _cancel() {
    _countdown.reset();
    setState(() => _armed = null);
    b.captureKey(null);
  }

  void _tap(_Key k) {
    setState(() => _focused = k);
    if (_armed == k.code) {
      _cancel();
    } else {
      _arm(k.code);
    }
  }

  Future<void> _clear(_Key k) async {
    if (_armed != null) return;
    final m = await b.clearKey(k.code);
    if (mounted) setState(() => _bindings = m);
  }

  Future<void> _reset() async {
    final ok = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: Text(b.s('pref_map_keys')),
        content: Text('${b.s('reset_mapping')}?'),
        actions: [
          TextButton(onPressed: () => Navigator.pop(ctx, false), child: Text(b.s('cancel', 'Cancel'))),
          FilledButton(autofocus: true, onPressed: () => Navigator.pop(ctx, true), child: Text(b.s('reset_mapping'))),
        ],
      ),
    );
    if (ok != true) return;
    final m = await b.resetKeyMappings();
    if (mounted) setState(() => _bindings = m);
  }

  List<KeyBinding> _boundTo(int code) => [
    for (final x in _bindings)
      if (x.j2me == code) x,
  ];

  bool get _hasMenu => _bindings.any((x) => x.j2me == _menuKey);

  /// Back without the menu key bound: warn, as the old screen did, since the game could then
  /// never reach the emulator options.
  Future<void> _onPop(bool didPop, Object? _) async {
    if (didPop) return;
    if (_armed != null) {
      _cancel();
      return;
    }
    final leave = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        icon: const Icon(Icons.warning_amber_rounded, color: Colors.orange),
        title: Text(b.s('warning')),
        content: Text(b.s('alert_map_menu')),
        actions: [
          TextButton(onPressed: () => Navigator.pop(ctx, true), child: Text(b.s('save'))),
          FilledButton(
            autofocus: true,
            onPressed: () => Navigator.pop(ctx, false),
            child: Text(b.s('cancel', 'Cancel')),
          ),
        ],
      ),
    );
    if (leave == true && mounted) Navigator.of(context).pop();
  }

  @override
  Widget build(BuildContext context) {
    return PopScope(
      canPop: _armed == null && _hasMenu,
      onPopInvokedWithResult: _onPop,
      child: Scaffold(
        appBar: AppBar(
          titleSpacing: 0,
          title: Text(b.s('pref_map_keys')),
          actions: [
            // Del / long-press do the same; this one needs only the D-pad (it acts on the last focused key)
            IconButton(
              icon: const Icon(Icons.backspace_outlined),
              tooltip: 'Clear ${_focused.desc}',
              onPressed: _armed == null ? () => _clear(_focused) : null,
            ),
            Padding(
              padding: const EdgeInsets.only(right: 8),
              child: TextButton.icon(
                onPressed: _armed == null ? _reset : null,
                icon: const Icon(Icons.restart_alt_rounded),
                label: Text(b.s('reset_mapping')),
              ),
            ),
          ],
        ),
        body: CallbackShortcuts(
          bindings: {
            const SingleActivator(LogicalKeyboardKey.backspace): () => _clear(_focused),
            const SingleActivator(LogicalKeyboardKey.delete): () => _clear(_focused),
          },
          child: LayoutBuilder(
            builder: (context, box) {
              final wide = box.maxWidth >= 460;
              final pads = [_pad(_navRows, first: true), _pad(_numRows)];
              return ListView(
                padding: const EdgeInsets.fromLTRB(16, 8, 16, 16),
                children: [
                  AnimatedBuilder(
                    animation: _countdown,
                    builder: (context, _) => _StatusCard(
                      b: b,
                      k: _focused,
                      armed: _armed != null,
                      left: 1 - _countdown.value,
                      bound: _boundTo(_focused.code),
                    ),
                  ),
                  const SizedBox(height: 10),
                  if (wide)
                    Row(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Expanded(child: pads[0]),
                        const SizedBox(width: 12),
                        Expanded(child: pads[1]),
                      ],
                    )
                  else ...[
                    pads[0],
                    const SizedBox(height: 12),
                    pads[1],
                  ],
                ],
              );
            },
          ),
        ),
      ),
    );
  }

  Widget _pad(List<List<_Key>> rows, {bool first = false}) => Column(
    children: [
      for (final row in rows)
        Row(
          children: [
            for (final k in row)
              Expanded(
                child: Padding(
                  padding: const EdgeInsets.all(3),
                  child: _KeyCell(
                    k: k,
                    bound: _boundTo(k.code),
                    armed: _armed == k.code,
                    autofocus: first && identical(k, rows[0][0]),
                    onTap: () => _tap(k),
                    onLongPress: () => _clear(k),
                    onFocus: () => setState(() => _focused = k),
                  ),
                ),
              ),
          ],
        ),
    ],
  );
}

/// What the focused key is bound to, or the "press a key" prompt while capturing.
class _StatusCard extends StatelessWidget {
  final ConfigBridge b;
  final _Key k;
  final bool armed;

  /// Share of the capture timeout still left (1..0), while [armed].
  final double left;
  final List<KeyBinding> bound;

  const _StatusCard({required this.b, required this.k, required this.armed, required this.left, required this.bound});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final primary = theme.colorScheme.primary;
    final muted = theme.colorScheme.onSurface.withAlpha(153);
    final current = bound.isEmpty
        ? b.s('mapping_dialog_key_not_specified')
        : bound.map((x) => x.name.replaceFirst('KEYCODE_', '')).join(', ');
    return AnimatedContainer(
      duration: const Duration(milliseconds: 150),
      padding: const EdgeInsets.fromLTRB(14, 10, 14, 10),
      decoration: BoxDecoration(
        color: armed ? primary.withAlpha(40) : theme.colorScheme.surface.withAlpha(128),
        borderRadius: BorderRadius.circular(16),
        border: Border.all(color: armed ? primary : theme.colorScheme.outline.withAlpha(26), width: armed ? 2 : 1),
      ),
      child: Row(
        children: [
          Container(
            width: 44,
            height: 44,
            alignment: Alignment.center,
            decoration: BoxDecoration(
              color: armed ? primary : primary.withAlpha(26),
              borderRadius: BorderRadius.circular(12),
            ),
            child: Text(
              k.label,
              style: TextStyle(
                fontSize: 22,
                fontWeight: FontWeight.w700,
                color: armed ? theme.colorScheme.onPrimary : primary,
              ),
            ),
          ),
          const SizedBox(width: 14),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  armed ? '${b.s('mapping_dialog_title')}: ${k.desc}' : k.desc,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: TextStyle(fontWeight: FontWeight.w700, fontSize: 16, color: armed ? primary : null),
                ),
                Text(
                  b.sf('mapping_dialog_message', current),
                  maxLines: 2,
                  overflow: TextOverflow.ellipsis,
                  style: TextStyle(fontSize: 13, color: muted),
                ),
                Text(
                  armed
                      ? 'Any key binds · tap to cancel · ${(left * _captureTimeout.inSeconds).ceil()} s'
                      : 'Enter: bind · Del: clear',
                  style: TextStyle(fontSize: 12, fontWeight: FontWeight.w600, color: primary.withAlpha(200)),
                ),
                if (armed) ...[
                  const SizedBox(height: 6),
                  ClipRRect(
                    borderRadius: BorderRadius.circular(2),
                    child: LinearProgressIndicator(value: left, minHeight: 3),
                  ),
                ],
              ],
            ),
          ),
        ],
      ),
    );
  }
}

class _KeyCell extends StatelessWidget {
  final _Key k;
  final List<KeyBinding> bound;
  final bool armed, autofocus;
  final VoidCallback onTap, onLongPress, onFocus;

  const _KeyCell({
    required this.k,
    required this.bound,
    required this.armed,
    required this.autofocus,
    required this.onTap,
    required this.onLongPress,
    required this.onFocus,
  });

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final fg = armed ? scheme.onPrimary : null;
    final binding = armed ? '…' : (bound.isEmpty ? '—' : bound.map((x) => x.shortName).join(', '));
    return Material(
      color: armed ? scheme.primary : scheme.surface.withAlpha(128),
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(14),
        side: BorderSide(color: scheme.outline.withAlpha(armed ? 0 : 40)),
      ),
      clipBehavior: Clip.antiAlias,
      child: InkWell(
        autofocus: autofocus,
        onTap: onTap,
        onLongPress: onLongPress,
        onFocusChange: (f) {
          if (f) onFocus();
        },
        child: Builder(
          builder: (context) {
            // Strong ring on the focused key: the D-pad is the main way around this page
            final focused = Focus.of(context).hasPrimaryFocus;
            return Container(
              height: 62,
              padding: const EdgeInsets.symmetric(horizontal: 4),
              decoration: BoxDecoration(
                borderRadius: BorderRadius.circular(14),
                border: focused ? Border.all(color: armed ? scheme.onPrimary : scheme.primary, width: 2.5) : null,
              ),
              child: Column(
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  Text(
                    k.label,
                    style: TextStyle(fontSize: 20, fontWeight: FontWeight.w700, color: fg ?? scheme.primary),
                  ),
                  Text(
                    binding,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: TextStyle(
                      fontSize: 11,
                      fontWeight: FontWeight.w600,
                      color: fg ?? scheme.onSurface.withAlpha(bound.isEmpty ? 100 : 180),
                    ),
                  ),
                ],
              ),
            );
          },
        ),
      ),
    );
  }
}
