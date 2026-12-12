import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../bridge.dart';

/// The MIDlet's own icon on a tinted rounded tile (nfile's file-type tile).
/// J2ME icons are tiny pixel art, so they are scaled without smoothing.
class AppIcon extends StatelessWidget {
  final MidletApp app;
  final double size;
  const AppIcon({super.key, required this.app, required this.size});

  @override
  Widget build(BuildContext context) {
    final primary = Theme.of(context).colorScheme.primary;
    final fallback = Icon(Icons.videogame_asset_rounded, size: size * 0.55, color: primary);
    final path = app.icon;
    return Container(
      width: size,
      height: size,
      decoration: BoxDecoration(color: primary.withAlpha(26), borderRadius: BorderRadius.circular(size * 0.25)),
      alignment: Alignment.center,
      child: path == null
          ? fallback
          : Padding(
              padding: EdgeInsets.all(size * 0.14),
              child: Image.file(
                File(path),
                fit: BoxFit.contain,
                width: double.infinity,
                height: double.infinity,
                filterQuality: FilterQuality.none,
                gaplessPlayback: true,
                errorBuilder: (_, _, _) => fallback,
              ),
            ),
    );
  }
}

/// Shared tap / long-press / keyboard handling and focus ring for both layouts.
class _TileFrame extends StatefulWidget {
  final VoidCallback onTap;
  final void Function(Offset globalPosition) onMenu;
  final double radius;
  final bool autofocus;
  final FocusNode? focusNode;
  final Widget child;

  const _TileFrame({
    required this.onTap,
    required this.onMenu,
    required this.radius,
    required this.autofocus,
    required this.focusNode,
    required this.child,
  });

  @override
  State<_TileFrame> createState() => _TileFrameState();
}

class _TileFrameState extends State<_TileFrame> {
  bool _focused = false;
  Offset? _pressAt;

  // The ring only shows in keyboard mode; redraw when the first key press switches to it
  void _onHighlightMode(FocusHighlightMode _) {
    if (_focused && mounted) setState(() {});
  }

  @override
  void initState() {
    super.initState();
    FocusManager.instance.addHighlightModeListener(_onHighlightMode);
  }

  @override
  void dispose() {
    FocusManager.instance.removeHighlightModeListener(_onHighlightMode);
    super.dispose();
  }

  void _menuFromKeyboard() {
    final box = context.findRenderObject() as RenderBox?;
    if (box == null) return;
    widget.onMenu(box.localToGlobal(box.size.center(Offset.zero)));
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final showRing = _focused && FocusManager.instance.highlightMode == FocusHighlightMode.traditional;
    final shape = RoundedRectangleBorder(borderRadius: BorderRadius.circular(widget.radius));
    return CallbackShortcuts(
      bindings: {
        const SingleActivator(LogicalKeyboardKey.contextMenu): _menuFromKeyboard,
        const SingleActivator(LogicalKeyboardKey.f10, shift: true): _menuFromKeyboard,
        // For keyboards without a Menu key (Q25)
        const SingleActivator(LogicalKeyboardKey.enter, shift: true): _menuFromKeyboard,
        const SingleActivator(LogicalKeyboardKey.enter, alt: true): _menuFromKeyboard,
      },
      child: AnimatedContainer(
        duration: const Duration(milliseconds: 120),
        decoration: ShapeDecoration(
          color: showRing ? theme.colorScheme.primary.withAlpha(30) : theme.colorScheme.surface,
          shape: shape.copyWith(
            side: BorderSide(
              color: showRing ? theme.colorScheme.primary : theme.dividerColor.withAlpha(26),
              width: showRing ? 2 : 1,
            ),
          ),
        ),
        child: Material(
          type: MaterialType.transparency,
          child: InkWell(
            customBorder: shape,
            autofocus: widget.autofocus,
            focusNode: widget.focusNode,
            onFocusChange: (f) => setState(() => _focused = f),
            onTap: widget.onTap,
            onTapDown: (d) => _pressAt = d.globalPosition,
            onLongPress: () => _pressAt == null ? _menuFromKeyboard() : widget.onMenu(_pressAt!),
            child: widget.child,
          ),
        ),
      ),
    );
  }
}

/// Grid card, like nfile's Recents cards.
class AppGridCard extends StatelessWidget {
  final MidletApp app;
  final VoidCallback onTap;
  final void Function(Offset) onMenu;
  final bool autofocus;
  final FocusNode? focusNode;

  const AppGridCard({
    super.key,
    required this.app,
    required this.onTap,
    required this.onMenu,
    this.autofocus = false,
    this.focusNode,
  });

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final muted = theme.textTheme.bodySmall?.color?.withAlpha(150);
    return _TileFrame(
      onTap: onTap,
      onMenu: onMenu,
      radius: 14,
      autofocus: autofocus,
      focusNode: focusNode,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Expanded(
            child: Container(
              margin: const EdgeInsets.all(4),
              decoration: BoxDecoration(
                color: theme.colorScheme.primary.withAlpha(14),
                borderRadius: BorderRadius.circular(11),
              ),
              alignment: Alignment.center,
              child: LayoutBuilder(
                builder: (_, c) => AppIcon(app: app, size: (c.biggest.shortestSide * 0.72).clamp(32.0, 96.0)),
              ),
            ),
          ),
          Padding(
            padding: const EdgeInsets.fromLTRB(8, 0, 8, 6),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  app.title,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: const TextStyle(fontWeight: FontWeight.w600, fontSize: 13),
                ),
                const SizedBox(height: 2),
                Row(
                  children: [
                    Expanded(
                      child: Text(
                        app.author,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: TextStyle(fontSize: 11, color: muted),
                      ),
                    ),
                    if (app.version.isNotEmpty)
                      Padding(
                        padding: const EdgeInsets.only(left: 4),
                        child: Text(
                          app.version,
                          style: TextStyle(
                            fontSize: 11,
                            fontWeight: FontWeight.w600,
                            color: theme.colorScheme.primary.withAlpha(200),
                          ),
                        ),
                      ),
                  ],
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

/// List row, like nfile's folder rows.
class AppListRow extends StatelessWidget {
  final MidletApp app;
  final VoidCallback onTap;
  final void Function(Offset) onMenu;
  final bool autofocus;

  final FocusNode? focusNode;

  const AppListRow({
    super.key,
    required this.app,
    required this.onTap,
    required this.onMenu,
    this.autofocus = false,
    this.focusNode,
  });

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final muted = theme.textTheme.bodySmall?.color?.withAlpha(150);
    final sub = [app.author, if (app.version.isNotEmpty) 'v${app.version}'].where((e) => e.isNotEmpty).join('  ·  ');
    return _TileFrame(
      onTap: onTap,
      onMenu: onMenu,
      radius: 12,
      autofocus: autofocus,
      focusNode: focusNode,
      child: Padding(
        padding: const EdgeInsets.fromLTRB(6, 5, 0, 5),
        child: Row(
          children: [
            AppIcon(app: app, size: 36),
            const SizedBox(width: 12),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    app.title,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(fontWeight: FontWeight.w600, fontSize: 14),
                  ),
                  if (sub.isNotEmpty) ...[
                    const SizedBox(height: 1),
                    Text(
                      sub,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: TextStyle(fontSize: 12, color: muted),
                    ),
                  ],
                ],
              ),
            ),
            // Pointer only; keyboard users get the menu key on the row
            ExcludeFocus(
              child: Builder(
                builder: (ctx) => IconButton(
                  icon: const Icon(Icons.more_vert, size: 20),
                  visualDensity: VisualDensity.compact,
                  onPressed: () {
                    final box = ctx.findRenderObject() as RenderBox;
                    onMenu(box.localToGlobal(box.size.bottomCenter(Offset.zero)));
                  },
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}
