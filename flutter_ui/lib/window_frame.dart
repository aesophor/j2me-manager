import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

/// Wraps every Flutter page (MaterialApp.builder). System bar insets have one owner: the host
/// activity pads its content view for them (BaseActivity), so any padding Flutter reports is
/// dropped here; counting both left an empty band above the title bar. viewInsets (the soft
/// keyboard, already measured from the padded edge) is kept so pages can move out of its way.
/// The padded strip shows the Android window background, so the page color is sent over to match.
class WindowFrame extends StatefulWidget {
  final Widget child;
  const WindowFrame({super.key, required this.child});

  @override
  State<WindowFrame> createState() => _WindowFrameState();
}

class _WindowFrameState extends State<WindowFrame> {
  static const _channel = MethodChannel('j2me/window');
  int? _sent;

  @override
  Widget build(BuildContext context) {
    // The strip sits above the app bar: use its color
    final theme = Theme.of(context);
    final color = (theme.appBarTheme.backgroundColor ?? theme.scaffoldBackgroundColor).toARGB32();
    if (color != _sent) {
      _sent = color;
      _channel.invokeMethod<void>('setColor', color).catchError((Object _) {});
    }
    // Only padding: viewInsets must stay for the keyboard
    final mq = MediaQuery.of(context);
    return MediaQuery(
      data: mq.copyWith(padding: EdgeInsets.zero, viewPadding: EdgeInsets.zero),
      child: widget.child,
    );
  }
}
