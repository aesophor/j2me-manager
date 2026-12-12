import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import 'config_bridge.dart';
import 'config_dialogs.dart';
import 'dpad.dart';

/// J2ME key codes the Custom layout sends for each key (was KeyCodesActivity). Saved on Back or
/// with Save; Java checks the values and names the first bad field.
class KeyCodesPage extends StatefulWidget {
  final ConfigBridge bridge;
  const KeyCodesPage({super.key, required this.bridge});

  @override
  State<KeyCodesPage> createState() => _KeyCodesPageState();
}

class _KeyCodesPageState extends State<KeyCodesPage> {
  List<KeyCodeEntry> _keys = const [];
  List<TextEditingController> _ctls = const [];
  List<FocusNode> _nodes = const [];

  ConfigBridge get b => widget.bridge;

  @override
  void initState() {
    super.initState();
    b.keyCodes().then((keys) {
      if (!mounted) return;
      setState(() {
        _keys = keys;
        _ctls = [for (final k in keys) TextEditingController(text: '${k.value}')];
        _nodes = [for (final _ in keys) FocusNode()];
      });
    });
  }

  @override
  void dispose() {
    for (final c in _ctls) {
      c.dispose();
    }
    for (final n in _nodes) {
      n.dispose();
    }
    super.dispose();
  }

  void _reset() {
    for (var i = 0; i < _keys.length; i++) {
      _ctls[i].text = '${_keys[i].def}';
    }
  }

  Future<void> _saveAndClose() async {
    if (_keys.isEmpty) {
      Navigator.of(context).pop();
      return;
    }
    final error = await b.setKeyCodes([for (final c in _ctls) c.text]);
    if (!mounted) return;
    if (error == null) {
      Navigator.of(context).pop();
      return;
    }
    toast(context, error.$2);
    if (error.$1 >= 0 && error.$1 < _nodes.length) _nodes[error.$1].requestFocus();
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (didPop, _) {
        if (!didPop) _saveAndClose();
      },
      child: Scaffold(
        appBar: AppBar(
          titleSpacing: 0,
          title: Text(b.s('key_code_settings')),
          actions: [
            IconButton(icon: const Icon(Icons.restart_alt_rounded), tooltip: b.s('reset'), onPressed: _reset),
            Padding(
              padding: const EdgeInsets.only(right: 8),
              child: FilledButton(onPressed: _saveAndClose, child: Text(b.s('save'))),
            ),
          ],
        ),
        body: LayoutBuilder(
          builder: (context, box) {
            final columns = box.maxWidth >= 480 ? 3 : 2;
            final rows = (_keys.length / columns).ceil();
            return ListView.builder(
              padding: const EdgeInsets.fromLTRB(16, 8, 16, 16),
              itemCount: rows,
              itemBuilder: (_, r) => Row(
                children: [
                  for (var c = 0; c < columns; c++)
                    Expanded(
                      child: r * columns + c < _keys.length
                          ? Padding(padding: const EdgeInsets.all(4), child: _field(theme, r * columns + c))
                          : const SizedBox(),
                    ),
                ],
              ),
            );
          },
        ),
      ),
    );
  }

  Widget _field(ThemeData theme, int i) {
    final k = _keys[i];
    return Row(
      children: [
        Container(
          width: 36,
          height: 36,
          alignment: Alignment.center,
          decoration: BoxDecoration(
            color: theme.colorScheme.primary.withAlpha(26),
            borderRadius: BorderRadius.circular(10),
          ),
          child: Text(
            k.label,
            style: TextStyle(fontSize: 17, fontWeight: FontWeight.w700, color: theme.colorScheme.primary),
          ),
        ),
        const SizedBox(width: 8),
        Expanded(
          child: DpadField(
            controller: _ctls[i],
            child: TextField(
              controller: _ctls[i],
              focusNode: _nodes[i],
              autofocus: i == 0,
              textAlign: TextAlign.center,
              keyboardType: const TextInputType.numberWithOptions(signed: true),
              textInputAction: i == _keys.length - 1 ? TextInputAction.done : TextInputAction.next,
              inputFormatters: [
                FilteringTextInputFormatter.allow(RegExp('[-0-9]')),
                LengthLimitingTextInputFormatter(6),
              ],
              decoration: InputDecoration(isDense: true, hintText: '${k.def}'),
              onSubmitted: (_) => i == _keys.length - 1 ? _saveAndClose() : _nodes[i + 1].requestFocus(),
            ),
          ),
        ),
      ],
    );
  }
}
