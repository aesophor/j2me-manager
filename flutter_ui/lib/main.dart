import 'package:flutter/material.dart';

import 'bridge.dart';
import 'config/config_bridge.dart';
import 'config/config_screen.dart';
import 'home_screen.dart';
import 'installer/hosted_dialog.dart';
import 'theme.dart';
import 'window_frame.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  runApp(J2meApp(bridge: Bridge()));
}

/// Per-game settings, run by ConfigActivity on its own engine.
@pragma('vm:entry-point')
void configMain() {
  WidgetsFlutterBinding.ensureInitialized();
  runApp(ConfigApp(bridge: ConfigBridge()));
}

class ConfigApp extends StatelessWidget {
  final ConfigBridge bridge;
  const ConfigApp({super.key, required this.bridge});

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: bridge,
      builder: (context, _) => MaterialApp(
        title: bridge.s('app_name', 'J2ME'),
        debugShowCheckedModeBanner: false,
        theme: AppTheme.build(light: true),
        darkTheme: AppTheme.build(light: false, pitchBlack: bridge.pitchBlack),
        themeMode: ThemeMode.system,
        builder: (context, child) => WindowFrame(child: child!),
        home: ConfigScreen(bridge: bridge),
      ),
    );
  }
}

class J2meApp extends StatelessWidget {
  final Bridge bridge;
  const J2meApp({super.key, required this.bridge});

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: bridge,
      builder: (context, _) => MaterialApp(
        title: bridge.s('app_name', 'J2ME'),
        debugShowCheckedModeBanner: false,
        theme: AppTheme.build(light: true),
        darkTheme: AppTheme.build(light: false, pitchBlack: bridge.pitchBlack),
        themeMode: ThemeMode.system,
        builder: (context, child) => WindowFrame(child: child!),
        // Installer and startup dialogs, decided in Java
        home: DialogHost(
          channels: const ['j2me/installer', 'j2me/startup'],
          child: HomeScreen(bridge: bridge),
        ),
      ),
    );
  }
}
