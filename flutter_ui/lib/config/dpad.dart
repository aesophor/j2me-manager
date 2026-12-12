import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

/// Lets the D-pad leave a text field. Flutter's text shortcuts keep every arrow key inside the
/// field (Up/Down jump to the start/end), which traps focus on a device with no touch screen.
/// Up/Down always leave a single-line field, and a multi-line one from its first/last line;
/// Left/Right leave when the caret is already at that end.
class DpadField extends StatelessWidget {
  final TextEditingController controller;
  final bool multiline;
  final Widget child;

  const DpadField({super.key, required this.controller, this.multiline = false, required this.child});

  KeyEventResult _onKey(FocusNode node, KeyEvent e) {
    if (e is KeyUpEvent) return KeyEventResult.ignored;
    final text = controller.text;
    final sel = controller.selection;
    final caret = sel.isValid ? sel.extentOffset.clamp(0, text.length) : text.length;
    final TraversalDirection? dir = switch (e.logicalKey) {
      LogicalKeyboardKey.arrowUp when !multiline || !text.substring(0, caret).contains('\n') => TraversalDirection.up,
      LogicalKeyboardKey.arrowDown when !multiline || !text.substring(caret).contains('\n') => TraversalDirection.down,
      LogicalKeyboardKey.arrowLeft when sel.isCollapsed && caret == 0 => TraversalDirection.left,
      LogicalKeyboardKey.arrowRight when sel.isCollapsed && caret == text.length => TraversalDirection.right,
      _ => null,
    };
    if (dir == null) return KeyEventResult.ignored;
    final focus = FocusManager.instance.primaryFocus;
    if (focus != null && focus.focusInDirection(dir)) return KeyEventResult.handled;
    // Nothing that way: Up/Down of a single-line field would only move the caret, keep it still
    return !multiline && (dir == TraversalDirection.up || dir == TraversalDirection.down)
        ? KeyEventResult.handled
        : KeyEventResult.ignored;
  }

  @override
  Widget build(BuildContext context) =>
      Focus(canRequestFocus: false, skipTraversal: true, onKeyEvent: _onKey, child: child);
}

/// A slider adjusted with Left/Right only, so Up/Down move focus on. Material sliders take all
/// four arrows unless the navigation mode is directional.
class DpadSlider extends StatelessWidget {
  final Slider slider;
  const DpadSlider(this.slider, {super.key});

  @override
  Widget build(BuildContext context) => MediaQuery(
    data: MediaQuery.of(context).copyWith(navigationMode: NavigationMode.directional),
    child: slider,
  );
}
