import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../widgets/settings_tile.dart';
import 'screens_bridge.dart';

Future<void> _open(BuildContext context, String url) async {
  if (await ScreensBridge.instance.openUrl(url) || !context.mounted) return;
  ScaffoldMessenger.of(context)
    ..hideCurrentSnackBar()
    ..showSnackBar(SnackBar(content: Text('${ScreensBridge.instance.s('error')}: $url')));
}

/// About (was AboutDialogFragment and its "More" InfoDialogFragment): icon, version, the
/// app description, project links and the licenses page.
class AboutScreen extends StatefulWidget {
  const AboutScreen({super.key});

  @override
  State<AboutScreen> createState() => _AboutScreenState();
}

class _AboutScreenState extends State<AboutScreen> {
  final _sb = ScreensBridge.instance;
  final _scroll = ScrollController();
  AboutInfo? _info;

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

  static IconData _linkIcon(String label) {
    final l = label.toLowerCase();
    if (l.contains('github')) return Icons.code_rounded;
    if (l.contains('discord') || l.contains('4pda') || l.contains('xda')) return Icons.forum_outlined;
    if (l.contains('wiki')) return Icons.menu_book_outlined;
    if (l.contains('crowdin')) return Icons.translate_rounded;
    return Icons.public_rounded;
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final info = _info;
    final muted = theme.colorScheme.onSurface.withAlpha(153);
    final openIcon = Icon(Icons.open_in_new_rounded, size: 18, color: theme.colorScheme.onSurface.withAlpha(100));
    return ListenableBuilder(
      listenable: _sb,
      builder: (context, _) => Scaffold(
        appBar: AppBar(title: Text(_sb.s('about'))),
        body: info == null
            ? const SizedBox.shrink()
            : ListView(
                controller: _scroll,
                padding: const EdgeInsets.fromLTRB(16, 8, 16, 16),
                children: [
                  Padding(
                    padding: const EdgeInsets.symmetric(vertical: 12),
                    child: Row(
                      children: [
                        if (info.icon != null)
                          ClipRRect(
                            borderRadius: BorderRadius.circular(16),
                            child: Image.memory(info.icon!, width: 64, height: 64, filterQuality: FilterQuality.medium),
                          ),
                        const SizedBox(width: 16),
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Text(
                                _sb.s('app_name', 'J2ME Manager'),
                                style: const TextStyle(fontSize: 20, fontWeight: FontWeight.w700),
                              ),
                              const SizedBox(height: 2),
                              Text(info.version, style: TextStyle(fontSize: 14, color: muted)),
                            ],
                          ),
                        ),
                      ],
                    ),
                  ),
                  if (info.description.isNotEmpty)
                    Padding(
                      padding: const EdgeInsets.fromLTRB(4, 0, 4, 4),
                      child: RunsText(info.description, style: const TextStyle(fontSize: 15, height: 1.4)),
                    ),
                  SectionHeader(_sb.s('more')),
                  for (final (i, link) in info.links.indexed)
                    // Back on the first row: scroll up so the header shows again
                    Focus(
                      canRequestFocus: false,
                      skipTraversal: true,
                      onFocusChange: i == 0
                          ? (f) {
                              if (f && _scroll.hasClients) {
                                _scroll.animateTo(
                                  0,
                                  duration: const Duration(milliseconds: 150),
                                  curve: Curves.easeOut,
                                );
                              }
                            }
                          : null,
                      child: SettingsTile(
                        icon: _linkIcon(link.label),
                        title: link.label,
                        subtitle: link.text,
                        trailing: openIcon,
                        autofocus: i == 0,
                        onTap: () => _open(context, link.url),
                      ),
                    ),
                  SettingsTile(
                    icon: Icons.description_outlined,
                    title: _sb.s('licenses'),
                    autofocus: info.links.isEmpty,
                    trailing: Icon(
                      Icons.chevron_right_rounded,
                      color: theme.colorScheme.onSurface.withAlpha(100),
                      size: 22,
                    ),
                    onTap: () => Navigator.of(context).push(
                      MaterialPageRoute<void>(
                        builder: (_) => TextScreen(titleKey: 'licenses', load: ScreensBridge.instance.licenses),
                      ),
                    ),
                  ),
                  if (info.copyright.isNotEmpty)
                    Padding(
                      padding: const EdgeInsets.only(top: 16),
                      child: Center(
                        child: Text(
                          info.copyright,
                          style: TextStyle(fontSize: 12, fontWeight: FontWeight.w600, color: muted),
                        ),
                      ),
                    ),
                ],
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
  const RunsText(this.runs, {super.key, required this.style});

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
    return Text.rich(TextSpan(style: base, children: spans));
  }
}
