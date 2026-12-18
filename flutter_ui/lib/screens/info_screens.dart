import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import 'screens_bridge.dart';

Future<void> _open(BuildContext context, String url) async {
  if (await ScreensBridge.instance.openUrl(url) || !context.mounted) return;
  ScaffoldMessenger.of(context)
    ..hideCurrentSnackBar()
    ..showSnackBar(SnackBar(content: Text('${ScreensBridge.instance.s('error')}: $url')));
}

/// About, laid out like File Manager's: the icon in glowing rings, name and version badge,
/// a description card, the highlights grid, share / source / upstream / licenses rows and
/// the credits. The rows are D-pad reachable; the rest is read-only.
class AboutScreen extends StatefulWidget {
  const AboutScreen({super.key});

  @override
  State<AboutScreen> createState() => _AboutScreenState();
}

class _AboutScreenState extends State<AboutScreen> {
  final _sb = ScreensBridge.instance;
  final _scroll = ScrollController();
  AboutInfo? _info;

  static const _shareText =
      'Check out J2ME Manager, a J2ME runtime for Android: https://github.com/aesophor/j2me-manager';

  static const _highlights = [
    (icon: Icons.bolt_rounded, title: 'Runs on ART', subtitle: 'Games are translated to DEX, not emulated'),
    (icon: Icons.view_in_ar_outlined, title: '3D Games', subtitle: 'M3G & Mascot Capsule'),
    (icon: Icons.music_note_outlined, title: 'Sound', subtitle: 'MIDI with soundbanks, tones & recording'),
    (
      icon: Icons.phone_android_outlined,
      title: 'Vendor APIs',
      subtitle: 'Nokia, Siemens, Samsung, Sony Ericsson & more',
    ),
    (icon: Icons.tune_rounded, title: 'Per-game Settings', subtitle: 'Resolution, fonts, shaders & profiles'),
    (icon: Icons.sports_esports_outlined, title: 'Keys & Gamepad', subtitle: 'D-pad, keypad & controller mapping'),
  ];

  @override
  void initState() {
    super.initState();
    _sb.loadStrings();
    _sb.about().then((i) {
      if (mounted) setState(() => _info = i);
    });
  }

  @override
  void dispose() {
    _scroll.dispose();
    super.dispose();
  }

  Future<void> _share() async {
    if (await _sb.share(_shareText) || !mounted) return;
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(SnackBar(content: Text(_sb.s('error'))));
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final cs = theme.colorScheme;
    final dark = theme.brightness == Brightness.dark;
    final cardBg = dark ? Colors.white.withAlpha(10) : Colors.black.withAlpha(8);
    final border = dark ? Colors.white.withAlpha(20) : Colors.black.withAlpha(20);
    final info = _info;
    return ListenableBuilder(
      listenable: _sb,
      builder: (context, _) => Scaffold(
        // Just the back button: the icon, name and version below are the page header
        appBar: AppBar(),
        body: info == null
            ? const SizedBox.shrink()
            // Not a lazy ListView: the rows are far down and must exist from the start, or
            // nothing has focus and the keys can't move through (and scroll) the page
            : SingleChildScrollView(
                controller: _scroll,
                padding: const EdgeInsets.fromLTRB(20, 4, 20, 40),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    Center(child: _icon(info, cs, dark)),
                    const SizedBox(height: 20),
                    Text(
                      _sb.s('app_name', 'J2ME'),
                      textAlign: TextAlign.center,
                      style: theme.textTheme.headlineMedium?.copyWith(fontWeight: FontWeight.bold, letterSpacing: 0.8),
                    ),
                    const SizedBox(height: 6),
                    Center(
                      child: Container(
                        padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 6),
                        decoration: BoxDecoration(
                          color: cs.primary.withAlpha(31),
                          borderRadius: BorderRadius.circular(30),
                          border: Border.all(color: cs.primary.withAlpha(51)),
                        ),
                        child: Text(
                          info.version,
                          style: TextStyle(color: cs.primary, fontSize: 12.5, fontWeight: FontWeight.bold),
                        ),
                      ),
                    ),
                    const SizedBox(height: 24),
                    if (info.description.isNotEmpty)
                      Container(
                        padding: const EdgeInsets.all(20),
                        decoration: BoxDecoration(
                          color: cardBg,
                          borderRadius: BorderRadius.circular(24),
                          border: Border.all(color: border),
                        ),
                        child: RunsText(
                          info.description,
                          textAlign: TextAlign.center,
                          style: TextStyle(color: cs.onSurface.withAlpha(217), fontSize: 14.5, height: 1.5),
                        ),
                      ),
                    const SizedBox(height: 28),
                    _header('Core Highlights', cs),
                    for (var i = 0; i < _highlights.length; i += 2) ...[
                      IntrinsicHeight(
                        child: Row(
                          crossAxisAlignment: CrossAxisAlignment.stretch,
                          children: [
                            Expanded(child: _tile(_highlights[i], cs, dark)),
                            const SizedBox(width: 14),
                            Expanded(child: _tile(_highlights[i + 1], cs, dark)),
                          ],
                        ),
                      ),
                      const SizedBox(height: 14),
                    ],
                    const SizedBox(height: 18),
                    _header('Connect & Share', cs),
                    // Back on the first row: scroll up so the header shows again
                    Focus(
                      canRequestFocus: false,
                      skipTraversal: true,
                      onFocusChange: (f) {
                        if (f && _scroll.hasClients) {
                          _scroll.animateTo(0, duration: const Duration(milliseconds: 150), curve: Curves.easeOut);
                        }
                      },
                      child: _action(Icons.send, 'Share App with Friends', _share, cs, dark, autofocus: true),
                    ),
                    for (final link in info.links) ...[
                      const SizedBox(height: 10),
                      _action(
                        link.label.startsWith('Based on') ? Icons.call_split_rounded : Icons.code_rounded,
                        link.label,
                        () => _open(context, link.url),
                        cs,
                        dark,
                      ),
                    ],
                    const SizedBox(height: 10),
                    _action(
                      Icons.description_outlined,
                      _sb.s('licenses'),
                      () => Navigator.of(context).push(
                        MaterialPageRoute<void>(
                          builder: (_) => TextScreen(titleKey: 'licenses', load: ScreensBridge.instance.licenses),
                        ),
                      ),
                      cs,
                      dark,
                    ),
                    if (info.copyright.isNotEmpty) ...[
                      const SizedBox(height: 48),
                      Text(
                        info.copyright,
                        textAlign: TextAlign.center,
                        style: TextStyle(fontSize: 11, color: cs.onSurface.withAlpha(89)),
                      ),
                    ],
                  ],
                ),
              ),
      ),
    );
  }

  /// The app icon in two soft rings, as in File Manager.
  Widget _icon(AboutInfo info, ColorScheme cs, bool dark) {
    Widget ring(double size, int a1, int a2) => Container(
      width: size,
      height: size,
      decoration: BoxDecoration(
        shape: BoxShape.circle,
        gradient: LinearGradient(
          colors: [cs.primary.withAlpha(a1), cs.secondary.withAlpha(a2)],
          begin: Alignment.topLeft,
          end: Alignment.bottomRight,
        ),
      ),
    );
    return Stack(
      alignment: Alignment.center,
      children: [
        ring(130, 51, 0),
        ring(110, 102, 26),
        Container(
          width: 90,
          height: 90,
          decoration: BoxDecoration(
            shape: BoxShape.circle,
            color: dark ? const Color(0xFF121212) : Colors.white,
            border: Border.all(color: cs.primary.withAlpha(102), width: 2),
            boxShadow: [BoxShadow(color: cs.primary.withAlpha(64), blurRadius: 20, offset: const Offset(0, 8))],
          ),
          child: ClipRRect(
            borderRadius: BorderRadius.circular(45),
            child: Padding(
              padding: const EdgeInsets.all(12),
              child: info.icon != null
                  ? Image.memory(info.icon!, fit: BoxFit.contain, filterQuality: FilterQuality.medium)
                  : Icon(Icons.coffee_outlined, color: cs.primary, size: 40),
            ),
          ),
        ),
      ],
    );
  }

  Widget _header(String text, ColorScheme cs) => Padding(
    padding: const EdgeInsets.only(left: 4, bottom: 12),
    child: Text(
      text,
      style: TextStyle(fontSize: 16, fontWeight: FontWeight.bold, color: cs.primary),
    ),
  );

  Widget _tile(({IconData icon, String title, String subtitle}) h, ColorScheme cs, bool dark) => Container(
    padding: const EdgeInsets.all(14),
    decoration: BoxDecoration(
      color: dark ? Colors.white.withAlpha(8) : Colors.black.withAlpha(5),
      borderRadius: BorderRadius.circular(20),
      border: Border.all(color: dark ? Colors.white.withAlpha(15) : Colors.black.withAlpha(15)),
    ),
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      mainAxisSize: MainAxisSize.min,
      children: [
        Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Icon(h.icon, color: cs.primary, size: 22),
            const SizedBox(width: 8),
            Expanded(
              child: Text(
                h.title,
                style: const TextStyle(fontSize: 15, fontWeight: FontWeight.bold, height: 1.3),
                maxLines: 2,
                overflow: TextOverflow.ellipsis,
              ),
            ),
          ],
        ),
        const SizedBox(height: 6),
        Text(
          h.subtitle,
          style: TextStyle(fontSize: 12.5, height: 1.35, color: cs.onSurface.withAlpha(140)),
          maxLines: 3,
          overflow: TextOverflow.ellipsis,
        ),
      ],
    ),
  );

  Widget _action(IconData icon, String label, VoidCallback onTap, ColorScheme cs, bool dark, {bool autofocus = false}) {
    final shape = RoundedRectangleBorder(
      borderRadius: BorderRadius.circular(16),
      side: BorderSide(color: dark ? Colors.white.withAlpha(15) : Colors.black.withAlpha(15)),
    );
    return Material(
      color: dark ? Colors.white.withAlpha(8) : Colors.black.withAlpha(5),
      shape: shape,
      clipBehavior: Clip.antiAlias,
      child: InkWell(
        autofocus: autofocus,
        onTap: onTap,
        customBorder: shape,
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 14),
          child: Row(
            children: [
              Icon(icon, color: cs.primary, size: 20),
              const SizedBox(width: 14),
              Expanded(
                child: Text(label, style: const TextStyle(fontSize: 13.5, fontWeight: FontWeight.w600)),
              ),
              Icon(Icons.arrow_forward_ios_rounded, size: 14, color: cs.onSurface.withAlpha(77)),
            ],
          ),
        ),
      ),
    );
  }
}

/// A scrollable page of styled text: Help (was HelpDialogFragment) and Licenses (was
/// LicensesDialogFragment). Up/Down/PageUp/PageDown scroll it; Enter or the app bar
/// button lists its links when it has any.
class TextScreen extends StatefulWidget {
  final String titleKey;
  final Future<List<TextRun>> Function() load;
  const TextScreen({super.key, required this.titleKey, required this.load});

  @override
  State<TextScreen> createState() => _TextScreenState();
}

class _TextScreenState extends State<TextScreen> {
  final _sb = ScreensBridge.instance;
  final _scroll = ScrollController();
  List<TextRun>? _runs;

  @override
  void initState() {
    super.initState();
    _sb.loadStrings();
    widget.load().then((r) {
      if (mounted) setState(() => _runs = r);
    });
  }

  @override
  void dispose() {
    _scroll.dispose();
    super.dispose();
  }

  List<String> get _links => {for (final r in _runs ?? const <TextRun>[]) ?r.url}.toList();

  Future<void> _pickLink() async {
    final links = _links;
    if (links.isEmpty) return;
    final i = links.length == 1
        ? 0
        : await showDialog<int>(
            context: context,
            builder: (ctx) => SimpleDialog(
              title: Text(_sb.s(widget.titleKey)),
              children: [
                for (final (i, url) in links.indexed)
                  Padding(
                    padding: const EdgeInsets.symmetric(horizontal: 12),
                    child: ListTile(
                      autofocus: i == 0,
                      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
                      leading: const Icon(Icons.open_in_new_rounded, size: 20),
                      title: Text(url, maxLines: 2, overflow: TextOverflow.ellipsis),
                      onTap: () => Navigator.pop(ctx, i),
                    ),
                  ),
              ],
            ),
          );
    if (i != null && mounted) _open(context, links[i]);
  }

  KeyEventResult _onKey(FocusNode node, KeyEvent e) {
    if (e is! KeyDownEvent && e is! KeyRepeatEvent) return KeyEventResult.ignored;
    if (!node.hasPrimaryFocus || !_scroll.hasClients) return KeyEventResult.ignored;
    final pos = _scroll.position;
    final key = e.logicalKey;
    if (key == LogicalKeyboardKey.enter || key == LogicalKeyboardKey.select) {
      if (_links.isEmpty) return KeyEventResult.ignored;
      _pickLink();
      return KeyEventResult.handled;
    }
    final double step;
    if (key == LogicalKeyboardKey.arrowDown) {
      step = 64;
    } else if (key == LogicalKeyboardKey.arrowUp) {
      step = -64;
    } else if (key == LogicalKeyboardKey.pageDown || key == LogicalKeyboardKey.space) {
      step = pos.viewportDimension * 0.85;
    } else if (key == LogicalKeyboardKey.pageUp) {
      step = -pos.viewportDimension * 0.85;
    } else {
      return KeyEventResult.ignored;
    }
    // At the top, Up goes on to the app bar instead
    if (step < 0 && pos.pixels <= pos.minScrollExtent) return KeyEventResult.ignored;
    final target = (pos.pixels + step).clamp(pos.minScrollExtent, pos.maxScrollExtent);
    _scroll.animateTo(target, duration: const Duration(milliseconds: 120), curve: Curves.easeOut);
    return KeyEventResult.handled;
  }

  @override
  Widget build(BuildContext context) {
    final runs = _runs;
    return ListenableBuilder(
      listenable: _sb,
      builder: (context, _) => Scaffold(
        appBar: AppBar(
          title: Text(_sb.s(widget.titleKey)),
          actions: [if (_links.isNotEmpty) IconButton(icon: const Icon(Icons.link_rounded), onPressed: _pickLink)],
        ),
        body: runs == null
            ? const SizedBox.shrink()
            : Focus(
                autofocus: true,
                onKeyEvent: _onKey,
                child: Scrollbar(
                  controller: _scroll,
                  child: SingleChildScrollView(
                    controller: _scroll,
                    padding: const EdgeInsets.fromLTRB(20, 12, 20, 24),
                    child: SizedBox(
                      width: double.infinity,
                      child: RunsText(runs, style: const TextStyle(fontSize: 15, height: 1.45)),
                    ),
                  ),
                ),
              ),
      ),
    );
  }
}

/// Styled runs from Java's HTML conversion as one Text.rich; links tap to open.
class RunsText extends StatefulWidget {
  final List<TextRun> runs;
  final TextStyle style;
  final TextAlign textAlign;
  const RunsText(this.runs, {super.key, required this.style, this.textAlign = TextAlign.start});

  @override
  State<RunsText> createState() => _RunsTextState();
}

class _RunsTextState extends State<RunsText> {
  final _recognizers = <TapGestureRecognizer>[];

  @override
  void dispose() {
    for (final r in _recognizers) {
      r.dispose();
    }
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    for (final r in _recognizers) {
      r.dispose();
    }
    _recognizers.clear();
    final theme = Theme.of(context);
    final base = widget.style.copyWith(color: theme.colorScheme.onSurface.withAlpha(220));
    final spans = <InlineSpan>[];
    for (final run in widget.runs) {
      var style = TextStyle(
        fontWeight: run.bold ? FontWeight.w700 : null,
        fontStyle: run.italic ? FontStyle.italic : null,
        fontSize: run.scale == 1 ? null : (base.fontSize ?? 14) * run.scale,
      );
      TapGestureRecognizer? tap;
      final url = run.url;
      if (url != null) {
        style = style.copyWith(
          color: theme.colorScheme.primary,
          decoration: TextDecoration.underline,
          decorationColor: theme.colorScheme.primary,
        );
        tap = TapGestureRecognizer()..onTap = () => _open(context, url);
        _recognizers.add(tap);
      }
      spans.add(TextSpan(text: run.text, style: style, recognizer: tap));
    }
    return Text.rich(
      TextSpan(style: base, children: spans),
      textAlign: widget.textAlign,
    );
  }
}
